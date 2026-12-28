package com.graffitiime.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * Palm OS Graffiti 1 orientation-sensitive unistroke recognizer.
 */
class GraffitiRecognizer(jsonString: String) {

    data class GuideEntry(
        val label: String,
        val hint: String,
        val primaryStroke: List<Pt>
    )

    data class CommandGuideEntry(
        val label: String,
        val display: String,
        val hint: String
    )

    private data class CompiledTemplate(
        val label: String,
        val norm: NormalizedSingleStroke
    )

    private val letterTemplates: List<CompiledTemplate>
    private val numberTemplates: List<CompiledTemplate>
    private val punctTemplates: List<CompiledTemplate>

    val letterGuides: List<GuideEntry>
    val numberGuides: List<GuideEntry>
    val punctGuides: List<GuideEntry>
    val commandGuides: List<CommandGuideEntry>

    init {
        val root = JSONObject(jsonString)
        val lettersPair = parseGroup(root.getJSONArray("letters"))
        val numbersPair = parseGroup(root.getJSONArray("numbers"))
        val punctPair = parseGroup(root.getJSONArray("punctuation"))

        letterTemplates = lettersPair.first
        letterGuides = lettersPair.second
        numberTemplates = numbersPair.first
        numberGuides = numbersPair.second
        punctTemplates = punctPair.first
        punctGuides = punctPair.second

        val cmdArr = root.optJSONArray("commands") ?: JSONArray()
        val cmds = mutableListOf<CommandGuideEntry>()
        for (i in 0 until cmdArr.length()) {
            val o = cmdArr.getJSONObject(i)
            cmds.add(CommandGuideEntry(o.getString("label"), o.getString("display"), o.optString("hint")))
        }
        commandGuides = cmds
    }

    private fun parseGroup(arr: JSONArray): Pair<List<CompiledTemplate>, List<GuideEntry>> {
        val compiled = mutableListOf<CompiledTemplate>()
        val guides = mutableListOf<GuideEntry>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val label = item.getString("label")
            val hint = item.optString("hint", "")
            val variants = item.getJSONArray("variants")
            var firstPts: List<Pt> = emptyList()
            for (v in 0 until variants.length()) {
                val pts = parsePoints(variants.getJSONArray(v))
                if (v == 0) firstPts = pts
                compiled.add(CompiledTemplate(label, StrokeUtils.normalizeSingleStroke(pts)))
            }
            guides.add(GuideEntry(label, hint, firstPts))
        }
        return compiled to guides
    }

    private fun parsePoints(arr: JSONArray): List<Pt> {
        val out = ArrayList<Pt>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            out.add(Pt(pair.getDouble(0), pair.getDouble(1)))
        }
        return out
    }

    fun recognize(
        rawPoints: List<Pt>,
        mode: GraffitiMode = GraffitiMode.ENGLISH,
        tapThreshold: Double = 14.0
    ): RecognitionResult? {
        if (rawPoints.isEmpty()) return null

        // 1. Tap detection -> Punctuation Shift (or '.' in PUNCTUATION mode)
        if (StrokeUtils.isTap(rawPoints, tapThreshold)) {
            return if (mode == GraffitiMode.PUNCTUATION) {
                simpleResult(ResultType.CHAR, ".", 0.99)
            } else {
                simpleResult(ResultType.TAP, "PUNCT", 0.99)
            }
        }

        // Lightly smooth stylus jitter before line checks and template matching.
        val pts = StrokeUtils.smoothStroke(rawPoints)

        // 2. Straight-line fast path for Graffiti 1 commands & directional lines
        val line = StrokeUtils.straightLineInfo(pts)
        if (line.isStraight) {
            val a = line.angleDeg
            if (mode == GraffitiMode.PUNCTUATION) {
                when {
                    a in -25.0..25.0 -> return simpleResult(ResultType.CHAR, "-", 0.97)
                    a >= 155.0 || a <= -155.0 -> return simpleResult(ResultType.COMMAND, "BACKSPACE", 0.97)
                    a in 65.0..115.0 -> return simpleResult(ResultType.CHAR, "!", 0.97)
                    a in -115.0..-65.0 -> return simpleResult(ResultType.CHAR, "'", 0.97)
                    a > 115.0 && a < 155.0 -> return simpleResult(ResultType.CHAR, ",", 0.96)
                    a > -65.0 && a < -25.0 -> return simpleResult(ResultType.CHAR, "/", 0.96)
                    a > 25.0 && a < 65.0 -> return simpleResult(ResultType.CHAR, "\\", 0.96)
                }
            } else {
                when {
                    a in -25.0..25.0 -> return simpleResult(ResultType.COMMAND, "SPACE", 0.98)
                    a >= 155.0 || a <= -155.0 -> return simpleResult(ResultType.COMMAND, "BACKSPACE", 0.98)
                    a in -115.0..-65.0 -> return simpleResult(ResultType.COMMAND, "SHIFT", 0.97)
                    a in 118.0..155.0 -> return simpleResult(ResultType.COMMAND, "RETURN", 0.97)
                    a in 68.0..112.0 -> {
                        val ch = if (mode == GraffitiMode.NUMBER) "1" else "I"
                        return simpleResult(ResultType.CHAR, ch, 0.97)
                    }
                }
            }
        }

        // 2b. Flat horizontal swipe guard (stylus wobble or tiny end-hook can drop linearity below 0.88
        //     and otherwise fall through into letter templates such as 'M').
        if (mode != GraffitiMode.PUNCTUATION && line.straightDist >= 30.0 && line.linearity >= 0.65) {
            val bb = StrokeUtils.boundingBox(pts)
            val horizAspect = bb.width / kotlin.math.max(bb.height, 1.0)
            if (horizAspect >= 3.5) {
                val a = line.angleDeg
                when {
                    a in -25.0..25.0 -> return simpleResult(ResultType.COMMAND, "SPACE", 0.94)
                    a >= 155.0 || a <= -155.0 -> return simpleResult(ResultType.COMMAND, "BACKSPACE", 0.94)
                }
            }
        }

        // 3. Directional template matching
        val isLetterPool = mode == GraffitiMode.ENGLISH || mode == GraffitiMode.BOSHIAMY || mode == GraffitiMode.PINYIN
        val pool = when (mode) {
            GraffitiMode.NUMBER -> numberTemplates
            GraffitiMode.PUNCTUATION -> punctTemplates
            GraffitiMode.ENGLISH, GraffitiMode.BOSHIAMY, GraffitiMode.PINYIN -> letterTemplates
        }

        val normInput = StrokeUtils.normalizeSingleStroke(pts)
        val bestByLabel = HashMap<String, Double>()
        for (tpl in pool) {
            val d = StrokeUtils.singleStrokeDistance(normInput, tpl.norm)
            val prev = bestByLabel[tpl.label]
            if (prev == null || d < prev) {
                bestByLabel[tpl.label] = d
            }
        }

        if (isLetterPool) {
            applyLetterGeometricAdjustments(normInput, bestByLabel)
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

    /**
     * Targeted geometric features that separate visually close pairs:
     * - O (closed 4-quadrant loop) vs P (upper-half right loop, empty bottom-right, mid-height finish)
     * - B (top-down/rightward start or right-side double-hump waist) vs D (bottom-up start, single arc)
     */
    private fun applyLetterGeometricAdjustments(
        norm: NormalizedSingleStroke,
        bestByLabel: HashMap<String, Double>
    ) {
        val pts = norm.points
        if (pts.size < 8) return

        var qTL = 0
        var qTR = 0
        var qBL = 0
        var qBR = 0
        var maxYOnRight = -1.0
        for (p in pts) {
            if (p.x < -0.05 && p.y < -0.05) qTL++
            else if (p.x > 0.05 && p.y < -0.05) qTR++
            else if (p.x < -0.05 && p.y > 0.05) qBL++
            else if (p.x > 0.05 && p.y > 0.05) qBR++

            if (p.x > 0.12 && p.y > maxYOnRight) {
                maxYOnRight = p.y
            }
        }

        val first = pts.first()
        val last = pts.last()

        fun adjust(label: String, delta: Double) {
            val cur = bestByLabel[label] ?: return
            bestByLabel[label] = (cur + delta).coerceAtLeast(0.0)
        }

        // 1. O vs P: closed 4-quadrant loop vs upper-half loop with empty bottom-right
        val isBottomUpLeftStem = first.x < -0.15 && first.y > 0.20 && norm.startDir.y < -0.65
        if (norm.closure < 0.30 && qTL >= 2 && qTR >= 2 && qBL >= 2 && qBR >= 3 && maxYOnRight > 0.18) {
            if (!isBottomUpLeftStem) {
                adjust("O", -0.06)
            }
            adjust("P", +0.14)
        } else if (qBR <= 1 && maxYOnRight < 0.16 && qTR >= 3 && last.y in -0.25..0.30) {
            adjust("P", -0.06)
            adjust("O", +0.14)
            adjust("D", +0.08)
        }

        // 2. B vs D: top-down start penalizes D (D starts bottom-up); double-hump waist favors B
        if (norm.startDir.y > 0.30) {
            adjust("D", +0.10)
        }

        var upperPeakIdx = -1
        var upperPeakX = -1.0
        var lowerPeakIdx = -1
        var lowerPeakX = -1.0
        val searchStart = pts.size / 4
        for (i in searchStart until pts.size) {
            val p = pts[i]
            if (p.y in -0.45..-0.05 && p.x > upperPeakX) {
                upperPeakX = p.x
                upperPeakIdx = i
            }
            if (p.y in 0.05..0.45 && p.x > lowerPeakX) {
                lowerPeakX = p.x
                lowerPeakIdx = i
            }
        }
        if (upperPeakIdx >= 0 && lowerPeakIdx > upperPeakIdx + 2 && upperPeakX > 0.15 && lowerPeakX > 0.15) {
            var minMidX = Double.POSITIVE_INFINITY
            for (i in (upperPeakIdx + 1) until lowerPeakIdx) {
                if (pts[i].x < minMidX) minMidX = pts[i].x
            }
            val waistDepth = minOf(upperPeakX, lowerPeakX) - minMidX
            if (waistDepth >= 0.12) {
                adjust("B", -0.07)
                adjust("D", +0.10)
            }
        }

        // 3. V vs Q: Q is a CCW loop that returns near its start point before extending a tail;
        //    V starts top-left moving down-right to a sharp bottom vertex with no loop closure.
        var minLoopReturnDist = Double.POSITIVE_INFINITY
        val loopCheckStart = pts.size / 3
        val loopCheckEnd = (pts.size * 4) / 5
        for (i in loopCheckStart until loopCheckEnd) {
            val d = StrokeUtils.dist(first, pts[i])
            if (d < minLoopReturnDist) minLoopReturnDist = d
        }
        val startsDownRight = first.x < -0.10 && first.y < -0.10 && norm.startDir.x > 0.02 && norm.startDir.y > 0.45
        val startsLeftwardLoop = norm.startDir.x < -0.15 && minLoopReturnDist < 0.30
        if (startsLeftwardLoop) {
            adjust("Q", -0.07)
            adjust("V", +0.14)
        } else if (startsDownRight && minLoopReturnDist > 0.34) {
            adjust("V", -0.07)
            adjust("Q", +0.14)
        }

        // 4. H vs I: a complete 'h' with a shorter or narrower right leg can still score close to 'I',
        //    but 'h' has a left downstroke followed by an upward backtrack AND rightward arch.
        if (norm.startDir.y > 0.55) {
            val stemSearchEnd = (pts.size * 2) / 3
            var stemBottomIdx = 0
            var stemBottomY = pts[0].y
            for (i in 1 until stemSearchEnd) {
                if (pts[i].y > stemBottomY) {
                    stemBottomY = pts[i].y
                    stemBottomIdx = i
                }
            }
            if (stemBottomIdx >= 2 && stemBottomIdx < pts.size - 4) {
                val stemBottomX = pts[stemBottomIdx].x
                var archPeakY = stemBottomY
                var maxXAfter = stemBottomX
                for (i in (stemBottomIdx + 1) until pts.size) {
                    if (pts[i].y < archPeakY) archPeakY = pts[i].y
                    if (pts[i].x > maxXAfter) maxXAfter = pts[i].x
                }
                val backtrackUp = stemBottomY - archPeakY
                val rightExpand = maxXAfter - stemBottomX
                if (backtrackUp >= 0.18 && rightExpand >= 0.25) {
                    adjust("H", -0.09)
                    adjust("I", +0.16)
                }
            }
        }

        // 5. C vs G: 'G' finishes with a distinct inward (leftward) bar reaching toward the center,
        //    while a jittery 'C' ends on the right side without a real inward segment.
        val isLeftArc = first.y < -0.15 && pts.any { it.x < -0.20 } && pts.any { it.y > 0.20 }
        if (isLeftArc) {
            val tailStart = (pts.size * 3) / 5
            var maxTailX = Double.NEGATIVE_INFINITY
            for (i in tailStart until pts.size) {
                if (pts[i].x > maxTailX) maxTailX = pts[i].x
            }
            val inwardTravel = maxTailX - last.x
            val hasGBar = inwardTravel >= 0.18 && norm.endDir.x < -0.35 && last.x < 0.22 && last.y in -0.25..0.38
            if (hasGBar) {
                adjust("G", -0.04)
            } else if (last.x > 0.22 || inwardTravel < 0.14 || norm.endDir.x > -0.20) {
                adjust("C", -0.05)
                adjust("G", +0.14)
            }
        }
    }

    private fun simpleResult(type: ResultType, label: String, score: Double): RecognitionResult {
        return RecognitionResult(type, label, score, 0.0, listOf(ScoredCandidate(label, score, 0.0)))
    }
}
