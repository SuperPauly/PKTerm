package com.example.core.acp

import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError

/**
 * Splits a UTF-8 byte stream into newline-delimited frames. Buffers raw bytes so multi-byte
 * characters split across chunks survive. A line over [maxLineBytes] yields one error and the
 * rest of that line is dropped, so the next frame still parses.
 */
class AcpLineFramer(private val maxLineBytes: Int = DEFAULT_MAX_LINE_BYTES) {
    private var buffer = ByteArray(INITIAL_CAPACITY)
    private var length = 0
    private var discarding = false

    init {
        require(maxLineBytes > 0) { "AcpLineFramer maxLineBytes ($maxLineBytes) must be > 0" }
    }

    fun feed(bytes: ByteArray): List<Outcome<String, ProtocolError>> = buildList {
        for (byte in bytes) {
            if (byte == NEWLINE) finishLine() else append(byte)
        }
    }

    private fun MutableList<Outcome<String, ProtocolError>>.finishLine() {
        if (discarding) discarding = false else emitLine()
        length = 0
    }

    private fun MutableList<Outcome<String, ProtocolError>>.emitLine() {
        val text = buffer.decodeToString(0, length).trim()
        if (text.isNotEmpty()) add(Outcome.Ok(text))
    }

    private fun MutableList<Outcome<String, ProtocolError>>.append(byte: Byte) {
        if (discarding) return
        if (length >= maxLineBytes) {
            add(Outcome.Err(ProtocolError.MalformedFrame("ACP line exceeds $maxLineBytes bytes")))
            discarding = true
            length = 0
            return
        }
        if (length == buffer.size) buffer = buffer.copyOf(minOf(buffer.size * 2, maxLineBytes))
        buffer[length++] = byte
    }

    companion object {
        const val DEFAULT_MAX_LINE_BYTES: Int = 1 shl 20
        private const val INITIAL_CAPACITY = 256
        private const val NEWLINE: Byte = 10
    }
}
