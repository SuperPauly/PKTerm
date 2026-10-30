package com.example.speech

import android.content.Context
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Lightweight on-device Unigram/SentencePiece tokenizer for Phonon-40M.
 * Parses tokenizer.json and runs exact Viterbi dynamic programming.
 */
class PhononTokenizer(context: Context, assetPath: String = "phonon_assets/tokenizer.json") {

    companion object {
        const val AUDIO_PROMPT_TOKEN_ID = 5 // <|audio_prompt|>
        const val AUDIO_BOS_TOKEN_ID = 4    // <|audio_bos|>
        const val PAD_TOKEN_ID = 3          // <pad>
        const val MAX_PIECE_LEN = 32
        const val METASPACE = "\u2581"
    }

    private data class VocabEntry(val id: Int, val score: Double)
    private val vocabMap = HashMap<String, VocabEntry>(4096)

    init {
        val jsonStr = context.assets.open(assetPath).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        val root = JSONObject(jsonStr)
        val modelObj = root.getJSONObject("model")
        val vocabArr = modelObj.getJSONArray("vocab")

        for (i in 0 until vocabArr.length()) {
            val entry = vocabArr.getJSONArray(i)
            val rawPiece = entry.getString(0).replace("\u0000", "")
            val score = entry.getDouble(1)
            vocabMap[rawPiece] = VocabEntry(i, score)
        }
    }

    /**
     * Encodes a prompt into token IDs using Unigram Viterbi dynamic programming.
     */
    fun encode(text: String): IntArray {
        if (text.isEmpty()) return IntArray(0)

        // SentencePiece metaspace preprocessing
        val normalized = METASPACE + text.replace(" ", METASPACE)
        val n = normalized.length

        // dp[i] = Triple(bestScore, bestLen, bestId)
        val bestScore = DoubleArray(n + 1) { -1e9 }
        val bestLen = IntArray(n + 1)
        val bestId = IntArray(n + 1) { -1 }

        bestScore[0] = 0.0

        for (i in 0 until n) {
            if (bestScore[i] <= -1e8) continue
            val maxL = minOf(n - i, MAX_PIECE_LEN)
            for (len in 1..maxL) {
                val sub = normalized.substring(i, i + len)
                val entry = vocabMap[sub]
                if (entry != null) {
                    val candidateScore = bestScore[i] + entry.score
                    if (candidateScore > bestScore[i + len]) {
                        bestScore[i + len] = candidateScore
                        bestLen[i + len] = len
                        bestId[i + len] = entry.id
                    }
                }
            }
        }

        // Backtrack
        val tokens = ArrayList<Int>()
        var curr = n
        while (curr > 0) {
            val len = bestLen[curr]
            val id = bestId[curr]
            if (id == -1 || len <= 0) {
                // Fallback character
                curr--
                continue
            }
            tokens.add(id)
            curr -= len
        }
        tokens.reverse()
        return tokens.toIntArray()
    }
}
