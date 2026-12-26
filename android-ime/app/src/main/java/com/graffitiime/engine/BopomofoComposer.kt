package com.graffitiime.engine

import org.json.JSONObject

data class BopomofoCandidate(
    val text: String,
    val consumeCount: Int,
    val isPhrase: Boolean,
    val previewTone: String = ""
)

data class SpaceActionResult(
    val action: String, // FINALIZED_FIRST_TONE | COMMIT | PASSTHROUGH_SPACE | NONE
    val committed: String? = null
)

/**
 * Bopomofo syllable composer & multi-syllable phrase lookup engine.
 */
class BopomofoComposer(dictJson: String) {

    companion object {
        val INITIALS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙ".map { it.toString() }.toSet()
        val MEDIALS = setOf("ㄧ", "ㄨ", "ㄩ")
        val FINALS = "ㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦ".map { it.toString() }.toSet()
        val TONES = setOf("ˊ", "ˇ", "ˋ", "˙")
    }

    private val chars: Map<String, List<String>>
    private val phrases: Map<String, List<String>>
    private val allSyllables: List<String>
    private val syllableSet: Set<String>
    private val userFreq = HashMap<String, Int>()

    private val completedSyllables = ArrayList<String>()
    private var curInitial = ""
    private var curMedial = ""
    private var curFinal = ""
    private var curTone = ""

    init {
        val root = JSONObject(dictJson)
        chars = parseStringListMap(root.optJSONObject("chars"))
        phrases = parseStringListMap(root.optJSONObject("phrases"))
        allSyllables = chars.keys.toList()
        syllableSet = chars.keys
    }

    private fun parseStringListMap(obj: JSONObject?): Map<String, List<String>> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, List<String>>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.getJSONArray(k)
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                list.add(arr.getString(i))
            }
            out[k] = list
        }
        return out
    }

    fun hasBuffer(): Boolean = completedSyllables.isNotEmpty() || currentBase().isNotEmpty()
    fun hasCurrentSyllable(): Boolean = currentBase().isNotEmpty()
    fun currentBase(): String = curInitial + curMedial + curFinal
    fun currentFull(): String = currentBase() + curTone

    fun displayString(): String {
        val parts = ArrayList<String>(completedSyllables.size + 1)
        parts.addAll(completedSyllables)
        val cur = currentFull()
        if (cur.isNotEmpty()) parts.add(cur)
        return parts.joinToString(" ")
    }

    fun clear() {
        completedSyllables.clear()
        clearCurrent()
    }

    private fun clearCurrent() {
        curInitial = ""
        curMedial = ""
        curFinal = ""
        curTone = ""
    }

    fun getValidNextSymbols(): Set<String> {
        val base = currentBase()
        val valid = HashSet<String>()
        if (base.isEmpty()) {
            valid.addAll(INITIALS)
            valid.addAll(MEDIALS)
            valid.addAll(FINALS)
            return valid
        }
        for (syl in allSyllables) {
            if (syl.startsWith(base) && syl.length > base.length) {
                valid.add(syl[base.length].toString())
            }
        }
        return valid
    }

    fun addSymbol(sym: String): Boolean {
        if (sym in INITIALS) {
            if (currentBase().isNotEmpty() && (curMedial.isNotEmpty() || curFinal.isNotEmpty())) {
                if (syllableSet.contains(currentBase())) {
                    completedSyllables.add(currentBase())
                    clearCurrent()
                    curInitial = sym
                    return true
                }
            }
            curInitial = sym
            return true
        }
        if (sym in MEDIALS) {
            curMedial = sym
            return true
        }
        if (sym in FINALS) {
            curFinal = sym
            return true
        }
        if (sym in TONES) {
            val base = currentBase()
            if (base.isEmpty()) return false
            val full = base + sym
            if (syllableSet.contains(full)) {
                completedSyllables.add(full)
                clearCurrent()
                return true
            }
            curTone = sym
            return true
        }
        return false
    }

    fun replaceLastSymbol(newSym: String): Boolean {
        if (currentBase().isEmpty() && completedSyllables.isNotEmpty()) {
            val prev = completedSyllables.removeAt(completedSyllables.lastIndex)
            loadIntoCurrent(prev)
            when {
                curTone.isNotEmpty() -> curTone = ""
                curFinal.isNotEmpty() -> curFinal = ""
                curMedial.isNotEmpty() -> curMedial = ""
                curInitial.isNotEmpty() -> curInitial = ""
            }
            return addSymbol(newSym)
        }
        when {
            curTone.isNotEmpty() -> curTone = ""
            curFinal.isNotEmpty() -> curFinal = ""
            curMedial.isNotEmpty() -> curMedial = ""
            curInitial.isNotEmpty() -> curInitial = ""
        }
        return addSymbol(newSym)
    }

    fun handleSpace(): SpaceActionResult {
        val base = currentBase()
        if (base.isNotEmpty()) {
            if (syllableSet.contains(base)) {
                completedSyllables.add(base)
                clearCurrent()
                return SpaceActionResult("FINALIZED_FIRST_TONE")
            }
            val cands = getCandidates()
            if (cands.isNotEmpty()) {
                return SpaceActionResult("COMMIT", commitCandidate(0))
            }
            return SpaceActionResult("NONE")
        }
        if (completedSyllables.isNotEmpty()) {
            return SpaceActionResult("COMMIT", commitCandidate(0))
        }
        return SpaceActionResult("PASSTHROUGH_SPACE", " ")
    }

    fun backspace(): Boolean {
        if (curTone.isNotEmpty()) { curTone = ""; return true }
        if (curFinal.isNotEmpty()) { curFinal = ""; return true }
        if (curMedial.isNotEmpty()) { curMedial = ""; return true }
        if (curInitial.isNotEmpty()) { curInitial = ""; return true }
        if (completedSyllables.isNotEmpty()) {
            val prev = completedSyllables.removeAt(completedSyllables.lastIndex)
            loadIntoCurrent(prev)
            when {
                curTone.isNotEmpty() -> curTone = ""
                curFinal.isNotEmpty() -> curFinal = ""
                curMedial.isNotEmpty() -> curMedial = ""
                else -> curInitial = ""
            }
            return true
        }
        return false
    }

    private fun loadIntoCurrent(syl: String) {
        clearCurrent()
        for (ch in syl) {
            val s = ch.toString()
            when {
                s in INITIALS -> curInitial = s
                s in MEDIALS -> curMedial = s
                s in FINALS -> curFinal = s
                s in TONES -> curTone = s
            }
        }
    }

    fun getCandidates(limit: Int = 24): List<BopomofoCandidate> {
        val seq = ArrayList<String>(completedSyllables.size + 1)
        seq.addAll(completedSyllables)
        val cur = currentFull()
        if (cur.isNotEmpty()) seq.add(cur)
        if (seq.isEmpty()) return emptyList()

        val results = ArrayList<BopomofoCandidate>(limit)
        val seen = HashSet<String>()

        // 1. Multi-syllable phrases (longest first)
        val maxLen = minOf(seq.size, 4)
        for (len in maxLen downTo 2) {
            val key = seq.subList(0, len).joinToString(" ")
            val pList = phrases[key] ?: continue
            for (p in pList) {
                if (seen.add(p)) {
                    results.add(BopomofoCandidate(p, len, isPhrase = true))
                }
            }
        }

        // 2. Single characters for seq[0]
        val first = seq[0]
        val exactChars = chars[first]
        if (exactChars != null) {
            val sorted = exactChars.sortedByDescending { userFreq[it] ?: 0 }
            for (ch in sorted) {
                if (seen.add(ch)) {
                    results.add(BopomofoCandidate(ch, 1, isPhrase = false))
                    if (results.size >= limit) break
                }
            }
        } else if (completedSyllables.isEmpty() && cur.isNotEmpty()) {
            for (tone in listOf("", "ˊ", "ˇ", "ˋ", "˙")) {
                val list = chars[cur + tone] ?: continue
                for (ch in list.take(5)) {
                    if (seen.add(ch)) {
                        results.add(
                            BopomofoCandidate(
                                ch, 1, isPhrase = false,
                                previewTone = if (tone.isEmpty()) "ˉ" else tone
                            )
                        )
                        if (results.size >= limit) break
                    }
                }
                if (results.size >= limit) break
            }
        }

        return results.take(limit)
    }

    fun commitCandidate(index: Int): String? {
        val cands = getCandidates()
        if (index !in cands.indices) return null
        val picked = cands[index]
        userFreq[picked.text] = (userFreq[picked.text] ?: 0) + 1

        var toConsume = picked.consumeCount
        while (toConsume > 0 && completedSyllables.isNotEmpty()) {
            completedSyllables.removeAt(0)
            toConsume--
        }
        if (toConsume > 0) {
            clearCurrent()
        }
        return picked.text
    }
}
