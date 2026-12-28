package com.graffitiime.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Shared geometric & stroke utilities with 1:1 parity to web-prototype/js/stroke-utils.js.
 */
object StrokeUtils {
    const val RESAMPLE_N = 32
    const val MULTI_RESAMPLE_N = 16

    fun dist(a: Pt, b: Pt): Double = hypot(a.x - b.x, a.y - b.y)

    fun pathLength(pts: List<Pt>): Double {
        var total = 0.0
        for (i in 1 until pts.size) {
            total += dist(pts[i - 1], pts[i])
        }
        return total
    }

    fun boundingBox(pts: List<Pt>): BoundingBox {
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in pts) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        return BoundingBox(minX, maxX, minY, maxY)
    }

    /**
     * Lightweight [0.25, 0.5, 0.25] moving-average smoothing to dampen stylus micro-jitter
     * while preserving stroke start and end coordinates.
     */
    fun smoothStroke(rawPts: List<Pt>, passes: Int = 1): List<Pt> {
        if (rawPts.size < 4 || passes <= 0) return rawPts
        var cur = rawPts
        repeat(passes) {
            val next = ArrayList<Pt>(cur.size)
            next.add(cur.first())
            for (i in 1 until cur.size - 1) {
                val p0 = cur[i - 1]
                val p1 = cur[i]
                val p2 = cur[i + 1]
                next.add(
                    Pt(
                        p0.x * 0.25 + p1.x * 0.5 + p2.x * 0.25,
                        p0.y * 0.25 + p1.y * 0.5 + p2.y * 0.25
                    )
                )
            }
            next.add(cur.last())
            cur = next
        }
        return cur
    }

    fun resample(rawPts: List<Pt>, n: Int = RESAMPLE_N): List<Pt> {
        if (rawPts.isEmpty()) return emptyList()
        if (rawPts.size == 1) return List(n) { rawPts[0] }

        val pts = rawPts.toMutableList()
        val totalLen = pathLength(pts)
        if (totalLen < 1e-6) {
            return List(n) { pts[0] }
        }

        val interval = totalLen / (n - 1)
        val newPts = ArrayList<Pt>(n)
        newPts.add(pts[0])
        var accum = 0.0
        var i = 1
        while (i < pts.size) {
            val d = dist(pts[i - 1], pts[i])
            if (accum + d >= interval && d > 1e-9) {
                val t = (interval - accum) / d
                val q = Pt(
                    pts[i - 1].x + t * (pts[i].x - pts[i - 1].x),
                    pts[i - 1].y + t * (pts[i].y - pts[i - 1].y)
                )
                newPts.add(q)
                pts.add(i, q)
                accum = 0.0
                i++
            } else {
                accum += d
                i++
            }
        }
        while (newPts.size < n) {
            newPts.add(pts.last())
        }
        return if (newPts.size > n) newPts.subList(0, n) else newPts
    }

    fun normalizeSingleStroke(rawPts: List<Pt>, n: Int = RESAMPLE_N): NormalizedSingleStroke {
        val resampled = resample(rawPts, n)
        val bb = boundingBox(resampled)
        val scale = max(max(bb.width, bb.height), 1e-5)
        val cx = (bb.minX + bb.maxX) / 2.0
        val cy = (bb.minY + bb.maxY) / 2.0

        val points = resampled.map { Pt((it.x - cx) / scale, (it.y - cy) / scale) }
        val k = min(4, points.size - 1)
        val sdx = points[k].x - points[0].x
        val sdy = points[k].y - points[0].y
        val sLen = hypot(sdx, sdy).let { if (it < 1e-9) 1.0 else it }
        val startDir = Pt(sdx / sLen, sdy / sLen)

        val last = points.size - 1
        val edx = points[last].x - points[last - k].x
        val edy = points[last].y - points[last - k].y
        val eLen = hypot(edx, edy).let { if (it < 1e-9) 1.0 else it }
        val endDir = Pt(edx / eLen, edy / eLen)

        val closure = dist(points[0], points[last])
        val aspect = bb.width / max(bb.height, 1e-3)

        return NormalizedSingleStroke(points, aspect, startDir, endDir, closure)
    }

    fun normalizeMultiStroke(rawStrokes: List<List<Pt>>, perStrokeN: Int = MULTI_RESAMPLE_N): NormalizedMultiStroke {
        val allPts = rawStrokes.flatten()
        val bb = boundingBox(allPts)
        val scale = max(max(bb.width, bb.height), 1e-5)
        val cx = (bb.minX + bb.maxX) / 2.0
        val cy = (bb.minY + bb.maxY) / 2.0

        val strokes = rawStrokes.map { s ->
            resample(s, perStrokeN).map { Pt((it.x - cx) / scale, (it.y - cy) / scale) }
        }
        return NormalizedMultiStroke(
            strokes = strokes,
            flatPoints = strokes.flatten(),
            strokeCount = strokes.size,
            aspect = bb.width / max(bb.height, 1e-3)
        )
    }

    fun isTap(rawPts: List<Pt>, tapThreshold: Double = 14.0): Boolean {
        if (rawPts.isEmpty()) return false
        val bb = boundingBox(rawPts)
        val len = pathLength(rawPts)
        return len < tapThreshold && max(bb.width, bb.height) < tapThreshold
    }

    fun straightLineInfo(rawPts: List<Pt>, minStraightDist: Double = 18.0): StraightLineInfo {
        if (rawPts.size < 2) {
            return StraightLineInfo(false, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
        val len = pathLength(rawPts)
        val start = rawPts.first()
        val end = rawPts.last()
        val dx = end.x - start.x
        val dy = end.y - start.y
        val straightDist = hypot(dx, dy)
        val linearity = if (len > 1e-5) straightDist / len else 0.0
        val angleDeg = Math.toDegrees(atan2(dy, dx))
        return StraightLineInfo(
            isStraight = linearity >= 0.88 && straightDist >= minStraightDist,
            linearity = linearity,
            angleDeg = angleDeg,
            length = len,
            straightDist = straightDist,
            dx = dx,
            dy = dy
        )
    }

    fun singleStrokeDistance(a: NormalizedSingleStroke, b: NormalizedSingleStroke): Double {
        val n = min(a.points.size, b.points.size)
        var pathSum = 0.0
        for (i in 0 until n) {
            pathSum += dist(a.points[i], b.points[i])
        }
        val pathDist = pathSum / n

        val startCos = a.startDir.x * b.startDir.x + a.startDir.y * b.startDir.y
        val endCos = a.endDir.x * b.endDir.x + a.endDir.y * b.endDir.y
        val dirPenalty = (1.0 - startCos) * 0.085 + (1.0 - endCos) * 0.085

        val closurePenalty = abs(a.closure - b.closure) * 0.09
        val aspectPenalty = min(abs(ln((a.aspect + 0.15) / (b.aspect + 0.15))), 1.5) * 0.04

        return pathDist + dirPenalty + closurePenalty + aspectPenalty
    }

    private fun cloudDistance(ptsA: List<Pt>, ptsB: List<Pt>): Double {
        val n = ptsA.size
        val m = ptsB.size
        if (n == 0 || m == 0) return 10.0

        var sumA = 0.0
        for (i in 0 until n) {
            var best = Double.POSITIVE_INFINITY
            val pa = ptsA[i]
            for (j in 0 until m) {
                val d = dist(pa, ptsB[j])
                if (d < best) best = d
            }
            sumA += best
        }

        var sumB = 0.0
        for (j in 0 until m) {
            var best = Double.POSITIVE_INFINITY
            val pb = ptsB[j]
            for (i in 0 until n) {
                val d = dist(pb, ptsA[i])
                if (d < best) best = d
            }
            sumB += best
        }

        return 0.5 * (sumA / n + sumB / m)
    }

    private fun orderedMultiDistance(strokesA: List<List<Pt>>, strokesB: List<List<Pt>>): Double {
        var total = 0.0
        for (s in strokesA.indices) {
            val a = strokesA[s]
            val b = strokesB[s]
            val n = min(a.size, b.size)
            var dSum = 0.0
            for (i in 0 until n) {
                dSum += dist(a[i], b[i])
            }
            total += dSum / n
        }
        return total / strokesA.size
    }

    fun multiStrokeDistance(normA: NormalizedMultiStroke, normB: NormalizedMultiStroke): Double {
        val cloud = cloudDistance(normA.flatPoints, normB.flatPoints)
        if (normA.strokeCount == normB.strokeCount) {
            val ordered = orderedMultiDistance(normA.strokes, normB.strokes)
            return min(ordered * 0.72 + cloud * 0.28, cloud * 1.15)
        }
        val countDiff = abs(normA.strokeCount - normB.strokeCount)
        return cloud + 0.14 * countDiff
    }

    fun distanceToConfidence(d: Double): Double = exp(-2.2 * d).coerceIn(0.0, 1.0)
}
