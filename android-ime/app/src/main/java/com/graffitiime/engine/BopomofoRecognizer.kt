package com.graffitiime.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * Hybrid Handwritten Bopomofo Recognizer:
 * Supports BOTH natural multistroke writing AND Graffiti-style unistroke connected writing,
 * with Mandarin phonological context boosting.
 */
class BopomofoRecognizer(jsonString: String) {

    data class Context(
        val expectedNextSet: Set<String>? = null,
        val hasSyllable: Boolean = false,
        val unistrokeOnly: Boolean = false,
        val tapThreshold: Double = 14.0,
        val spaceSwipeThreshold: Double = 150.0
    )

    data class GuideEntry(
        val label: String,
        val category: String,
        val hint: String,
        val multiStrokes: List<List<Pt>>,
        val uniStroke: List<Pt>
    )

    private data class SingleTemplate(
        val label: String,
        val category: String,
        val norm: NormalizedSingleStroke,
        val isUni: Boolean
    )

    private data class MultiTemplate(
        val label: String,
        val category: String,
        val norm: NormalizedMultiStroke,
        val strokeCount: Int
    )

    private val singleTemplates = mutableListOf<SingleTemplate>()
    private val multiTemplates = mutableListOf<MultiTemplate>()
    val guides: List<GuideEntry>

    init {
        val root = JSONObject(jsonString)
        val arr = root.getJSONArray("symbols")
        val guideList = mutableListOf<GuideEntry>()

        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val label = item.getString("label")
            val category = item.getString("category")
            val hint = item.optString("hint", "")

            val uniArr = item.optJSONArray("unistroke") ?: JSONArray()
            val multiArr = item.optJSONArray("multistroke") ?: JSONArray()

            var firstUni: List<Pt> = emptyList()
            var firstMulti: List<List<Pt>> = emptyList()

            if (uniArr.length() > 0) {
                firstUni = parsePoints(uniArr.getJSONArray(0))
            }
            if (multiArr.length() > 0) {
                val m0 = multiArr.getJSONArray(0)
                firstMulti = (0 until m0.length()).map { parsePoints(m0.getJSONArray(it)) }
            }
            guideList.add(GuideEntry(label, category, hint, firstMulti, firstUni))

            if (label == "˙") continue // Handled via tap detection

            for (u in 0 until uniArr.length()) {
                val pts = parsePoints(uniArr.getJSONArray(u))
                singleTemplates.add(
                    SingleTemplate(label, category, StrokeUtils.normalizeSingleStroke(pts), isUni = true)
                )
            }

            for (m in 0 until multiArr.length()) {
                val strokeListJson = multiArr.getJSONArray(m)
                val strokes = (0 until strokeListJson.length()).map { parsePoints(strokeListJson.getJSONArray(it)) }
                if (strokes.size == 1) {
                    singleTemplates.add(
                        SingleTemplate(label, category, StrokeUtils.normalizeSingleStroke(strokes[0]), isUni = false)
                    )
                } else if (strokes.size > 1) {
                    multiTemplates.add(
                        MultiTemplate(label, category, StrokeUtils.normalizeMultiStroke(strokes), strokes.size)
                    )
                }
            }
        }
        guides = guideList
    }

    private fun parsePoints(arr: JSONArray): List<Pt> {
        val out = ArrayList<Pt>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            out.add(Pt(pair.getDouble(0), pair.getDouble(1)))
        }
        return out
    }

    fun detectImmediateCommand(rawStroke: List<Pt>, ctx: Context = Context()): RecognitionResult? {
        if (StrokeUtils.isTap(rawStroke, ctx.tapThreshold)) {
            if (ctx.hasSyllable) {
                return simpleResult(ResultType.CHAR, "˙", 0.98)
            }
            return null
        }

        val line = StrokeUtils.straightLineInfo(rawStroke)
        if (!line.isStraight) return null

        val a = line.angleDeg
        if (a >= 155.0 || a <= -155.0) {
            return simpleResult(ResultType.COMMAND, "BACKSPACE", 0.98)
        }
        if (a in 118.0..152.0 && line.straightDist >= 45.0) {
            return simpleResult(ResultType.COMMAND, "RETURN", 0.96)
        }
        if (a in -20.0..20.0) {
            val canUseYi = ctx.expectedNextSet == null || ctx.expectedNextSet.contains("ㄧ")
            val longSwipe = line.straightDist >= ctx.spaceSwipeThreshold
            if (ctx.hasSyllable && (!canUseYi || longSwipe)) {
                val cands = if (canUseYi) {
                    listOf(ScoredCandidate("SPACE", 0.96), ScoredCandidate("ㄧ", 0.85))
                } else {
                    listOf(ScoredCandidate("SPACE", 0.96))
                }
                return RecognitionResult(ResultType.COMMAND, "SPACE", 0.96, 0.0, cands)
            }
        }
        return null
    }

    fun recognize(rawStrokes: List<List<Pt>>, ctx: Context = Context()): RecognitionResult? {
        if (rawStrokes.isEmpty()) return null

        if (rawStrokes.size == 1) {
            val s = rawStrokes[0]
            if (StrokeUtils.isTap(s, ctx.tapThreshold)) {
                return simpleResult(ResultType.CHAR, "˙", 0.98)
            }

            val line = StrokeUtils.straightLineInfo(s)
            if (line.isStraight) {
                val a = line.angleDeg
                if (a >= 155.0 || a <= -155.0) {
                    return simpleResult(ResultType.COMMAND, "BACKSPACE", 0.98)
                }
                if (a in -22.0..22.0) {
                    val canUseYi = ctx.expectedNextSet == null || ctx.expectedNextSet.contains("ㄧ")
                    if (ctx.hasSyllable && !canUseYi) {
                        return simpleResult(ResultType.COMMAND, "SPACE", 0.97)
                    }
                    val cands = if (ctx.hasSyllable) {
                        listOf(ScoredCandidate("ㄧ", 0.96), ScoredCandidate("SPACE", 0.88))
                    } else {
                        listOf(ScoredCandidate("ㄧ", 0.96))
                    }
                    return RecognitionResult(ResultType.CHAR, "ㄧ", 0.96, 0.0, cands)
                }
                if (ctx.hasSyllable && a in -68.0..-24.0) {
                    return RecognitionResult(
                        ResultType.CHAR, "ˊ", 0.96, 0.0,
                        listOf(ScoredCandidate("ˊ", 0.96), ScoredCandidate("ㄑ", 0.50))
                    )
                }
                if (ctx.hasSyllable && a in 24.0..68.0) {
                    return RecognitionResult(
                        ResultType.CHAR, "ˋ", 0.96, 0.0,
                        listOf(ScoredCandidate("ˋ", 0.96), ScoredCandidate("ㄟ", 0.55))
                    )
                }
                if (a in 118.0..154.0) {
                    return simpleResult(ResultType.COMMAND, "RETURN", 0.95)
                }
            }
        }

        val bestByLabel = HashMap<String, Double>()

        if (rawStrokes.size == 1) {
            val normSingle = StrokeUtils.normalizeSingleStroke(rawStrokes[0])
            for (tpl in singleTemplates) {
                if (tpl.category == "tone" && !ctx.hasSyllable) continue
                var d = StrokeUtils.singleStrokeDistance(normSingle, tpl.norm)
                if (ctx.unistrokeOnly && !tpl.isUni) d += 0.01
                d = applyContextBoost(d, tpl.label, tpl.category, ctx.expectedNextSet, ctx.hasSyllable)
                val prev = bestByLabel[tpl.label]
                if (prev == null || d < prev) bestByLabel[tpl.label] = d
            }
        } else {
            val normMulti = StrokeUtils.normalizeMultiStroke(rawStrokes)
            for (tpl in multiTemplates) {
                if (tpl.category == "tone" && !ctx.hasSyllable) continue
                var d = StrokeUtils.multiStrokeDistance(normMulti, tpl.norm)
                d = applyContextBoost(d, tpl.label, tpl.category, ctx.expectedNextSet, ctx.hasSyllable)
                val prev = bestByLabel[tpl.label]
                if (prev == null || d < prev) bestByLabel[tpl.label] = d
            }
            val mergedSingle = StrokeUtils.normalizeSingleStroke(rawStrokes.flatten())
            for (tpl in singleTemplates) {
                if (tpl.category == "tone") continue
                var d = StrokeUtils.singleStrokeDistance(mergedSingle, tpl.norm) + 0.16
                d = applyContextBoost(d, tpl.label, tpl.category, ctx.expectedNextSet, ctx.hasSyllable)
                val prev = bestByLabel[tpl.label]
                if (prev == null || d < prev) bestByLabel[tpl.label] = d
            }
        }

        val ranked = bestByLabel.entries
            .map { ScoredCandidate(it.key, StrokeUtils.distanceToConfidence(it.value), it.value) }
            .sortedBy { it.distance }

        val best = ranked.first()
        return RecognitionResult(
            type = ResultType.CHAR,
            label = best.label,
            score = best.score,
            distance = best.distance,
            topCandidates = ranked.take(5)
        )
    }

    private fun applyContextBoost(
        distance: Double,
        label: String,
        category: String,
        expectedNextSet: Set<String>?,
        hasSyllable: Boolean
    ): Double {
        if (!hasSyllable && category == "tone") {
            return distance + 0.35
        }
        if (expectedNextSet.isNullOrEmpty()) {
            return distance
        }
        return if (expectedNextSet.contains(label)) {
            distance * 0.80
        } else {
            distance * 1.12
        }
    }

    private fun simpleResult(type: ResultType, label: String, score: Double): RecognitionResult {
        return RecognitionResult(type, label, score, 0.0, listOf(ScoredCandidate(label, score, 0.0)))
    }
}
