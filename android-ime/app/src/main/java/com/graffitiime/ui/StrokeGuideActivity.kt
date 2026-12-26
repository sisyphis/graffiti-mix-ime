package com.graffitiime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.graffitiime.engine.BopomofoRecognizer
import com.graffitiime.engine.GraffitiRecognizer
import com.graffitiime.engine.Pt

/**
 * Interactive Visual Stroke Guide showing Palm OS Graffiti 1 & Bopomofo stroke diagrams.
 */
class StrokeGuideActivity : AppCompatActivity() {

    private lateinit var graffiti: GraffitiRecognizer
    private lateinit var bopomofo: BopomofoRecognizer
    private lateinit var grid: GridLayout
    private lateinit var tabBar: LinearLayout

    private var activeTab = "letters"
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val gJson = assets.open("graffiti_templates.json").bufferedReader().use { it.readText() }
        val bJson = assets.open("bopomofo_templates.json").bufferedReader().use { it.readText() }
        graffiti = GraffitiRecognizer(gJson)
        bopomofo = BopomofoRecognizer(bJson)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(12), dp(16), dp(12), dp(12))
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left + dp(12), bars.top + dp(12), bars.right + dp(12), bars.bottom + dp(12))
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@StrokeGuideActivity).apply {
                text = "筆畫對照圖卡（綠點 ● 為起筆）"
                textSize = 17f
                setTextColor(Color.parseColor("#E6EDF3"))
                paint.isFakeBoldText = true
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@StrokeGuideActivity).apply {
                text = "關閉"
                setTextColor(Color.WHITE)
                background = roundedBg("#1F2630", "#2E3745")
                setOnClickListener { finish() }
            })
        }
        root.addView(header)

        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabBar)
        }
        root.addView(tabScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10); bottomMargin = dp(10) })

        grid = GridLayout(this).apply { columnCount = 3 }
        val gridScroll = ScrollView(this).apply {
            addView(grid, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(gridScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        renderTabs()
        renderGrid()
    }

    private fun renderTabs() {
        val tabs = listOf(
            "letters" to "Graffiti 英",
            "numbers" to "Graffiti 數",
            "punct" to "符號 / 指令",
            "bpmf_multi" to "注音（多筆）",
            "bpmf_uni" to "注音（單筆）"
        )
        tabBar.removeAllViews()
        for ((id, label) in tabs) {
            val active = id == activeTab
            val btn = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                setTextColor(if (active) Color.WHITE else Color.parseColor("#94A3B8"))
                background = roundedBg(if (active) "#0284C7" else "#1F2630", if (active) "#38BDF8" else "#2E3745")
                minimumHeight = 0
                minHeight = dp(34)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    activeTab = id
                    renderTabs()
                    renderGrid()
                }
            }
            tabBar.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) })
        }
    }

    private fun renderGrid() {
        grid.removeAllViews()
        when (activeTab) {
            "letters" -> graffiti.letterGuides.forEach { addCard(it.label, listOf(it.primaryStroke), it.hint) }
            "numbers" -> graffiti.numberGuides.forEach { addCard(it.label, listOf(it.primaryStroke), it.hint) }
            "punct" -> {
                graffiti.commandGuides.forEach { addCard(it.display, emptyList(), it.hint) }
                graffiti.punctGuides.forEach { addCard(it.label, listOf(it.primaryStroke), it.hint) }
            }
            "bpmf_multi" -> bopomofo.guides.forEach { addCard(it.label, it.multiStrokes, it.hint) }
            "bpmf_uni" -> bopomofo.guides.forEach { addCard(it.label, listOf(it.uniStroke), it.hint) }
        }
    }

    private fun addCard(label: String, strokes: List<List<Pt>>, hint: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedBg("#161B22", "#2E3745")
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        card.addView(TextView(this).apply {
            text = label
            textSize = 18f
            setTextColor(Color.parseColor("#38BDF8"))
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
        })
        if (strokes.isNotEmpty()) {
            card.addView(StrokePreviewView(this, strokes), LinearLayout.LayoutParams(dp(74), dp(74)).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            })
        }
        card.addView(TextView(this).apply {
            text = hint
            textSize = 10.5f
            setTextColor(Color.parseColor("#8B949E"))
            gravity = Gravity.CENTER
        })

        val lp = GridLayout.LayoutParams().apply {
            width = 0
            height = GridLayout.LayoutParams.WRAP_CONTENT
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        grid.addView(card, lp)
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(10).toFloat()
        }
    }

    private class StrokePreviewView(context: Context, private val strokes: List<List<Pt>>) : View(context) {
        private val colors = intArrayOf(
            Color.parseColor("#38BDF8"),
            Color.parseColor("#FBBF24"),
            Color.parseColor("#F472B6"),
            Color.parseColor("#A78BFA")
        )
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#34D399")
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(Color.parseColor("#0B1017"))
            val sx = width / 100f
            val sy = height / 100f
            strokes.forEachIndexed { idx, pts ->
                if (pts.isEmpty()) return@forEachIndexed
                if (pts.size == 1) {
                    canvas.drawCircle(pts[0].x.toFloat() * sx, pts[0].y.toFloat() * sy, 7f, dotPaint)
                    return@forEachIndexed
                }
                strokePaint.color = colors[idx % colors.size]
                val path = Path()
                path.moveTo(pts[0].x.toFloat() * sx, pts[0].y.toFloat() * sy)
                for (i in 1 until pts.size) {
                    path.lineTo(pts[i].x.toFloat() * sx, pts[i].y.toFloat() * sy)
                }
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(pts[0].x.toFloat() * sx, pts[0].y.toFloat() * sy, 6f, dotPaint)
            }
        }
    }
}
