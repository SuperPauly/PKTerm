package com.example.speech

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * On-device real-time streaming Text-to-Speech synthesizer powered by Phonon-40M and Mimi Decoder (Int8 LiteRT).
 *
 * Supported Signatures:
 * - prefill: Prompt tokens + voice conditioning -> first latent + initial KV-cache
 * - decode_step: Autoregressive 1-step flow-matching generator
 * - mimi_decode: Mimi neural audio codec decoder (1 latent frame -> 1,920 samples @ 24 kHz mono PCM)
 */
class PhononSynthesizer(
    context: Context,
    config: SpeechEngineConfig = SpeechEngineConfig()
) : Closeable {

    companion object {
        private const val TAG = "PhononSynthesizer"
        private const val MODEL_ASSET = "phonon_40m_en_int8.tflite"
        private const val VOICE_ASSET = "phonon_assets/default_voice.bin"

        const val SAMPLE_RATE = 24000
        const val SAMPLES_PER_FRAME = 1920
        const val MAX_PROMPT_LEN = 192
        const val VOICE_FRAMES = 125
        const val VOICE_DIM = 512
        const val LATENT_DIM = 32
        const val MAX_SEQ_LEN = 512
    }

    private val interpreter: Interpreter
    private val tokenizer: PhononTokenizer
    private val mutex = Mutex()

    // Reusable voice conditioning tensor [1, 125, 512]
    private val voiceLatents = Array(1) { Array(VOICE_FRAMES) { FloatArray(VOICE_DIM) } }

    // Reusable prefill containers
    private val prefillPromptIds = Array(1) { IntArray(MAX_PROMPT_LEN) }
    private val prefillPromptLen = IntArray(1)
    private var curLatent = Array(1) { Array(1) { FloatArray(LATENT_DIM) } }
    private val eosLogit = Array(1) { FloatArray(1) }
    private var kvCache = Array(18) { Array(1) { Array(8) { Array(MAX_SEQ_LEN) { FloatArray(64) } } } }
    private var seqPos = IntArray(1)

    // Reusable decode_step containers
    private val noiseVector = Array(1) { FloatArray(LATENT_DIM) }
    private var nextLatent = Array(1) { Array(1) { FloatArray(LATENT_DIM) } }
    private var nextKvCache = Array(18) { Array(1) { Array(8) { Array(MAX_SEQ_LEN) { FloatArray(64) } } } }
    private var nextSeqPos = IntArray(1)

    // Reusable mimi container
    private val mimiOutputPcm = Array(1) { FloatArray(SAMPLES_PER_FRAME) }

    init {
        Log.i(
            TAG,
            "Initializing PhononSynthesizer with ${config.accelerationMode} (${config.effectiveNumThreads} threads)..."
        )
        val modelBuffer = HardwareAcceleration.loadMappedAsset(context, MODEL_ASSET)
        val options = HardwareAcceleration.createInterpreterOptions(config)
        interpreter = Interpreter(modelBuffer, options)

        tokenizer = PhononTokenizer(context)
        loadVoiceLatents(context, VOICE_ASSET)
        Log.i(TAG, "Loaded default voice conditioning binary ($VOICE_FRAMES x $VOICE_DIM).")
    }

    private fun loadVoiceLatents(context: Context, assetPath: String) {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val floatBuf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        for (i in 0 until VOICE_FRAMES) {
            for (j in 0 until VOICE_DIM) {
                voiceLatents[0][i][j] = floatBuf.get()
            }
        }
    }

    /**
     * Synthesizes audio streaming frames for the given text prompt.
     * Emits chunks of 1,920 float32 PCM samples (80ms at 24 kHz) as they are synthesized.
     */
    fun synthesizeStream(text: String, maxFrames: Int = 120): Flow<FloatArray> = flow {
        if (text.isBlank()) return@flow

        val textIds = tokenizer.encode(text.trim())
        // Phonon prompt format: 125 placeholder tokens (ID 5) + text tokens + 1 BOS token (ID 4)
        val rawPrompt = ArrayList<Int>(VOICE_FRAMES + textIds.size + 1)
        for (i in 0 until VOICE_FRAMES) rawPrompt.add(PhononTokenizer.AUDIO_PROMPT_TOKEN_ID)
        for (t in textIds) rawPrompt.add(t)
        rawPrompt.add(PhononTokenizer.AUDIO_BOS_TOKEN_ID)

        val promptLen = minOf(rawPrompt.size, MAX_PROMPT_LEN)
        prefillPromptLen[0] = promptLen

        for (i in 0 until MAX_PROMPT_LEN) {
            prefillPromptIds[0][i] = if (i < promptLen) rawPrompt[i] else PhononTokenizer.PAD_TOKEN_ID
        }

        mutex.withLock {
            // 1. Run Prefill
            val prefillInputs = mapOf<String, Any>(
                "args_0" to prefillPromptIds,
                "args_1" to prefillPromptLen,
                "args_2" to voiceLatents
            )
            val prefillOutputs = mapOf<String, Any>(
                "output_0" to curLatent,
                "output_1" to eosLogit,
                "output_2" to kvCache,
                "output_3" to seqPos
            )
            interpreter.runSignature(prefillInputs, prefillOutputs, "prefill")

            // Decode and emit first audio frame from prefill
            val firstPcm = decodeMimiInternal(curLatent)
            emit(firstPcm)

            // 2. Autoregressive decode loop
            var step = 0
            while (step < maxFrames) {
                val decodeInputs = mapOf<String, Any>(
                    "args_0" to curLatent,
                    "args_1" to seqPos,
                    "args_2" to kvCache,
                    "args_3" to noiseVector
                )
                val decodeOutputs = mapOf<String, Any>(
                    "output_0" to nextLatent,
                    "output_1" to eosLogit,
                    "output_2" to nextKvCache,
                    "output_3" to nextSeqPos
                )
                interpreter.runSignature(decodeInputs, decodeOutputs, "decode_step")

                // Decode 80ms PCM frame
                val pcmFrame = decodeMimiInternal(nextLatent)
                emit(pcmFrame)

                step++
                val eosVal = eosLogit[0][0]
                if (eosVal > 0.0f && step > 10) {
                    Log.d(TAG, "EOS reached at step $step with logit $eosVal")
                    break
                }

                // Swap pointers
                val tmpLatent = curLatent
                curLatent = nextLatent
                nextLatent = tmpLatent

                val tmpKv = kvCache
                kvCache = nextKvCache
                nextKvCache = tmpKv

                val tmpPos = seqPos
                seqPos = nextSeqPos
                nextSeqPos = tmpPos
            }
        }
    }

    /**
     * Helper to synthesize and stream audio directly to the speaker in real-time.
     */
    suspend fun speakStream(text: String, player: AudioStreamPlayer, maxFrames: Int = 120) {
        player.start()
        try {
            synthesizeStream(text, maxFrames).collect { pcmChunk ->
                player.writeChunk(pcmChunk)
            }
        } finally {
            // AudioTrack keeps playing remaining buffer until finished
        }
    }

    private fun decodeMimiInternal(latent32d: Array<Array<FloatArray>>): FloatArray {
        val inputs = mapOf<String, Any>("args_0" to latent32d)
        val outputs = mapOf<String, Any>("output_0" to mimiOutputPcm)
        interpreter.runSignature(inputs, outputs, "mimi_decode")
        return mimiOutputPcm[0].clone()
    }

    override fun close() {
        interpreter.close()
    }
}
