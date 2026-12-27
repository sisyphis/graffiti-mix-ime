package com.graffitiime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Custom bottom-bar action key with crisp, uniform-scale, geometrically centered vector icons.
 * Avoids Android Button font baseline shifts and inconsistent Unicode glyph metrics.
 */
class ActionKeyView(
    context: Context,
    iconType: IconType
) : View(context) {

    enum class IconType {
        SHIFT,
        PUNCT_ZH,
        PUNCT_EN,
        SPACE,
        BACKSPACE,
        ENTER
    }

    var iconType: IconType = iconType
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Only used when iconType == SHIFT: 0 = off, 1 = once, 2 = caps lock. */
    var shiftState: Int = 0
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private fun dpF(v: Float): Float = v * density

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dpF(1.9f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val path = Path()

    init {
        isClickable = true
        isFocusable = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = dpF(9.5f)

        when (iconType) {
            IconType.SHIFT -> drawShift(canvas, cx, cy, r)
            IconType.PUNCT_ZH -> {
                canvas.drawCircle(cx, cy, r * 0.48f, strokePaint)
            }
            IconType.PUNCT_EN -> {
                canvas.drawCircle(cx, cy, r * 0.28f, fillPaint)
            }
            IconType.SPACE -> {
                val halfW = r * 1.15f
                val topY = cy - r * 0.24f
                val botY = cy + r * 0.26f
                path.reset()
                path.moveTo(cx - halfW, topY)
                path.lineTo(cx - halfW, botY)
                path.lineTo(cx + halfW, botY)
                path.lineTo(cx + halfW, topY)
                canvas.drawPath(path, strokePaint)
            }
            IconType.BACKSPACE -> {
                val leftTip = cx - r * 0.95f
                val bodyLeft = cx - r * 0.35f
                val bodyRight = cx + r * 0.92f
                val halfH = r * 0.64f
                path.reset()
                path.moveTo(leftTip, cy)
                path.lineTo(bodyLeft, cy - halfH)
                path.lineTo(bodyRight, cy - halfH)
                path.lineTo(bodyRight, cy + halfH)
                path.lineTo(bodyLeft, cy + halfH)
                path.close()
                canvas.drawPath(path, strokePaint)

                val xCx = cx + r * 0.24f
                val xR = r * 0.28f
                canvas.drawLine(xCx - xR, cy - xR, xCx + xR, cy + xR, strokePaint)
                canvas.drawLine(xCx + xR, cy - xR, xCx - xR, cy + xR, strokePaint)
            }
            IconType.ENTER -> {
                val rightX = cx + r * 0.72f
                val leftX = cx - r * 0.72f
                val topY = cy - r * 0.52f
                val midY = cy + r * 0.18f
                val headSize = r * 0.38f

                path.reset()
                path.moveTo(rightX, topY)
                path.lineTo(rightX, midY)
                path.lineTo(leftX, midY)
                canvas.drawPath(path, strokePaint)

                path.reset()
                path.moveTo(leftX + headSize, midY - headSize)
                path.lineTo(leftX, midY)
                path.lineTo(leftX + headSize, midY + headSize)
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    private fun drawShift(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val hasBar = shiftState == 2
        val tipY = cy - r * (if (hasBar) 0.88f else 0.80f)
        val wingY = cy + r * (if (hasBar) -0.04f else 0.04f)
        val baseY = cy + r * (if (hasBar) 0.48f else 0.72f)
        val wingX = r * 0.78f
        val stemX = r * 0.34f

        path.reset()
        path.moveTo(cx, tipY)
        path.lineTo(cx + wingX, wingY)
        path.lineTo(cx + stemX, wingY)
        path.lineTo(cx + stemX, baseY)
        path.lineTo(cx - stemX, baseY)
        path.lineTo(cx - stemX, wingY)
        path.lineTo(cx - wingX, wingY)
        path.close()

        if (shiftState > 0) {
            canvas.drawPath(path, fillPaint)
        }
        canvas.drawPath(path, strokePaint)

        if (hasBar) {
            val barY = cy + r * 0.84f
            canvas.drawLine(cx - r * 0.42f, barY, cx + r * 0.42f, barY, strokePaint)
        }
    }
}
