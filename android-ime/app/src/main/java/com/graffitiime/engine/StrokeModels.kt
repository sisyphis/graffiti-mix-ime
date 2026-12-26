package com.graffitiime.engine

data class Pt(val x: Double, val y: Double)

enum class ResultType {
    CHAR,
    COMMAND,
    TAP
}

enum class GraffitiMode {
    ENGLISH,
    NUMBER,
    PUNCTUATION,
    BOSHIAMY,
    PINYIN
}

data class ScoredCandidate(
    val label: String,
    val score: Double,
    val distance: Double = 0.0
)

data class RecognitionResult(
    val type: ResultType,
    val label: String,
    val score: Double,
    val distance: Double = 0.0,
    val topCandidates: List<ScoredCandidate> = emptyList()
)

data class NormalizedSingleStroke(
    val points: List<Pt>,
    val aspect: Double,
    val startDir: Pt,
    val endDir: Pt,
    val closure: Double
)

data class NormalizedMultiStroke(
    val strokes: List<List<Pt>>,
    val flatPoints: List<Pt>,
    val strokeCount: Int,
    val aspect: Double
)

data class StraightLineInfo(
    val isStraight: Boolean,
    val linearity: Double,
    val angleDeg: Double,
    val length: Double,
    val straightDist: Double,
    val dx: Double,
    val dy: Double
)

data class BoundingBox(
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double
) {
    val width: Double get() = maxOf(0.0, maxX - minX)
    val height: Double get() = maxOf(0.0, maxY - minY)
}
