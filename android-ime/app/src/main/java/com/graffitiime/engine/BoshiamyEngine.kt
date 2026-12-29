package com.graffitiime.engine

data class CinMeta(
    val ename: String = "custom",
    val cname: String = "自訂 .cin",
    val selkey: String = "1234567890"
)

data class ParsedCin(
    val meta: CinMeta,
    val entries: Map<String, List<String>>,
    val entryCount: Int
)

enum class BoshiamyCandidateKind {
    /** Exact single-code match consuming the whole buffer. */
    EXACT,
    /** Continuous-typing multi-word segmentation consuming the whole buffer. */
    FULL_PHRASE,
    /** Partial prefix match consuming only the front portion of the buffer. */
    PARTIAL,
    /** Prefix/completion prediction (code longer than buffer). */
    PREFIX
}

data class BoshiamyCandidate(
    val text: String,
    val code: String,
    val exact: Boolean,
    val consumeLength: Int = code.length,
    val kind: BoshiamyCandidateKind = if (exact) BoshiamyCandidateKind.EXACT else BoshiamyCandidateKind.PREFIX
)

interface BoshiamyStore {
    val cname: String
    val entryCount: Int
    fun getExact(code: String): List<String>
    fun getByPrefix(prefix: String, limit: Int): List<Pair<String, String>>
    fun hasPrefix(prefix: String): Boolean
    fun findByPrefixAndWords(prefix: String, words: Set<String>, limit: Int = 4): List<Pair<String, String>> = emptyList()
}

/**
 * Standard OpenVanilla / XCIN / gcin .cin parser.
 */
object CinParser {
    fun parse(text: String): ParsedCin {
        val clean = text.removePrefix("\uFEFF")
        var ename = "custom"
        var cname = "自訂 .cin"
        var selkey = "1234567890"
        val table = LinkedHashMap<String, MutableList<String>>()
        var inChardef = false
        var entryCount = 0

        for (rawLine in clean.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            if (line.startsWith("%")) {
                val parts = line.split(Regex("\\s+"))
                val dir = parts[0].lowercase()
                when (dir) {
                    "%ename" -> if (parts.size >= 2) ename = parts.drop(1).joinToString(" ")
                    "%cname" -> if (parts.size >= 2) cname = parts.drop(1).joinToString(" ")
                    "%selkey" -> if (parts.size >= 2) selkey = parts[1]
                    "%chardef" -> inChardef = parts.getOrNull(1)?.lowercase() == "begin"
                    "%keyname" -> inChardef = false
                }
                continue
            }

            if (!inChardef) continue

            val sepIdx = line.indexOfFirst { it.isWhitespace() }
            if (sepIdx <= 0) continue
            val key = line.substring(0, sepIdx).lowercase()
            val value = line.substring(sepIdx).trim()
            if (value.isEmpty()) continue

            val list = table.getOrPut(key) { ArrayList() }
            if (!list.contains(value)) {
                list.add(value)
                entryCount++
            }
        }

        return ParsedCin(CinMeta(ename, cname, selkey), table, entryCount)
    }
}

class InMemoryBoshiamyStore(parsed: ParsedCin) : BoshiamyStore {
    override val cname: String = parsed.meta.cname
    override val entryCount: Int = parsed.entryCount
    private val map: Map<String, List<String>> = parsed.entries

    override fun getExact(code: String): List<String> = map[code].orEmpty()

    override fun getByPrefix(prefix: String, limit: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(limit)
        for ((k, words) in map) {
            if (k.length > prefix.length && k.startsWith(prefix)) {
                for (w in words) {
                    out.add(k to w)
                    if (out.size >= limit) return out
                }
            }
        }
        return out
    }

    override fun hasPrefix(prefix: String): Boolean = map.keys.any { it.startsWith(prefix) }

    override fun findByPrefixAndWords(prefix: String, words: Set<String>, limit: Int): List<Pair<String, String>> {
        if (prefix.isEmpty() || words.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<Pair<String, String>>(limit)
        for ((k, list) in map) {
            if (k.length > prefix.length && k.startsWith(prefix)) {
                for (w in list) {
                    if (w in words) {
                        out.add(k to w)
                        if (out.size >= limit) return out
                    }
                }
            }
        }
        return out
    }
}

/**
 * Boshiamy (嘸蝦米) radical buffer & lookup engine.
 * Supports both classic single-character mode (with 'v' 2nd-candidate shortcut)
 * and continuous multi-word auto-segmentation powered by Viterbi beam search + PhraseLexicon.
 */
class BoshiamyEngine(
    private var store: BoshiamyStore,
    private val lexicon: PhraseLexicon? = null
) {
    companion object {
        private const val MAX_SINGLE_LEN = 5
        private const val MAX_CONTINUOUS_LEN = 32
        private const val BEAM_WIDTH = 16
        private const val PHRASE_SUFFIX_MAX = PhraseLexicon.MAX_MANUAL_LEN
    }

    /** True for 一~十 numeral-only chains (len >= 2) that the user has NOT manually added. */
    private fun isSuppressedNumeralChain(text: String): Boolean =
        PhraseLexicon.isNumeralChain(text) && lexicon?.isManualPhrase(text) != true

    var continuousMode: Boolean = false
    var onPhraseCommitted: ((String) -> Unit)? = null

    var buffer: String = ""
        private set

    private val exactCache = HashMap<String, List<String>>()
    /** Accumulates pieces chosen during segmented continuous typing until the buffer clears. */
    private val ldChain = ArrayList<String>()

    val tableName: String get() = store.cname
    val entryCount: Int get() = store.entryCount

    fun setStore(newStore: BoshiamyStore) {
        if (store !== newStore) {
            store = newStore
            exactCache.clear()
            buffer = ""
            ldChain.clear()
        }
    }

    fun invalidateCache() {
        exactCache.clear()
    }

    fun clear() {
        buffer = ""
        ldChain.clear()
    }

    fun backspace(): Boolean {
        if (buffer.isNotEmpty()) {
            buffer = buffer.dropLast(1)
            return true
        }
        return false
    }

    private fun getExactCached(code: String): List<String> {
        return exactCache.getOrPut(code) { store.getExact(code) }
    }

    /**
     * Append a lowercase radical letter a-z.
     * In classic mode (continuousMode == false), supports 'v' second-candidate selection
     * when buffer+'v' is not a valid radical.
     * Returns committed text if auto-selected, else null.
     */
    fun appendChar(ch: String): String? {
        val lower = ch.lowercase()
        if (!continuousMode && lower == "v" && buffer.isNotEmpty()) {
            val withV = buffer + "v"
            val exactNow = getExactCached(buffer)
            if (exactNow.size >= 2 && getExactCached(withV).isEmpty() && !store.hasPrefix(withV)) {
                val chosen = exactNow[1]
                buffer = ""
                ldChain.clear()
                recordCommitted(chosen)
                return chosen
            }
        }
        val maxLen = if (continuousMode) MAX_CONTINUOUS_LEN else MAX_SINGLE_LEN
        if (buffer.length < maxLen) {
            buffer += lower
        }
        return null
    }

    fun commitTop(): String? {
        if (buffer.isEmpty()) return null
        val cands = getCandidates()
        if (cands.isEmpty()) {
            val raw = buffer
            buffer = ""
            ldChain.clear()
            return raw
        }
        return commitCandidate(0)
    }

    fun commitCandidate(index: Int): String? {
        val cands = getCandidates()
        if (index !in cands.indices) return null
        val chosen = cands[index]
        val consume = chosen.consumeLength.coerceIn(0, buffer.length)
        buffer = if (consume >= buffer.length) "" else buffer.substring(consume)
        recordCommitted(chosen.text)

        if (continuousMode) {
            if (buffer.isNotEmpty()) {
                val currentLen = ldChain.sumOf { it.length } + chosen.text.length
                if (currentLen <= 6) {
                    ldChain.add(chosen.text)
                } else {
                    ldChain.clear()
                }
            } else if (ldChain.isNotEmpty()) {
                val combined = ldChain.joinToString("") + chosen.text
                ldChain.clear()
                if (combined.length in 2..6 && !isSuppressedNumeralChain(combined)) {
                    lexicon?.recordUsage(combined)
                    onPhraseCommitted?.invoke(combined)
                }
            }
        } else {
            ldChain.clear()
        }

        return chosen.text
    }

    private fun recordCommitted(text: String) {
        if (text.isEmpty()) return
        if (text.length <= 6) {
            lexicon?.recordUsage(text)
            onPhraseCommitted?.invoke(text)
        } else {
            // Also learn known 2-4 char chunks inside longer committed sentences
            lexicon?.let { lex ->
                var i = 0
                while (i < text.length) {
                    var matched = false
                    for (len in minOf(4, text.length - i) downTo 2) {
                        val sub = text.substring(i, i + len)
                        if (lex.isKnownPhrase(sub) && !isSuppressedNumeralChain(sub)) {
                            lex.recordUsage(sub)
                            onPhraseCommitted?.invoke(sub)
                            i += len
                            matched = true
                            break
                        }
                    }
                    if (!matched) i++
                }
            }
        }
    }

    private data class BeamHyp(
        val text: String,
        val score: Double,
        val matchedPhrase: Boolean,
        val coveredMask: Long,
        val singleCodeCount: Int,
        val isWholeKnownPhrase: Boolean
    ) {
        val phraseCoveredChars: Int get() = java.lang.Long.bitCount(coveredMask)
        val fullCoverage: Boolean get() = text.isNotEmpty() && phraseCoveredChars >= text.length
    }

    private fun runBeamSegmentation(buf: String): Array<List<BeamHyp>> {
        val n = buf.length
        val dp = Array<List<BeamHyp>>(n + 1) { emptyList() }
        dp[0] = listOf(BeamHyp("", 0.0, false, 0L, 0, false))

        for (pos in 0 until n) {
            val prevHyps = dp[pos]
            if (prevHyps.isEmpty()) continue
            val maxCodeLen = minOf(MAX_SINGLE_LEN, n - pos)

            for (codeLen in 1..maxCodeLen) {
                val code = buf.substring(pos, pos + codeLen)
                val words = getExactCached(code)
                if (words.isEmpty()) continue

                val nextPos = pos + codeLen
                val bucket = HashMap<String, BeamHyp>()
                for (existing in dp[nextPos]) {
                    bucket[existing.text] = existing
                }

                for (hyp in prevHyps) {
                    val wordLimit = minOf(words.size, 12)
                    for (idx in 0 until wordLimit) {
                        val w = words[idx]
                        val newText = hyp.text + w
                        var bestPhraseBonus = 0.0
                        var bestPhraseLen = 0
                        if (lexicon != null && newText.length >= 2) {
                            val maxP = minOf(PHRASE_SUFFIX_MAX, newText.length)
                            for (pLen in 2..maxP) {
                                val suf = newText.substring(newText.length - pLen)
                                // 一~十 are single-radical chars: chains like 三一一 / 二十十 / 四六六 are
                                // almost always accidental splits of a real 3-code char (紐 / 萃 / 已),
                                // so dictionary numeral phrases never earn a bonus here unless manually added.
                                if (isSuppressedNumeralChain(suf)) continue
                                val b = lexicon.getPhraseBonus(suf)
                                if (b > bestPhraseBonus) {
                                    bestPhraseBonus = b
                                    bestPhraseLen = pLen
                                }
                            }
                        }
                        // Only expand deeper candidates (idx >= 4) if they actually complete a phrase
                        if (idx >= 4 && bestPhraseBonus <= 0.0) continue

                        // Balance per-character split penalty (-2.1) with code length and character frequency:
                        // - Arbitrary 1-code chars pay an extra fragmentation penalty (-0.65) so compact multi-code
                        //   words (e.g. fwv+eei -> 匯出) decisively beat fragmented chains (爆要出 / 四五要一一後).
                        // - High-frequency grammatical particles (的/了/嗎/呢/吧/著/過/們) are exempt from the extra
                        //   1-code penalty so natural sentences like 夢想中的輸入法 stay intact.
                        // - A 1-code numeral following another numeral pays an extra chain penalty (-1.5).
                        val charScore = (lexicon?.getCharScore(w) ?: 0.0) * 0.70
                        val isParticle = w.length == 1 && w[0] in "的了嗎呢吧著過們"
                        val singleCodePenalty = if (codeLen == 1 && bestPhraseBonus <= 0.0 && !isParticle) -0.65 else 0.0
                        val repeatedParticlePenalty = if (
                            isParticle && bestPhraseBonus <= 0.0 &&
                            hyp.text.isNotEmpty() && hyp.text.last() == w[0]
                        ) -2.5 else 0.0
                        val numeralChainPenalty = if (
                            codeLen == 1 && bestPhraseBonus <= 0.0 &&
                            w.length == 1 && w[0] in PhraseLexicon.CHINESE_NUMERALS &&
                            hyp.text.isNotEmpty() && hyp.text.last() in PhraseLexicon.CHINESE_NUMERALS
                        ) -1.5 else 0.0
                        val stepScore = codeLen * 1.05 - 2.10 + singleCodePenalty + repeatedParticlePenalty + numeralChainPenalty -
                            idx * 0.55 + charScore + bestPhraseBonus
                        val totalScore = hyp.score + stepScore
                        var newMask = hyp.coveredMask
                        if (bestPhraseLen > 0) {
                            val start = newText.length - bestPhraseLen
                            val end = minOf(newText.length, 63)
                            for (bit in start until end) {
                                newMask = newMask or (1L shl bit)
                            }
                        }
                        val wholeKnown = newText.length >= 2 &&
                            lexicon?.isKnownPhrase(newText) == true &&
                            !isSuppressedNumeralChain(newText)
                        val cand = BeamHyp(
                            text = newText,
                            score = totalScore,
                            matchedPhrase = hyp.matchedPhrase || bestPhraseBonus > 0.0,
                            coveredMask = newMask,
                            singleCodeCount = hyp.singleCodeCount + if (codeLen == 1) 1 else 0,
                            isWholeKnownPhrase = wholeKnown
                        )
                        val old = bucket[newText]
                        if (old == null || cand.score > old.score) {
                            bucket[newText] = cand
                        }
                    }
                }

                dp[nextPos] = bucket.values
                    .sortedByDescending { it.score }
                    .take(BEAM_WIDTH)
            }
        }
        return dp
    }

    private fun isFragmentedNoise(hyp: BeamHyp, bufferLen: Int): Boolean {
        if (isSuppressedNumeralChain(hyp.text)) return true
        if (hyp.text.length >= 3 && hyp.singleCodeCount == hyp.text.length && lexicon?.isKnownPhrase(hyp.text) != true) {
            return true
        }
        if (hyp.text.length < 3) return false
        val avgCodeLen = bufferLen.toDouble() / hyp.text.length
        val phraseCoverage = hyp.phraseCoveredChars.toDouble() / hyp.text.length
        return (avgCodeLen < 1.85 || hyp.singleCodeCount >= 3) && phraseCoverage < 0.60
    }

    fun getCandidates(limit: Int = 16): List<BoshiamyCandidate> {
        if (buffer.isEmpty()) return emptyList()
        if (!continuousMode) {
            return getClassicCandidates(limit)
        }
        return getContinuousCandidates(limit)
    }

    private fun getClassicCandidates(limit: Int): List<BoshiamyCandidate> {
        val results = ArrayList<BoshiamyCandidate>(limit)
        val seen = HashSet<String>()

        for (w in getExactCached(buffer)) {
            if (seen.add(w)) {
                results.add(BoshiamyCandidate(w, buffer, exact = true, consumeLength = buffer.length))
            }
        }

        if (results.size < limit) {
            for ((k, w) in store.getByPrefix(buffer, limit - results.size + 4)) {
                if (seen.add(w)) {
                    results.add(BoshiamyCandidate(w, k, exact = false, consumeLength = buffer.length))
                    if (results.size >= limit) break
                }
            }
        }
        return results
    }

    private fun getContinuousCandidates(limit: Int): List<BoshiamyCandidate> {
        val results = ArrayList<BoshiamyCandidate>(limit)
        val seen = HashSet<String>()
        val n = buffer.length

        val directExact = if (n <= MAX_SINGLE_LEN) getExactCached(buffer) else emptyList()
        val dp = runBeamSegmentation(buffer)
        val fullHyps = dp[n]

        val meaningfulFull = fullHyps.filter { !isFragmentedNoise(it, n) }
        val phraseFull = meaningfulFull.filter {
            it.matchedPhrase && (it.phraseCoveredChars.toDouble() / it.text.length) >= 0.50
        }
        val compactNonPhraseFull = meaningfulFull.filter { it !in phraseFull }

        fun isAccidentalAllSingle(h: BeamHyp): Boolean =
            h.singleCodeCount >= h.text.length && lexicon?.isManualPhrase(h.text) != true

        // Tiered ordering (within each tier, descending beam score is preserved):
        // 1. Whole-phrase match in lexicon/manual phrases
        // 2. 100% actually covered by known phrases with no orphan chars (e.g. 高度+降低 > 高度入少有一)
        // 3. Partial phrase coverage (>= 50%)
        // 4. Compact non-phrase segmentations (e.g. fwv+eei -> 匯出)
        val wholePhraseTier = phraseFull.filter { it.isWholeKnownPhrase && !isAccidentalAllSingle(it) }
        val fullCoverageTier = phraseFull.filter { it !in wholePhraseTier && it.fullCoverage && !isAccidentalAllSingle(it) }
        val partialPhraseTier = phraseFull.filter { it !in wholePhraseTier && it !in fullCoverageTier }
        val orderedFull = wholePhraseTier + fullCoverageTier + partialPhraseTier + compactNonPhraseFull

        // 1. If buffer itself has direct exact single-char match(es):
        if (directExact.isNotEmpty()) {
            // Promote strong multi-char phrase matches (e.g. "cid" -> "中的") ahead only when
            // the entire text is phrase-covered and not made solely of 1-code radicals (unless manually added)
            for (h in wholePhraseTier + fullCoverageTier) {
                if (h.text.length >= 2 && seen.add(h.text)) {
                    results.add(BoshiamyCandidate(h.text, buffer, exact = true, consumeLength = n, kind = BoshiamyCandidateKind.FULL_PHRASE))
                    if (results.size >= 2) break
                }
            }
            // Add direct exact single-char matches
            for (w in directExact) {
                if (seen.add(w)) {
                    results.add(BoshiamyCandidate(w, buffer, exact = true, consumeLength = n, kind = BoshiamyCandidateKind.EXACT))
                    if (results.size >= limit) return results
                }
            }
        }

        // 1b. Phrase-guided prefix completion (e.g. ddofdu -> 照明e):
        //     When no whole-phrase or 100%-covered segmentation exists yet, check if a reachable
        //     prefix's last char forms a known phrase with a char whose code starts with the tail.
        if (lexicon != null && directExact.isEmpty() && wholePhraseTier.isEmpty() && fullCoverageTier.isEmpty() && n > 1) {
            val guided = ArrayList<Triple<BoshiamyCandidate, Double, Int>>()
            val minPos = maxOf(1, n - (MAX_SINGLE_LEN - 1))
            for (pos in n - 1 downTo minPos) {
                val tail = buffer.substring(pos)
                if (tail.length >= MAX_SINGLE_LEN) break
                val baseHyps = dp[pos].filter { it.text.isNotEmpty() && !isFragmentedNoise(it, pos) }.take(2)
                for (h in baseHyps) {
                    val lastCh = h.text.last()
                    val nextList = lexicon.getFollowingChars(lastCh, 40)
                    if (nextList.isEmpty()) continue
                    val nextSet = HashSet<String>(nextList)
                    val hits = store.findByPrefixAndWords(tail, nextSet, 4)
                    for ((fullTailCode, nextWord) in hits) {
                        val combined = h.text + nextWord
                        val pairBonus = lexicon.getPhraseBonus(lastCh.toString() + nextWord)
                        val rankScore = pairBonus - (fullTailCode.length - tail.length) * 0.35 + h.score * 0.1
                        val cand = BoshiamyCandidate(
                            text = combined,
                            code = buffer.substring(0, pos) + fullTailCode,
                            exact = false,
                            consumeLength = n,
                            kind = BoshiamyCandidateKind.PREFIX
                        )
                        guided.add(Triple(cand, rankScore, fullTailCode.length - tail.length))
                    }
                }
            }
            for ((cand, _, _) in guided.sortedWith(compareByDescending<Triple<BoshiamyCandidate, Double, Int>> { it.second }.thenBy { it.third })) {
                if (seen.add(cand.text)) {
                    results.add(cand)
                    if (results.size >= minOf(3, limit)) break
                }
            }
        }

        // 2. Full-buffer tiered segmentations
        var addedFull = 0
        for (h in orderedFull) {
            if (seen.add(h.text)) {
                results.add(BoshiamyCandidate(h.text, buffer, exact = true, consumeLength = n, kind = BoshiamyCandidateKind.FULL_PHRASE))
                addedFull++
                if (results.size >= limit) return results
                if (addedFull >= 4) break
            }
        }

        // 3. If the trailing letters are an incomplete radical, combine best reachable prefix + tail completion
        if (meaningfulFull.isEmpty() && n > 1) {
            for (pos in n - 1 downTo 1) {
                val baseHyps = dp[pos].filter { !isFragmentedNoise(it, pos) }
                if (baseHyps.isEmpty()) continue
                val tail = buffer.substring(pos)
                if (tail.length > MAX_SINGLE_LEN) break
                val tailPrefs = store.getByPrefix(tail, 4)
                if (tailPrefs.isNotEmpty()) {
                    val prefixText = baseHyps[0].text
                    for ((k, w) in tailPrefs) {
                        val combined = prefixText + w
                        if (seen.add(combined)) {
                            results.add(BoshiamyCandidate(combined, buffer.substring(0, pos) + k, exact = false, consumeLength = n, kind = BoshiamyCandidateKind.PREFIX))
                            if (results.size >= limit) return results
                        }
                    }
                    break
                }
            }
        }

        // 4. Direct prefix matches when buffer is short (e.g. typing a single 3-4 code character)
        if (n <= MAX_SINGLE_LEN && results.size < limit) {
            for ((k, w) in store.getByPrefix(buffer, limit - results.size + 4)) {
                if (seen.add(w)) {
                    results.add(BoshiamyCandidate(w, k, exact = false, consumeLength = n, kind = BoshiamyCandidateKind.PREFIX))
                    if (results.size >= limit) return results
                }
            }
        }

        // 5. Partial-prefix phrase & char candidates (consuming from index 0 so user can commit piece by piece)
        if (n >= 2 && results.size < limit) {
            val maxPrefixPos = minOf(n - 1, 14)
            for (endPos in maxPrefixPos downTo 1) {
                val hyps = dp[endPos]
                if (hyps.isEmpty()) continue
                for (h in hyps.take(2)) {
                    if (h.text.length >= 2 && h.matchedPhrase && !isSuppressedNumeralChain(h.text) && seen.add(h.text)) {
                        results.add(BoshiamyCandidate(h.text, buffer.substring(0, endPos), exact = true, consumeLength = endPos, kind = BoshiamyCandidateKind.PARTIAL))
                        if (results.size >= limit) return results
                    }
                }
            }
            for (codeLen in minOf(MAX_SINGLE_LEN, n - 1) downTo 1) {
                val sub = buffer.substring(0, codeLen)
                for (w in getExactCached(sub).take(3)) {
                    if (seen.add(w)) {
                        results.add(BoshiamyCandidate(w, sub, exact = true, consumeLength = codeLen, kind = BoshiamyCandidateKind.PARTIAL))
                        if (results.size >= limit) return results
                    }
                }
            }
        }

        // 6. Only if nothing else matched at all, fall back to any remaining full-buffer segmentation
        if (results.isEmpty()) {
            for (h in fullHyps.take(2)) {
                if (seen.add(h.text)) {
                    results.add(BoshiamyCandidate(h.text, buffer, exact = true, consumeLength = n, kind = BoshiamyCandidateKind.FULL_PHRASE))
                }
            }
        }

        return results
    }
}
