package com.graffitiime.engine

import org.json.JSONObject
import kotlin.math.min

data class PinyinCandidate(
    val text: String,
    val consumeChars: Int,
    val isPhrase: Boolean,
    val previewPinyin: String = ""
)

/**
 * Traditional Chinese Hanyu Pinyin input engine (toneless continuous typing + auto-segmentation).
 * Built directly from bopomofo_dict.json via deterministic Bopomofo -> Hanyu Pinyin conversion
 * (using 'v' for 'ü', e.g. lv / nv).
 */
class PinyinComposer(
    dictJson: String,
    private val lexicon: PhraseLexicon = PhraseLexicon(dictJson)
) {
    companion object {
        private val INITIALS = mapOf(
            "ㄅ" to "b", "ㄆ" to "p", "ㄇ" to "m", "ㄈ" to "f",
            "ㄉ" to "d", "ㄊ" to "t", "ㄋ" to "n", "ㄌ" to "l",
            "ㄍ" to "g", "ㄎ" to "k", "ㄏ" to "h",
            "ㄐ" to "j", "ㄑ" to "q", "ㄒ" to "x",
            "ㄓ" to "zh", "ㄔ" to "ch", "ㄕ" to "sh", "ㄖ" to "r",
            "ㄗ" to "z", "ㄘ" to "c", "ㄙ" to "s"
        )
        private val STANDALONE_INITIAL = mapOf(
            "ㄓ" to "zhi", "ㄔ" to "chi", "ㄕ" to "shi", "ㄖ" to "ri",
            "ㄗ" to "zi", "ㄘ" to "ci", "ㄙ" to "si"
        )
        private val ZERO_INITIAL = mapOf(
            "ㄚ" to "a", "ㄛ" to "o", "ㄜ" to "e", "ㄝ" to "eh",
            "ㄞ" to "ai", "ㄟ" to "ei", "ㄠ" to "ao", "ㄡ" to "ou",
            "ㄢ" to "an", "ㄣ" to "en", "ㄤ" to "ang", "ㄥ" to "eng", "ㄦ" to "er",
            "ㄧ" to "yi", "ㄧㄚ" to "ya", "ㄧㄛ" to "yo", "ㄧㄝ" to "ye", "ㄧㄜ" to "ye",
            "ㄧㄞ" to "yai", "ㄧㄠ" to "yao", "ㄧㄡ" to "you",
            "ㄧㄢ" to "yan", "ㄧㄣ" to "yin", "ㄧㄤ" to "yang", "ㄧㄥ" to "ying",
            "ㄨ" to "wu", "ㄨㄚ" to "wa", "ㄨㄛ" to "wo", "ㄨㄞ" to "wai", "ㄨㄟ" to "wei",
            "ㄨㄢ" to "wan", "ㄨㄣ" to "wen", "ㄨㄤ" to "wang", "ㄨㄥ" to "weng",
            "ㄩ" to "yu", "ㄩㄝ" to "yue", "ㄩㄢ" to "yuan", "ㄩㄣ" to "yun", "ㄩㄥ" to "yong"
        )
        private val FINALS = mapOf(
            "ㄚ" to "a", "ㄛ" to "o", "ㄜ" to "e", "ㄝ" to "e",
            "ㄞ" to "ai", "ㄟ" to "ei", "ㄠ" to "ao", "ㄡ" to "ou",
            "ㄢ" to "an", "ㄣ" to "en", "ㄤ" to "ang", "ㄥ" to "eng", "ㄦ" to "er",
            "ㄧ" to "i", "ㄧㄚ" to "ia", "ㄧㄛ" to "io", "ㄧㄝ" to "ie", "ㄧㄜ" to "ie",
            "ㄧㄞ" to "iai", "ㄧㄠ" to "iao", "ㄧㄡ" to "iu",
            "ㄧㄢ" to "ian", "ㄧㄣ" to "in", "ㄧㄤ" to "iang", "ㄧㄥ" to "ing",
            "ㄨ" to "u", "ㄨㄚ" to "ua", "ㄨㄛ" to "uo", "ㄨㄞ" to "uai", "ㄨㄟ" to "ui",
            "ㄨㄢ" to "uan", "ㄨㄣ" to "un", "ㄨㄤ" to "uang", "ㄨㄥ" to "ong",
            "ㄩ" to "v", "ㄩㄝ" to "ve", "ㄩㄢ" to "van", "ㄩㄣ" to "vn", "ㄩㄥ" to "iong"
        )
        private val TONES = setOf('ˊ', 'ˇ', 'ˋ', '˙')

        fun bopomofoToPinyin(bpmfSyllable: String): String? {
            val base = bpmfSyllable.trim().filter { it !in TONES }
            if (base.isEmpty()) return null
            STANDALONE_INITIAL[base]?.let { return it }
            ZERO_INITIAL[base]?.let { return it }
            val first = base[0].toString()
            val ini = INITIALS[first] ?: return null
            val rest = base.substring(1)
            if (rest.isEmpty()) return null
            val finRaw = FINALS[rest] ?: return null
            val fin = if ((ini == "j" || ini == "q" || ini == "x") && finRaw.startsWith("v")) {
                "u" + finRaw.substring(1)
            } else {
                finRaw
            }
            return ini + fin
        }
    }

    private val charsByPinyin: Map<String, List<String>>
    private val phrasesByPinyin: Map<String, List<String>>
    private val validSyllables: Set<String>
    private val allSyllablesSorted: List<String>

    var onPhraseCommitted: ((String) -> Unit)? = null

    var buffer: String = ""
        private set

    init {
        val root = JSONObject(dictJson)
        val charBuckets = HashMap<String, LinkedHashSet<String>>()
        val charsObj = root.optJSONObject("chars")
        if (charsObj != null) {
            val keys = charsObj.keys()
            while (keys.hasNext()) {
                val bpmf = keys.next()
                val py = bopomofoToPinyin(bpmf) ?: continue
                val arr = charsObj.getJSONArray(bpmf)
                val bucket = charBuckets.getOrPut(py) { LinkedHashSet() }
                for (i in 0 until arr.length()) {
                    bucket.add(arr.getString(i))
                }
            }
        }
        val rankedChars = HashMap<String, List<String>>(charBuckets.size)
        for ((py, set) in charBuckets) {
            rankedChars[py] = set.sortedByDescending { lexicon.getCharScore(it) }
        }
        charsByPinyin = rankedChars
        validSyllables = rankedChars.keys
        allSyllablesSorted = validSyllables.sorted()

        val phraseBuckets = HashMap<String, ArrayList<String>>()
        val phraseSeen = HashSet<String>()
        val phrasesObj = root.optJSONObject("phrases")
        if (phrasesObj != null) {
            val keys = phrasesObj.keys()
            while (keys.hasNext()) {
                val bpmfKey = keys.next()
                val pyParts = bpmfKey.split(" ").mapNotNull { bopomofoToPinyin(it) }
                if (pyParts.size < 2) continue
                val pyKey = pyParts.joinToString(" ")
                val arr = phrasesObj.getJSONArray(bpmfKey)
                val list = phraseBuckets.getOrPut(pyKey) { ArrayList() }
                for (i in 0 until arr.length()) {
                    val p = arr.getString(i)
                    if (phraseSeen.add("$pyKey\u0000$p")) {
                        list.add(p)
                    }
                }
            }
        }
        phrasesByPinyin = phraseBuckets
    }

    // Manual (user-added) phrase index: toneless pinyin key -> phrases
    private var indexedManualVersion = -1
    private val manualByPinyin = HashMap<String, MutableList<String>>()

    private fun ensureManualIndex() {
        if (indexedManualVersion == lexicon.manualVersion) return
        indexedManualVersion = lexicon.manualVersion
        manualByPinyin.clear()
        for (p in lexicon.manualPhraseList()) {
            for (reading in lexicon.bopomofoReadingsOf(p)) {
                val py = reading.map { bopomofoToPinyin(it) }
                if (py.any { it == null }) continue
                val key = py.joinToString(" ")
                val list = manualByPinyin.getOrPut(key) { ArrayList() }
                if (p !in list) list.add(p)
            }
        }
    }

    private fun phrasesForKey(key: String): List<String> {
        val manual = manualByPinyin[key]
        val dict = phrasesByPinyin[key]
        if (manual == null) return dict.orEmpty()
        if (dict == null) return manual
        return (manual + dict).distinct()
    }

    fun hasBuffer(): Boolean = buffer.isNotEmpty()

    fun clear() {
        buffer = ""
    }

    fun appendChar(ch: String): Boolean {
        val lower = ch.lowercase()
        if (lower.length != 1) return false
        val c = lower[0]
        if ((c in 'a'..'z' || c == '\'') && buffer.length < 32) {
            buffer += c
            return true
        }
        return false
    }

    fun backspace(): Boolean {
        if (buffer.isNotEmpty()) {
            buffer = buffer.dropLast(1)
            return true
        }
        return false
    }

    fun replaceLastChar(newCh: String): Boolean {
        if (buffer.isEmpty()) return false
        val lower = newCh.lowercase()
        if (lower.length != 1 || lower[0] !in 'a'..'z') return false
        buffer = buffer.dropLast(1) + lower
        return true
    }

    private data class SegToken(
        val text: String,
        val startIdx: Int,
        val endIdx: Int,
        val isComplete: Boolean
    )

    private fun segmentBuffer(raw: String): List<SegToken> {
        if (raw.isEmpty()) return emptyList()
        val tokens = ArrayList<SegToken>()
        var idx = 0
        while (idx < raw.length) {
            if (raw[idx] == '\'') {
                idx++
                continue
            }
            var end = idx
            while (end < raw.length && raw[end] != '\'') end++
            tokens.addAll(segmentChunk(raw, idx, end))
            idx = end
        }
        return tokens
    }

    /**
     * DP segmentation of a continuous lowercase a-z chunk into valid Hanyu Pinyin syllables,
     * allowing a trailing incomplete prefix so candidates update live on every letter.
     */
    private fun segmentChunk(raw: String, chunkStart: Int, chunkEnd: Int): List<SegToken> {
        val len = chunkEnd - chunkStart
        if (len <= 0) return emptyList()

        data class State(val score: Double, val tokens: List<SegToken>)

        val dp = arrayOfNulls<State>(len + 1)
        dp[0] = State(0.0, emptyList())

        for (i in 0 until len) {
            val cur = dp[i] ?: continue
            val maxL = min(6, len - i)
            for (l in 1..maxL) {
                val sub = raw.substring(chunkStart + i, chunkStart + i + l)
                val complete = validSyllables.contains(sub)
                val isTrailingPrefix = !complete && (i + l == len) && hasSyllablePrefix(sub)
                if (!complete && !isTrailingPrefix) continue

                // Prefer fewer, longer valid syllables (each syllable pays a split cost -2.0)
                val stepScore = if (complete) {
                    l * 1.5 - 2.0
                } else {
                    l * 0.5 - 5.0
                }
                val candScore = cur.score + stepScore
                val prev = dp[i + l]
                if (prev == null || candScore > prev.score) {
                    dp[i + l] = State(
                        candScore,
                        cur.tokens + SegToken(sub, chunkStart + i, chunkStart + i + l, complete)
                    )
                }
            }
        }

        val full = dp[len]
        if (full != null) return full.tokens

        // Fallback: take furthest reachable valid state + remainder as raw token
        for (k in len - 1 downTo 0) {
            val st = dp[k]
            if (st != null) {
                val rem = raw.substring(chunkStart + k, chunkEnd)
                return st.tokens + SegToken(rem, chunkStart + k, chunkEnd, false)
            }
        }
        return listOf(SegToken(raw.substring(chunkStart, chunkEnd), chunkStart, chunkEnd, false))
    }

    private fun hasSyllablePrefix(prefix: String): Boolean {
        for (s in allSyllablesSorted) {
            if (s.startsWith(prefix)) return true
            if (s > prefix && !s.startsWith(prefix)) break
        }
        return false
    }

    fun displayString(): String {
        if (buffer.isEmpty()) return ""
        return segmentBuffer(buffer).joinToString(" ") { it.text }
    }

    fun getCandidates(limit: Int = 24): List<PinyinCandidate> {
        if (buffer.isEmpty()) return emptyList()
        val tokens = segmentBuffer(buffer)
        if (tokens.isEmpty()) return emptyList()

        val results = ArrayList<PinyinCandidate>(limit)
        val seen = HashSet<String>()

        val completeTokens = tokens.takeWhile { it.isComplete }
        ensureManualIndex()

        // 1. Multi-syllable phrases matching from start (longest first, up to 8 syllables for manual phrases)
        val maxPhraseSyl = min(completeTokens.size, PhraseLexicon.MAX_MANUAL_LEN)
        for (count in maxPhraseSyl downTo 2) {
            val key = completeTokens.subList(0, count).joinToString(" ") { it.text }
            val consume = completeTokens[count - 1].endIdx
            val pList = phrasesForKey(key)
            if (pList.isEmpty()) continue
            val sorted = pList.sortedByDescending { lexicon.getPhraseBonus(it) }
            for (p in sorted) {
                if (seen.add(p)) {
                    results.add(PinyinCandidate(p, consume, isPhrase = true))
                    if (results.size >= limit) return results
                }
            }
        }

        // 2. If > 2 complete syllables and no single phrase covered the whole sequence, compose DP sentence
        if (completeTokens.size >= 2) {
            val fullConsume = completeTokens.last().endIdx
            val composed = composeSentence(completeTokens)
            if (composed != null && seen.add(composed)) {
                results.add(0, PinyinCandidate(composed, fullConsume, isPhrase = true))
            }
        }

        // 3. Exact single-character candidates for the first syllable
        val first = tokens[0]
        if (first.isComplete) {
            val exact = charsByPinyin[first.text].orEmpty()
                .sortedByDescending { lexicon.getCharScore(it) }
            for (ch in exact) {
                if (seen.add(ch)) {
                    results.add(PinyinCandidate(ch, first.endIdx, isPhrase = false))
                    if (results.size >= limit) return results
                }
            }
        } else {
            // 4. Prefix matching when user hasn't finished typing the first syllable (e.g. "zh", "n")
            val pref = first.text
            for (syl in allSyllablesSorted) {
                if (!syl.startsWith(pref)) continue
                val list = charsByPinyin[syl] ?: continue
                for (ch in list.take(3)) {
                    if (seen.add(ch)) {
                        results.add(
                            PinyinCandidate(
                                text = ch,
                                consumeChars = first.endIdx,
                                isPhrase = false,
                                previewPinyin = syl.removePrefix(pref)
                            )
                        )
                        if (results.size >= limit) return results
                    }
                }
            }
        }

        return results.take(limit)
    }

    /**
     * Greedy/DP multi-phrase composition for long Pinyin sequences (e.g., "ni hao ma" -> "你好嗎").
     */
    private fun composeSentence(tokens: List<SegToken>): String? {
        val n = tokens.size
        if (n < 2) return null

        data class Node(val score: Double, val text: String)
        val dp = arrayOfNulls<Node>(n + 1)
        dp[0] = Node(0.0, "")

        for (i in 0 until n) {
            val cur = dp[i] ?: continue
            // Try phrases of length 2..8 (dictionary phrases are <= 4; manual phrases may be longer)
            val maxL = min(PhraseLexicon.MAX_MANUAL_LEN, n - i)
            for (l in maxL downTo 2) {
                val key = tokens.subList(i, i + l).joinToString(" ") { it.text }
                val pList = phrasesForKey(key)
                if (pList.isEmpty()) continue
                val bestP = pList.maxByOrNull { lexicon.getPhraseBonus(it) } ?: continue
                val sc = cur.score + lexicon.getPhraseBonus(bestP) + 2.0 * l
                val prev = dp[i + l]
                if (prev == null || sc > prev.score) {
                    dp[i + l] = Node(sc, cur.text + bestP)
                }
            }
            // Try single char
            val cList = charsByPinyin[tokens[i].text]
            if (!cList.isNullOrEmpty()) {
                val bestC = cList.maxByOrNull { lexicon.getCharScore(it) } ?: cList[0]
                val sc = cur.score + lexicon.getCharScore(bestC)
                val prev = dp[i + 1]
                if (prev == null || sc > prev.score) {
                    dp[i + 1] = Node(sc, cur.text + bestC)
                }
            }
        }
        return dp[n]?.text?.takeIf { it.length >= 2 }
    }

    fun commitTop(): String? {
        if (buffer.isEmpty()) return null
        val cands = getCandidates()
        if (cands.isEmpty()) {
            val raw = buffer
            buffer = ""
            return raw
        }
        return commitCandidate(0)
    }

    fun commitCandidate(index: Int): String? {
        val cands = getCandidates()
        if (index !in cands.indices) return null
        val picked = cands[index]
        lexicon.recordUsage(picked.text)
        onPhraseCommitted?.invoke(picked.text)

        val nextStart = picked.consumeChars.coerceIn(0, buffer.length)
        buffer = buffer.substring(nextStart).trimStart('\'')
        return picked.text
    }

    fun commitRaw(): String {
        val raw = buffer
        buffer = ""
        return raw
    }
}
