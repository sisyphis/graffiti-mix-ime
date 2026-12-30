package com.graffitiime.engine

import org.json.JSONObject
import kotlin.math.min

/**
 * Shared Traditional Chinese character & phrase lexicon built from bopomofo_dict.json,
 * combined with persistent user-learned phrase frequencies and manually added phrases.
 */
class PhraseLexicon(dictJson: String) {

    companion object {
        /** Single-radical Chinese numerals that easily chain into meaningless Boshiamy combos. */
        const val CHINESE_NUMERALS = "一二三四五六七八九十"
        const val MAX_MANUAL_LEN = 8
        private const val MAX_READINGS_PER_CHAR = 3
        private const val MAX_READING_COMBOS = 16

        fun isNumeralChain(text: String): Boolean =
            text.length >= 2 && text.all { it in CHINESE_NUMERALS }
    }

    private val phraseScores = HashMap<String, Double>()
    private val charScores = HashMap<String, Double>()
    private val userFreq = HashMap<String, Int>()
    private val manualPhrases = LinkedHashSet<String>()
    /** prevChar -> distinct following 1-char continuations ranked by best phrase score. */
    private val followingChars = HashMap<Char, List<String>>()
    /** prevChar -> following 1-char continuations from user-learned & manual phrases. */
    private val userFollowingChars = HashMap<Char, LinkedHashSet<String>>()

    /** char -> Bopomofo syllables (with tone marks, as used in dict keys), most common reading first. */
    private val charReadings = HashMap<Char, List<String>>()

    /** Incremented whenever the manual phrase set changes so composers can rebuild their indexes. */
    var manualVersion: Int = 0
        private set

    init {
        val root = JSONObject(dictJson)
        val charOcc = HashMap<String, Int>()
        val followRaw = HashMap<Char, HashMap<String, Double>>()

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
                    for (idx in 0 until p.length - 1) {
                        val nextCh = p[idx + 1].toString()
                        val m = followRaw.getOrPut(p[idx]) { HashMap() }
                        val prevS = m[nextCh]
                        if (prevS == null || score > prevS) m[nextCh] = score
                    }
                    for (ch in p) {
                        val s = ch.toString()
                        charOcc[s] = (charOcc[s] ?: 0) + 1
                    }
                }
            }
        }
        for ((ch, m) in followRaw) {
            followingChars[ch] = m.entries
                .sortedByDescending { it.value }
                .take(48)
                .map { it.key }
        }

        val readingRanks = HashMap<Char, ArrayList<Pair<String, Int>>>()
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
                    if (ch.length == 1) {
                        readingRanks.getOrPut(ch[0]) { ArrayList() }.add(k to i)
                    }
                }
            }
        }
        for ((ch, list) in readingRanks) {
            charReadings[ch] = list.sortedBy { it.second }.map { it.first }.distinct()
        }
    }

    private fun indexUserFollowing(text: String) {
        if (text.length < 2) return
        for (i in 0 until text.length - 1) {
            userFollowingChars.getOrPut(text[i]) { LinkedHashSet() }.add(text[i + 1].toString())
        }
    }

    private fun rebuildUserFollowing() {
        userFollowingChars.clear()
        for (p in manualPhrases) indexUserFollowing(p)
        for ((p, count) in userFreq) {
            if (count > 0) indexUserFollowing(p)
        }
    }

    /**
     * Returns likely single-character continuations that form a known phrase after [prevChar].
     * Manual and user-learned phrases are placed first so they are never crowded out.
     */
    fun getFollowingChars(prevChar: Char, limit: Int = 40): List<String> {
        val userSet = userFollowingChars[prevChar]
        val base = followingChars[prevChar].orEmpty()
        if (userSet.isNullOrEmpty()) {
            return if (base.size > limit) base.take(limit) else base
        }
        val out = LinkedHashSet<String>(min(limit, userSet.size + base.size))
        for (s in userSet) {
            out.add(s)
            if (out.size >= limit) return out.toList()
        }
        for (s in base) {
            out.add(s)
            if (out.size >= limit) break
        }
        return out.toList()
    }

    fun loadUserFrequencies(freqMap: Map<String, Int>) {
        userFreq.clear()
        userFreq.putAll(freqMap)
        rebuildUserFollowing()
    }

    fun recordUsage(text: String) {
        if (text.isEmpty()) return
        userFreq[text] = (userFreq[text] ?: 0) + 1
        indexUserFollowing(text)
    }

    fun clearUserFrequencies() {
        userFreq.clear()
        rebuildUserFollowing()
    }

    fun getUserCount(text: String): Int = userFreq[text] ?: 0

    // ---------- Manual (user-added) phrases ----------

    fun loadManualPhrases(phrases: Collection<String>) {
        manualPhrases.clear()
        for (p in phrases) {
            val clean = p.trim()
            if (clean.length in 2..MAX_MANUAL_LEN) manualPhrases.add(clean)
        }
        rebuildUserFollowing()
        manualVersion++
    }

    /** Returns true if newly added (false if invalid or already present). */
    fun addManualPhrase(text: String): Boolean {
        val clean = text.trim()
        if (clean.length !in 2..MAX_MANUAL_LEN) return false
        userFreq[clean] = maxOf(userFreq[clean] ?: 0, 1)
        indexUserFollowing(clean)
        if (!manualPhrases.add(clean)) return false
        manualVersion++
        return true
    }

    fun isManualPhrase(text: String): Boolean = text in manualPhrases

    fun manualPhraseList(): List<String> = manualPhrases.toList()

    /**
     * All plausible Bopomofo readings of [text] (each reading = one syllable per char).
     * Polyphonic characters expand into several readings (capped) so either pronunciation works.
     * Returns empty if any character has no known reading.
     */
    fun bopomofoReadingsOf(text: String): List<List<String>> {
        if (text.isEmpty()) return emptyList()
        var combos: List<List<String>> = listOf(emptyList())
        for (ch in text) {
            val readings = charReadings[ch]?.take(MAX_READINGS_PER_CHAR) ?: return emptyList()
            val next = ArrayList<List<String>>()
            outer@ for (prefix in combos) {
                for (r in readings) {
                    next.add(prefix + r)
                    if (next.size >= MAX_READING_COMBOS) break@outer
                }
            }
            combos = next
        }
        return combos
    }

    // ---------- Scoring ----------

    fun isKnownPhrase(text: String): Boolean =
        text.length >= 2 && (phraseScores.containsKey(text) || (userFreq[text] ?: 0) > 0 || text in manualPhrases)

    fun getPhraseBonus(text: String): Double {
        if (text.length < 2) return 0.0
        val base = phraseScores[text] ?: 0.0
        val manual = text in manualPhrases
        val uCount = maxOf(userFreq[text] ?: 0, if (manual) 4 else 0)
        val userBonus = if (uCount > 0) 5.5 * text.length + min(uCount * 1.4, 10.0) else 0.0
        val manualBonus = if (manual) 3.0 else 0.0
        return maxOf(base, userBonus) + manualBonus +
            if (base > 0.0 && uCount > 0) min(uCount * 1.2, 6.0) else 0.0
    }

    fun getCharScore(ch: String): Double {
        val base = charScores[ch] ?: 0.0
        val uCount = userFreq[ch] ?: 0
        return base + min(uCount * 0.35, 2.5)
    }
}
