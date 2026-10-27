package com.example.data.ssh

import com.example.kitty.KittyProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * Represents a discrete terminal `stdin` event emitted from soft keyboards, hardware keys,
 * or quick-action macros before Flow-based coalescing and PTY carriage-return (`\r`) translation.
 */
sealed interface StdinEvent {
    data class Text(
        val text: String,
        val ctrl: Boolean = false,
        val alt: Boolean = false
    ) : StdinEvent

    data class Key(
        val unicodeKey: Int,
        val shift: Boolean = false,
        val alt: Boolean = false,
        val ctrl: Boolean = false
    ) : StdinEvent

    data class Bytes(
        val bytes: ByteArray,
        val normalizeNewlinesToCr: Boolean = false
    ) : StdinEvent
}

/**
 * Flow-based `stdin` input pipeline that:
 * 1. Bypasses Android `EditorInfo` IME composition lag by accepting raw sentinel diffs & key events via a lock-free [MutableSharedFlow].
 * 2. Strictly translates all `Enter` / newline events (`\n`, `\r\n`, `KittyProtocol.KEY_ENTER`) into PTY Carriage Return (`\r`, byte `0x0D`).
 * 3. Debounces and coalesces rapid keystroke bursts within [coalesceWindowMs] into a single SSH packet write while flushing `Enter` (`\r`) immediately.
 * 4. Uses an unbounded buffer (`Int.MAX_VALUE`, [BufferOverflow.SUSPEND]) with [CoroutineStart.UNDISPATCHED] so fast keystroke bursts and protocol replies are never dropped.
 */
class TerminalStdinFlow(
    private val scope: CoroutineScope,
    private val coalesceWindowMs: Long = 4L,
    private val keyboardStateProvider: () -> KittyProtocol.KeyboardState = { KittyProtocol.KeyboardState() },
    private val onDispatchBytes: suspend (ByteArray) -> Unit
) {
    private val _events = MutableSharedFlow<StdinEvent>(
        replay = 0,
        extraBufferCapacity = Int.MAX_VALUE,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    val events: SharedFlow<StdinEvent> = _events.asSharedFlow()

    private val pendingBuffer = ByteArrayOutputStream(256)
    private val bufferLock = Any()
    private var flushJob: Job? = null
    private var collectorJob: Job? = null

    init {
        startCollector()
    }

    private fun startCollector() {
        collectorJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            _events.collect { event ->
                val encoded = encodeEventToBytes(event, keyboardStateProvider())
                if (encoded.isEmpty()) return@collect

                val containsCarriageReturn = encoded.any { it == '\r'.code.toByte() }
                var immediateFlushBytes: ByteArray? = null

                synchronized(bufferLock) {
                    pendingBuffer.write(encoded)
                    if (coalesceWindowMs <= 0L || containsCarriageReturn || pendingBuffer.size() >= 1024) {
                        flushJob?.cancel()
                        flushJob = null
                        immediateFlushBytes = pendingBuffer.toByteArray()
                        pendingBuffer.reset()
                    }
                }

                if (immediateFlushBytes != null) {
                    onDispatchBytes(immediateFlushBytes!!)
                } else {
                    scheduleDebouncedFlush()
                }
            }
        }
    }

    private fun scheduleDebouncedFlush() {
        synchronized(bufferLock) {
            if (flushJob?.isActive == true) return
            flushJob = scope.launch {
                delay(coalesceWindowMs)
                val bytesToFlush = synchronized(bufferLock) {
                    if (pendingBuffer.size() > 0) {
                        val arr = pendingBuffer.toByteArray()
                        pendingBuffer.reset()
                        arr
                    } else {
                        null
                    }
                }
                if (bytesToFlush != null && isActive) {
                    onDispatchBytes(bytesToFlush)
                }
            }
        }
    }

    fun emitText(text: String, ctrl: Boolean = false, alt: Boolean = false) {
        if (text.isEmpty()) return
        val event = StdinEvent.Text(text = text, ctrl = ctrl, alt = alt)
        if (!_events.tryEmit(event)) {
            scope.launch { _events.emit(event) }
        }
    }

    suspend fun sendText(text: String, ctrl: Boolean = false, alt: Boolean = false) {
        if (text.isEmpty()) return
        _events.emit(StdinEvent.Text(text = text, ctrl = ctrl, alt = alt))
    }

    fun emitKey(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false
    ) {
        val event = StdinEvent.Key(
            unicodeKey = unicodeKey,
            shift = shift,
            alt = alt,
            ctrl = ctrl
        )
        if (!_events.tryEmit(event)) {
            scope.launch { _events.emit(event) }
        }
    }

    suspend fun sendKey(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false
    ) {
        _events.emit(
            StdinEvent.Key(
                unicodeKey = unicodeKey,
                shift = shift,
                alt = alt,
                ctrl = ctrl
            )
        )
    }

    fun emitBytes(bytes: ByteArray, normalizeNewlinesToCr: Boolean = false) {
        if (bytes.isEmpty()) return
        val event = StdinEvent.Bytes(bytes = bytes, normalizeNewlinesToCr = normalizeNewlinesToCr)
        if (!_events.tryEmit(event)) {
            scope.launch { _events.emit(event) }
        }
    }

    suspend fun sendBytes(bytes: ByteArray, normalizeNewlinesToCr: Boolean = false) {
        if (bytes.isEmpty()) return
        _events.emit(StdinEvent.Bytes(bytes = bytes, normalizeNewlinesToCr = normalizeNewlinesToCr))
    }

    suspend fun flushNow() {
        val remaining = synchronized(bufferLock) {
            flushJob?.cancel()
            flushJob = null
            if (pendingBuffer.size() > 0) {
                val arr = pendingBuffer.toByteArray()
                pendingBuffer.reset()
                arr
            } else {
                null
            }
        }
        if (remaining != null) {
            onDispatchBytes(remaining)
        }
    }

    fun close() {
        flushJob?.cancel()
        collectorJob?.cancel()
    }

    companion object {
        /**
         * Translates a [StdinEvent] into raw PTY bytes, guaranteeing that all `Enter` / newline
         * inputs (`\n`, `\r\n`, `KEY_ENTER`) are converted to `\r` (ASCII 13 / `0x0D`) unless Kitty
         * progressive enhancement flags request CSI-u encoding.
         */
        fun encodeEventToBytes(
            event: StdinEvent,
            keyboardState: KittyProtocol.KeyboardState = KittyProtocol.KeyboardState()
        ): ByteArray {
            return when (event) {
                is StdinEvent.Key -> {
                    if (event.unicodeKey == '\n'.code || event.unicodeKey == KittyProtocol.KEY_ENTER) {
                        KittyProtocol.encodeKeyEvent(
                            unicodeKey = KittyProtocol.KEY_ENTER,
                            shift = event.shift,
                            alt = event.alt,
                            ctrl = event.ctrl,
                            keyboardState = keyboardState
                        )
                    } else {
                        KittyProtocol.encodeKeyEvent(
                            unicodeKey = event.unicodeKey,
                            shift = event.shift,
                            alt = event.alt,
                            ctrl = event.ctrl,
                            keyboardState = keyboardState
                        )
                    }
                }
                is StdinEvent.Text -> {
                    encodeTextWithModifiersAndCr(
                        text = event.text,
                        ctrl = event.ctrl,
                        alt = event.alt,
                        keyboardState = keyboardState
                    )
                }
                is StdinEvent.Bytes -> {
                    if (!event.normalizeNewlinesToCr) {
                        event.bytes
                    } else {
                        normalizeByteArrayNewlinesToCr(event.bytes)
                    }
                }
            }
        }

        fun encodeTextWithModifiersAndCr(
            text: String,
            ctrl: Boolean = false,
            alt: Boolean = false,
            keyboardState: KittyProtocol.KeyboardState = KittyProtocol.KeyboardState()
        ): ByteArray {
            if (text.isEmpty()) return ByteArray(0)
            val out = ByteArrayOutputStream(text.length + 4)
            var activeCtrl = ctrl
            var activeAlt = alt

            var i = 0
            while (i < text.length) {
                val cp = Character.codePointAt(text, i)
                var step = Character.charCount(cp)
                when {
                    cp == '\r'.code || cp == '\n'.code -> {
                        // Coalesce \r\n into a single Enter (\r)
                        if (cp == '\r'.code && i + 1 < text.length && text[i + 1] == '\n') {
                            step = 2
                        }
                        val enterBytes = KittyProtocol.encodeKeyEvent(
                            unicodeKey = KittyProtocol.KEY_ENTER,
                            alt = activeAlt,
                            ctrl = activeCtrl,
                            keyboardState = keyboardState
                        )
                        out.write(enterBytes)
                        activeCtrl = false
                        activeAlt = false
                    }
                    activeCtrl -> {
                        val ctrlCode = when (cp) {
                            in 'a'.code..'z'.code -> cp - 96
                            in 'A'.code..'Z'.code -> cp - 64
                            else -> cp
                        }
                        if (activeAlt) {
                            out.write(27)
                        }
                        if (ctrlCode in 0..127) {
                            out.write(ctrlCode)
                        } else {
                            out.write(String(Character.toChars(ctrlCode)).toByteArray(Charsets.UTF_8))
                        }
                        activeCtrl = false
                        activeAlt = false
                    }
                    activeAlt -> {
                        val altBytes = KittyProtocol.encodeKeyEvent(
                            unicodeKey = cp,
                            alt = true,
                            ctrl = false,
                            keyboardState = keyboardState
                        )
                        out.write(altBytes)
                        activeAlt = false
                    }
                    else -> {
                        val charBytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
                        out.write(charBytes)
                    }
                }
                i += step
            }
            return out.toByteArray()
        }

        fun normalizeByteArrayNewlinesToCr(input: ByteArray): ByteArray {
            var hasLf = false
            for (b in input) {
                if (b == '\n'.code.toByte()) {
                    hasLf = true
                    break
                }
            }
            if (!hasLf) return input

            val out = ByteArrayOutputStream(input.size)
            var i = 0
            while (i < input.size) {
                val b = input[i]
                if (b == '\r'.code.toByte() && i + 1 < input.size && input[i + 1] == '\n'.code.toByte()) {
                    out.write('\r'.code)
                    i += 2
                } else if (b == '\n'.code.toByte()) {
                    out.write('\r'.code)
                    i++
                } else {
                    out.write(b.toInt())
                    i++
                }
            }
            return out.toByteArray()
        }
    }
}
