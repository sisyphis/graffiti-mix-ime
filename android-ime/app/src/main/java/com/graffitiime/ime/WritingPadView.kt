package com.graffitiime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.graffitiime.engine.Pt
import kotlin.math.hypot

/**
 * Full-width single writing pad View supporting Palm OS Graffiti 1 unistroke
 * and hybrid multistroke/unistroke Bopomofo input with smooth Bezier ink trail.
 */
class WritingPadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        fun onGraffitiStroke(stroke: List<Pt>)
        fun onBopomofoImmediateCheck(stroke: List<Pt>): Boolean
        fun onBopomofoStrokesReady(strokes: List<List<Pt>>)
    }

    var listener: Listener? = null
    var multiStrokeMode: Boolean = false
    var unistrokeOnly: Boolean = false
    var multiStrokeTimeoutMs: Long = 380L
    var hapticFeedbackEnabledPref: Boolean = true

    var hudModeText: String = "英文 Graffiti 1"
        set(value) { field = value; invalidate() }
    var hudStateText: String = ""
        set(value) { field = value; invalidate() }
    var watermarkText: String = "全寬單區手寫板 • →空白 ←退格 ↙換行 ↑Shift .符號"
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(14, 255, 255, 255)
        strokeWidth = dp(1f)
    }

    private val activeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = dp(4.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val pendingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBBF24")
        style = Paint.Style.STROKE
        strokeWidth = dp(4.0f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fadingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = dp(4.0f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val startDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        style = Paint.Style.FILL
    }

    private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = dp(11f)
    }

    private val stateTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textSize = dp(11.5f)
        isFakeBoldText = true
    }

    private val watermarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 148, 163, 184)
        textSize = dp(10.5f)
    }

    private val feedbackLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        textSize = dp(28f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val currentStroke = ArrayList<Pt>()
    private val pendingStrokes = ArrayList<List<Pt>>()

    private data class FadingBatch(
        val strokes: List<List<Pt>>,
        val label: String,
        val startMs: Long,
        val durationMs: Long = 480L
    )

    private val fadingBatches = ArrayList<FadingBatch>()
    private val handler = Handler(Looper.getMainLooper())
    private val flushRunnable = Runnable { flushPendingBopomofo() }

    fun cancelPendingStrokes() {
        handler.removeCallbacks(flushRunnable)
        pendingStrokes.clear()
        currentStroke.clear()
        invalidate()
    }

    fun showRecognizedFeedback(strokes: List<List<Pt>>, label: String) {
        fadingBatches.add(FadingBatch(strokes, label, System.currentTimeMillis()))
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                handler.removeCallbacks(flushRunnable)
                currentStroke.clear()
                currentStroke.add(Pt(event.x.toDouble(), event.y.toDouble()))
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val x = event.x.toDouble()
                val y = event.y.toDouble()
                val last = currentStroke.lastOrNull()
                if (last == null || hypot(x - last.x, y - last.y) >= dp(2f)) {
                    currentStroke.add(Pt(x, y))
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (currentStroke.isEmpty()) return true
                val finished = currentStroke.toList()
                currentStroke.clear()
                if (hapticFeedbackEnabledPref) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                handleFinishedStroke(finished)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleFinishedStroke(stroke: List<Pt>) {
        if (!multiStrokeMode) {
            listener?.onGraffitiStroke(stroke)
            return
        }

        // Bopomofo hybrid multistroke/unistroke path
        if (pendingStrokes.isEmpty()) {
            val handledImmediate = listener?.onBopomofoImmediateCheck(stroke) ?: false
            if (handledImmediate) {
                return
            }
        }

        pendingStrokes.add(stroke)
        if (unistrokeOnly || pendingStrokes.size >= 3 || (pendingStrokes.size == 1 && stroke.size <= 2)) {
            flushPendingBopomofo()
        } else {
            handler.removeCallbacks(flushRunnable)
            handler.postDelayed(flushRunnable, multiStrokeTimeoutMs)
        }
    }

    private fun flushPendingBopomofo() {
        handler.removeCallbacks(flushRunnable)
        if (pendingStrokes.isEmpty()) return
        val batch = pendingStrokes.toList()
        pendingStrokes.clear()
        listener?.onBopomofoStrokesReady(batch)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#0E141E"))

        // Subtle Palm-style precision grid
        val step = dp(28f)
        var x = step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }

        // Top HUD labels
        canvas.drawText(hudModeText, dp(10f), dp(18f), hudTextPaint)
        if (hudStateText.isNotEmpty()) {
            canvas.drawText(hudStateText, dp(10f), dp(34f), stateTextPaint)
        }

        // Bottom watermark
        canvas.drawText(watermarkText, dp(10f), height - dp(10f), watermarkPaint)

        // Fading recognized strokes + floating label
        val now = System.currentTimeMillis()
        val iter = fadingBatches.iterator()
        var needsNextFrame = false
        while (iter.hasNext()) {
            val b = iter.next()
            val p = (now - b.startMs).toFloat() / b.durationMs.toFloat()
            if (p >= 1f) {
                iter.remove()
                continue
            }
            needsNextFrame = true
            val alpha = ((1f - p) * 200).toInt().coerceIn(0, 255)
            fadingStrokePaint.alpha = alpha
            for (s in b.strokes) drawSmoothStroke(canvas, s, fadingStrokePaint, drawStartDot = false)
            if (b.label.isNotEmpty()) {
                feedbackLabelPaint.alpha = ((1f - p) * 255).toInt().coerceIn(0, 255)
                canvas.drawText(b.label, width / 2f, height / 2f + dp(8f) - p * dp(22f), feedbackLabelPaint)
            }
        }

        // Pending multi-strokes
        for (s in pendingStrokes) {
            drawSmoothStroke(canvas, s, pendingStrokePaint, drawStartDot = true)
        }

        // Current active stroke
        if (currentStroke.isNotEmpty()) {
            drawSmoothStroke(canvas, currentStroke, activeStrokePaint, drawStartDot = true)
        }

        if (needsNextFrame) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawSmoothStroke(canvas: Canvas, pts: List<Pt>, paint: Paint, drawStartDot: Boolean) {
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            canvas.drawCircle(pts[0].x.toFloat(), pts[0].y.toFloat(), dp(3.5f), startDotPaint)
            return
        }
        val path = Path()
        path.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
        for (i in 1 until pts.size - 1) {
            val midX = ((pts[i].x + pts[i + 1].x) / 2.0).toFloat()
            val midY = ((pts[i].y + pts[i + 1].y) / 2.0).toFloat()
            path.quadTo(pts[i].x.toFloat(), pts[i].y.toFloat(), midX, midY)
        }
        val last = pts.last()
        path.lineTo(last.x.toFloat(), last.y.toFloat())
        canvas.drawPath(path, paint)

        if (drawStartDot) {
            canvas.drawCircle(pts[0].x.toFloat(), pts[0].y.toFloat(), dp(4f), startDotPaint)
        }
    }
}
