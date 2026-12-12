package com.example.ui.terminal

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Minimal abstraction over [AudioTrack] lifecycle so playback and cleanup can be verified in unit tests.
 */
internal interface PcmAudioTrack {
    fun writeAndPlay(pcm: ShortArray): Boolean
    fun stopAndRelease()
}

private class AndroidPcmAudioTrack(
    private val audioTrack: AudioTrack
) : PcmAudioTrack {
    override fun writeAndPlay(pcm: ShortArray): Boolean {
        val written = audioTrack.write(pcm, 0, pcm.size)
        val started = written > 0
        if (started) {
            audioTrack.play()
        }
        return started
    }

    override fun stopAndRelease() {
        try {
            if (audioTrack.playState == AudioTrack.PLAYSTATE_PLAYING) {
                audioTrack.stop()
            }
        } catch (_: IllegalStateException) {
            // AudioTrack may already be stopped or uninitialized
        } finally {
            try {
                audioTrack.release()
            } catch (_: IllegalStateException) {
                // AudioTrack may already be released
            }
        }
    }
}

/**
 * Manages non-blocking synthesized terminal sound playback with burst coalescing,
 * single-active-job tracking, cancellation propagation, and deterministic [PcmAudioTrack] cleanup.
 */
internal class TerminalSoundController(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
    private val synthesisDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val bellCoalesceWindowMs: Long = DEFAULT_BELL_COALESCE_MS,
    private val clockMs: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
    private val trackFactory: (sampleRate: Int, pcmSize: Int) -> PcmAudioTrack = ::createAndroidPcmAudioTrack
) {
    private val stateLock = Any()
    private var currentJob: Job? = null
    private var lastBellTimestampMs: Long = NO_TIMESTAMP
    private var lastChimeTimestampMs: Long = NO_TIMESTAMP

    internal val activePlaybackJob: Job?
        get() = synchronized(stateLock) { currentJob }

    fun playBellToneAsync(
        frequencyHz: Int = DEFAULT_BELL_FREQUENCY_HZ,
        durationMs: Int = DEFAULT_BELL_DURATION_MS
    ) {
        if (tryAcquireBellSlot()) {
            val clampedFreq = frequencyHz.coerceIn(MIN_FREQUENCY_HZ, MAX_FREQUENCY_HZ).toDouble()
            val clampedDuration = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
            launchManagedPlayback {
                val pcm = withContext(synthesisDispatcher) {
                    TerminalSoundPlayer.synthesizeBellPcm(clampedFreq, clampedDuration, SAMPLE_RATE)
                }
                playPcm(pcm)
            }
        }
    }

    fun playNotificationChimeAsync() {
        if (tryAcquireChimeSlot()) {
            launchManagedPlayback {
                val pcm = withContext(synthesisDispatcher) {
                    TerminalSoundPlayer.synthesizeChordPcm(
                        firstFreqHz = CHIME_FIRST_FREQ_HZ,
                        secondFreqHz = CHIME_SECOND_FREQ_HZ,
                        durationMs = CHIME_DURATION_MS,
                        sampleRate = SAMPLE_RATE
                    )
                }
                playPcm(pcm)
            }
        }
    }

    fun cancelActivePlayback() {
        val jobToCancel = synchronized(stateLock) {
            val existing = currentJob
            currentJob = null
            existing
        }
        jobToCancel?.cancel()
    }

    internal suspend fun playPcm(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        var track: PcmAudioTrack? = null
        try {
            val started = withContext(ioDispatcher) {
                val handle = trackFactory(SAMPLE_RATE, pcm.size)
                track = handle
                handle.writeAndPlay(pcm)
            }
            if (started) {
                val waitMs = ((pcm.size * MILLIS_PER_SECOND) / SAMPLE_RATE) + AUDIO_TAIL_BUFFER_MS
                delay(waitMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ignore audio hardware errors on headless/test environments
        } finally {
            val activeTrack = track
            if (activeTrack != null) {
                withContext(NonCancellable + ioDispatcher) {
                    try {
                        activeTrack.stopAndRelease()
                    } catch (_: Exception) {
                        // Best-effort AudioTrack cleanup
                    }
                }
            }
        }
    }

    private fun tryAcquireBellSlot(): Boolean {
        val now = clockMs()
        return synchronized(stateLock) {
            val elapsed = now - lastBellTimestampMs
            if (lastBellTimestampMs != NO_TIMESTAMP && elapsed in 0 until bellCoalesceWindowMs) {
                false
            } else {
                lastBellTimestampMs = now
                true
            }
        }
    }

    private fun tryAcquireChimeSlot(): Boolean {
        val now = clockMs()
        return synchronized(stateLock) {
            val elapsed = now - lastChimeTimestampMs
            if (lastChimeTimestampMs != NO_TIMESTAMP && elapsed in 0 until DEFAULT_CHIME_COALESCE_MS) {
                false
            } else {
                lastChimeTimestampMs = now
                true
            }
        }
    }

    private fun launchManagedPlayback(block: suspend () -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                clearActiveJob(coroutineContext[Job])
            }
        }
        val previous = synchronized(stateLock) {
            val prev = currentJob
            currentJob = job
            prev
        }
        previous?.cancel()
        val started = job.start()
        if (!started && job.isCancelled) {
            clearActiveJob(job)
        }
    }

    private fun clearActiveJob(job: Job?) {
        if (job != null) {
            synchronized(stateLock) {
                if (currentJob === job) {
                    currentJob = null
                }
            }
        }
    }

    companion object {
        internal const val SAMPLE_RATE = 44100
        internal const val DEFAULT_BELL_COALESCE_MS = 80L
        internal const val DEFAULT_CHIME_COALESCE_MS = 150L
        internal const val AUDIO_TAIL_BUFFER_MS = 40L
        private const val DEFAULT_BELL_FREQUENCY_HZ = 880
        private const val DEFAULT_BELL_DURATION_MS = 120
        private const val MIN_FREQUENCY_HZ = 300
        private const val MAX_FREQUENCY_HZ = 2400
        private const val MIN_DURATION_MS = 40
        private const val MAX_DURATION_MS = 500
        private const val CHIME_FIRST_FREQ_HZ = 660.0
        private const val CHIME_SECOND_FREQ_HZ = 880.0
        private const val CHIME_DURATION_MS = 210
        private const val MILLIS_PER_SECOND = 1000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val BYTES_PER_PCM_SAMPLE = 2
        private const val NO_TIMESTAMP = Long.MIN_VALUE

        private fun createAndroidPcmAudioTrack(sampleRate: Int, pcmSize: Int): PcmAudioTrack {
            val byteCount = pcmSize * BYTES_PER_PCM_SAMPLE
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(byteCount)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            return AndroidPcmAudioTrack(track)
        }
    }
}

/**
 * Synthesizes and plays terminal Bell (`\u0007`) and terminal sound notifications directly
 * through the Android device speakers using [AudioTrack] with [AudioAttributes.USAGE_MEDIA]
 * and [AudioAttributes.CONTENT_TYPE_SONIFICATION], alongside optional haptic vibration.
 */
object TerminalSoundPlayer {

    private const val SAMPLE_RATE = TerminalSoundController.SAMPLE_RATE
    private const val BELL_VIBRATION_MS = 45L
    private const val DEFAULT_VIBRATION_MS = 60L
    private const val DEFAULT_BELL_FREQUENCY_HZ = 880
    private const val DEFAULT_BELL_DURATION_MS = 120
    private const val MILLIS_PER_SECOND_INT = 1000
    private const val ATTACK_SECONDS = 0.005
    private const val BELL_DECAY_RATE = 18.0
    private const val BELL_OVERTONE_GAIN = 0.35
    private const val BELL_MASTER_GAIN = 0.72
    private const val CHORD_DECAY_RATE = 14.0
    private const val CHORD_OVERTONE_GAIN = 0.25
    private const val CHORD_MASTER_GAIN = 0.75
    private const val HARMONIC_MULTIPLIER = 2.0

    private val controller = TerminalSoundController()

    /**
     * Plays the terminal Bell (`BEL` / `\u0007`) out of the Android device speakers
     * and triggers haptic feedback according to user preferences in [TerminalNotificationManager].
     */
    fun onTerminalBell(context: Context?) {
        val config = if (context != null) {
            context.terminalNotifications.getConfig(context)
        } else {
            TerminalNotificationConfig()
        }

        if (config.speakerBellEnabled) {
            playBellToneAsync(frequencyHz = config.bellFrequencyHz, durationMs = DEFAULT_BELL_DURATION_MS)
        }

        if (config.vibrateOnBell && context != null) {
            triggerVibration(context, durationMs = BELL_VIBRATION_MS)
        }
    }

    /**
     * Plays a two-tone melodic notification chime through the Android device speakers
     * when a terminal notification (OSC 9 / 99 / 777 / 52) with sound is triggered.
     */
    fun playNotificationChimeAsync() {
        controller.playNotificationChimeAsync()
    }

    /**
     * Plays a crisp synthesized bell tone out of the Android device speakers.
     */
    fun playBellToneAsync(
        frequencyHz: Int = DEFAULT_BELL_FREQUENCY_HZ,
        durationMs: Int = DEFAULT_BELL_DURATION_MS
    ) {
        controller.playBellToneAsync(frequencyHz = frequencyHz, durationMs = durationMs)
    }

    /**
     * Generates a clean harmonic bell waveform with an exponential decay envelope so there
     * are no clicks or pops on the device speaker.
     */
    internal fun synthesizeBellPcm(
        frequencyHz: Double,
        durationMs: Int,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val totalSamples = (sampleRate * durationMs) / MILLIS_PER_SECOND_INT
        val pcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Attack over first 5ms, smooth exponential decay afterwards
            val attack = (t / ATTACK_SECONDS).coerceAtMost(1.0)
            val decay = exp(-t * BELL_DECAY_RATE)
            val fundamental = sin(HARMONIC_MULTIPLIER * PI * frequencyHz * t)
            val overtone = BELL_OVERTONE_GAIN * sin(HARMONIC_MULTIPLIER * PI * (frequencyHz * HARMONIC_MULTIPLIER) * t)
            val sample = (fundamental + overtone) * BELL_MASTER_GAIN * attack * decay
            pcm[i] = (sample * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return pcm
    }

    /**
     * Generates a two-tone melodic notification chord waveform with smooth attack/decay envelopes.
     */
    internal fun synthesizeChordPcm(
        firstFreqHz: Double,
        secondFreqHz: Double,
        durationMs: Int,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val totalSamples = (sampleRate * durationMs) / MILLIS_PER_SECOND_INT
        val halfSamples = totalSamples / 2
        val pcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val freq = if (i < halfSamples) firstFreqHz else secondFreqHz
            val localIdx = if (i < halfSamples) i else (i - halfSamples)
            val t = localIdx.toDouble() / sampleRate
            val attack = (t / ATTACK_SECONDS).coerceAtMost(1.0)
            val decay = exp(-t * CHORD_DECAY_RATE)
            val wave = sin(HARMONIC_MULTIPLIER * PI * freq * t) +
                CHORD_OVERTONE_GAIN * sin(HARMONIC_MULTIPLIER * PI * freq * HARMONIC_MULTIPLIER * t)
            val sample = wave * CHORD_MASTER_GAIN * attack * decay
            pcm[i] = (sample * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return pcm
    }

    fun triggerVibration(context: Context, durationMs: Long = DEFAULT_VIBRATION_MS) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {
            // Ignore vibration hardware errors on headless/test environments
        }
    }
}
