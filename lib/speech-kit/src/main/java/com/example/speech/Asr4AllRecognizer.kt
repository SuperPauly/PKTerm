package com.example.speech

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.charset.StandardCharsets

/**
 * On-device streaming speech recognition engine powered by Asr4All-M (Int8 LiteRT).
 *
 * Supported Signatures:
 * - vad_dft: 1.0s window (16,000 samples) -> 21 speech probabilities at 40ms intervals
 * - stream_c16r4: 19.5 frames (24,960 samples) -> 16 committed frames (20,480 samples / 1.28s)
 */
class Asr4AllRecognizer(
    context: Context,
    config: SpeechEngineConfig = SpeechEngineConfig()
) : Closeable {

    companion object {
        private const val TAG = "Asr4AllRecognizer"
        private const val MODEL_ASSET = "asr4all_m_int8.tflite"
        private const val META_ASSET = "asr4all_metadata.json"

        const val SAMPLE_RATE = 16000
        const val VAD_WINDOW_SAMPLES = 16000
        const val CHUNK_SAMPLES = 24960 // 19.5 frames
        const val COMMIT_SAMPLES = 20480 // 16 frames @ 1280 samples/frame
        const val FILTER_CACHE_SIZE = 1728000
        const val ATTN_CACHE_SIZE = 548354
        const val CTC_VOCAB_SIZE = 257
    }

    private val interpreter: Interpreter
    private val vocabList: List<String>
    private val blankId: Int

    // Pre-allocated static cache buffers to guarantee zero GC allocations during streaming
    private var filterCache = FloatArray(FILTER_CACHE_SIZE)
    private var attnCache = FloatArray(ATTN_CACHE_SIZE)

    // Pre-allocated reusable input/output containers
    private val vadInput = Array(1) { FloatArray(VAD_WINDOW_SAMPLES) }
    private val vadOutput = Array(1) { FloatArray(21) }

    private val streamInputPcm = Array(1) { FloatArray(CHUNK_SAMPLES) }
    private val streamOutCtc = Array(1) { Array(16) { FloatArray(CTC_VOCAB_SIZE) } }
    private val streamOutHidden = Array(1) { Array(16) { FloatArray(512) } }
    private var nextFilterCache = FloatArray(FILTER_CACHE_SIZE)
    private var nextAttnCache = FloatArray(ATTN_CACHE_SIZE)

    private var lastEmittedToken: Int = -1

    init {
        Log.i(
            TAG,
            "Initializing Asr4AllRecognizer with ${config.accelerationMode} (${config.effectiveNumThreads} threads)..."
        )
        val modelBuffer = HardwareAcceleration.loadMappedAsset(context, MODEL_ASSET)
        val options = HardwareAcceleration.createInterpreterOptions(config)
        interpreter = Interpreter(modelBuffer, options)

        // Load vocab mapping from metadata
        val metaJson = context.assets.open(META_ASSET).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        val root = JSONObject(metaJson)
        blankId = root.optInt("blank_id", 0)
        val vocabArr = root.getJSONArray("vocab")
        val list = ArrayList<String>(vocabArr.length())
        for (i in 0 until vocabArr.length()) {
            list.add(vocabArr.optString(i, ""))
        }
        vocabList = list
        Log.i(TAG, "Loaded vocab with ${vocabList.size} tokens. Blank ID: $blankId")
    }

    /**
     * Executes in-graph ARM64 NEON DFT Voice Activity Detection on a 1-second float32 PCM window.
     * @param pcm16000 16,000 samples @ 16 kHz mono float32 (values in [-1.0, 1.0])
     * @return 21 speech probabilities at 40ms intervals (values in [0.0, 1.0])
     */
    @Synchronized
    fun detectSpeech(pcm16000: FloatArray): FloatArray {
        require(pcm16000.size == VAD_WINDOW_SAMPLES) {
            "VAD expects exactly $VAD_WINDOW_SAMPLES samples, got ${pcm16000.size}"
        }
        System.arraycopy(pcm16000, 0, vadInput[0], 0, VAD_WINDOW_SAMPLES)

        val inputs = mapOf<String, Any>("args_0" to vadInput)
        val outputs = mapOf<String, Any>("output_0" to vadOutput)
        interpreter.runSignature(inputs, outputs, "vad_dft")

        return vadOutput[0].clone()
    }

    /**
     * Streams a 19.5-frame audio chunk (24,960 samples @ 16 kHz).
     * Advances acoustic state, carries filter/attention caches forward, and returns recognized text fragment.
     */
    @Synchronized
    fun streamChunk(pcm24960: FloatArray): RecognitionChunkResult {
        require(pcm24960.size == CHUNK_SAMPLES) {
            "streamChunk expects exactly $CHUNK_SAMPLES samples, got ${pcm24960.size}"
        }
        System.arraycopy(pcm24960, 0, streamInputPcm[0], 0, CHUNK_SAMPLES)

        val inputs = mapOf<String, Any>(
            "args_0" to streamInputPcm,
            "args_1" to filterCache,
            "args_2" to attnCache
        )
        val outputs = mapOf<String, Any>(
            "output_0" to streamOutCtc,
            "output_1" to streamOutHidden,
            "output_2" to nextFilterCache,
            "output_3" to nextAttnCache
        )

        interpreter.runSignature(inputs, outputs, "stream_c16r4")

        // Ping-pong cache pointers
        val tmpFilter = filterCache
        filterCache = nextFilterCache
        nextFilterCache = tmpFilter

        val tmpAttn = attnCache
        attnCache = nextAttnCache
        nextAttnCache = tmpAttn

        // Greedy CTC argmax decoding
        val textBuilder = StringBuilder()
        val committedTokens = IntArray(16)

        for (f in 0 until 16) {
            var bestIdx = 0
            var maxVal = streamOutCtc[0][f][0]
            for (c in 1 until CTC_VOCAB_SIZE) {
                if (streamOutCtc[0][f][c] > maxVal) {
                    maxVal = streamOutCtc[0][f][c]
                    bestIdx = c
                }
            }
            committedTokens[f] = bestIdx

            // CTC Collapse
            if (bestIdx != blankId && bestIdx != lastEmittedToken) {
                if (bestIdx < vocabList.size) {
                    textBuilder.append(vocabList[bestIdx])
                }
            }
            lastEmittedToken = bestIdx
        }

        return RecognitionChunkResult(
            textDelta = textBuilder.toString(),
            committedTokenIds = committedTokens
        )
    }

    /**
     * Streams speech recognition on an incoming Flow of audio chunks (e.g. 100ms chunks from microphone).
     * Emits recognized text deltas in real-time as the user speaks.
     */
    fun startStreamingRecognition(audioChunks: Flow<FloatArray>): Flow<String> = flow {
        reset()
        val ringBuffer = ArrayList<Float>(CHUNK_SAMPLES * 2)
        val chunkBuf = FloatArray(CHUNK_SAMPLES)

        try {
            audioChunks.collect { incoming ->
                for (s in incoming) {
                    ringBuffer.add(s)
                }

                while (ringBuffer.size >= CHUNK_SAMPLES) {
                    for (i in 0 until CHUNK_SAMPLES) {
                        chunkBuf[i] = ringBuffer[i]
                    }
                    val result = streamChunk(chunkBuf)
                    if (result.textDelta.isNotEmpty()) {
                        emit(result.textDelta)
                    }

                    // Advance by COMMIT_SAMPLES, preserving remaining samples for overlap
                    val remaining = ringBuffer.size - COMMIT_SAMPLES
                    val nextList = ArrayList<Float>(remaining)
                    for (i in COMMIT_SAMPLES until ringBuffer.size) {
                        nextList.add(ringBuffer[i])
                    }
                    ringBuffer.clear()
                    ringBuffer.addAll(nextList)
                }
            }

            // Flush remaining tail audio
            if (ringBuffer.isNotEmpty()) {
                chunkBuf.fill(0f)
                val toCopy = minOf(ringBuffer.size, CHUNK_SAMPLES)
                for (i in 0 until toCopy) {
                    chunkBuf[i] = ringBuffer[i]
                }
                val result = streamChunk(chunkBuf)
                if (result.textDelta.isNotEmpty()) {
                    emit(result.textDelta)
                }
            }
        } finally {
            reset()
        }
    }

    /**
     * Resets the internal streaming acoustic filter and attention caches.
     */
    @Synchronized
    fun reset() {
        filterCache.fill(0f)
        attnCache.fill(0f)
        lastEmittedToken = -1
    }

    override fun close() {
        interpreter.close()
    }

    data class RecognitionChunkResult(
        val textDelta: String,
        val committedTokenIds: IntArray
    )
}
