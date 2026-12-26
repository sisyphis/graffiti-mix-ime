package com.graffitiime.engine

import org.json.JSONObject
import kotlin.math.min

/**
 * Shared Traditional Chinese character & phrase lexicon built from bopomofo_dict.json,
 * combined with persistent user-learned phrase frequencies.
 */
class PhraseLexicon(dictJson: String) {

    private val phraseScores = HashMap<String, Double>()
    private val charScores = HashMap<String, Double>()
    private val userFreq = HashMap<String, Int>()

    init {
        val root = JSONObject(dictJson)
        val charOcc = HashMap<String, Int>()

        val phrasesObj = root.optJSONObject("phrases")
        if (phrasesObj != null) {
            val keys = phrasesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = phrasesObj.getJSONArray(k)
                for (i in 0 until arr.length()) {
                    val p = arr.getString(i)
                    // Higher bonus for longer and higher-ranked phrases
                    val rankBonus = (1.2 - i * 0.15).coerceAtLeast(0.2)
                    val score = 4.2 * p.length + rankBonus
                    val prev = phraseScores[p]
                    if (prev == null || score > prev) {
                        phraseScores[p] = score
                    }
                    for (ch in p) {
                        val s = ch.toString()
                        charOcc[s] = (charOcc[s] ?: 0) + 1
                    }
                }
            }
        }

        val charsObj = root.optJSONObject("chars")
        if (charsObj != null) {
            val keys = charsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = charsObj.getJSONArray(k)
                for (i in 0 until arr.length()) {
                    val ch = arr.getString(i)
                    val rankScore = (1.0 - i * 0.03).coerceAtLeast(0.05)
                    val occScore = min((charOcc[ch] ?: 0) * 0.04, 1.4)
                    val total = rankScore + occScore
                    val prev = charScores[ch]
                    if (prev == null || total > prev) {
                        charScores[ch] = total
                    }
                }
            }
        }
    }

    fun loadUserFrequencies(freqMap: Map<String, Int>) {
        userFreq.clear()
        userFreq.putAll(freqMap)
    }

    fun recordUsage(text: String) {
        if (text.isEmpty()) return
        userFreq[text] = (userFreq[text] ?: 0) + 1
    }

    fun clearUserFrequencies() {
        userFreq.clear()
    }

    fun getUserCount(text: String): Int = userFreq[text] ?: 0

    fun isKnownPhrase(text: String): Boolean =
        text.length >= 2 && (phraseScores.containsKey(text) || (userFreq[text] ?: 0) > 0)

    fun getPhraseBonus(text: String): Double {
        if (text.length < 2) return 0.0
        val base = phraseScores[text] ?: 0.0
        val uCount = userFreq[text] ?: 0
        val userBonus = if (uCount > 0) 5.5 * text.length + min(uCount * 1.4, 10.0) else 0.0
        return maxOf(base, userBonus) + if (base > 0.0 && uCount > 0) min(uCount * 1.2, 6.0) else 0.0
    }

    fun getCharScore(ch: String): Double {
        val base = charScores[ch] ?: 0.0
        val uCount = userFreq[ch] ?: 0
        return base + min(uCount * 0.35, 2.5)
    }
}
