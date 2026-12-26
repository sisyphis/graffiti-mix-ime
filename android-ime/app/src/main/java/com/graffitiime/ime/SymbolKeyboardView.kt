package com.graffitiime.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.graffitiime.engine.SymbolRepository

/**
 * Categorized Symbol Table Keyboard View with recent tab & lock toggle.
 */
class SymbolKeyboardView(
    context: Context,
    private val repository: SymbolRepository,
    private val onSymbolSelected: (String) -> Unit,
    private val onLockChanged: (Boolean) -> Unit,
    private val onBackClicked: () -> Unit
) : LinearLayout(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val tabContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
    }
    private val symbolGrid = GridLayout(context).apply {
        columnCount = 6
    }
    private val lockCheckbox = CheckBox(context).apply {
        text = "鎖定符號鍵盤（連續輸入）"
        setTextColor(Color.parseColor("#CBD5E1"))
        textSize = 12f
        setOnCheckedChangeListener { _, checked -> onLockChanged(checked) }
    }

    private var activeTabId: String = "common"

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#101620"))
        setPadding(dp(6), dp(6), dp(6), dp(4))

        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabContainer)
        }
        addView(tabScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val gridScroll = ScrollView(context).apply {
            addView(symbolGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        addView(gridScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })

        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(lockCheckbox, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val backBtn = Button(context).apply {
                text = "返回輸入"
                textSize = 12f
                setTextColor(Color.WHITE)
                background = roundedBg("#1F2630", "#38BDF8")
                setPadding(dp(12), dp(4), dp(12), dp(4))
                minimumHeight = 0
                minHeight = dp(32)
                setOnClickListener { onBackClicked() }
            }
            addView(backBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        refresh()
    }

    fun setPreferredTabForMode(isChineseMode: Boolean) {
        activeTabId = if (isChineseMode) "common" else "ascii"
    }

    fun refresh() {
        val tabs = repository.getAllTabs()
        tabContainer.removeAllViews()
        for (cat in tabs) {
            val active = cat.id == activeTabId
            val btn = Button(context).apply {
                text = cat.name
                textSize = 12f
                setTextColor(if (active) Color.WHITE else Color.parseColor("#94A3B8"))
                background = roundedBg(if (active) "#0284C7" else "#1F2630", if (active) "#38BDF8" else "#2E3745")
                minimumWidth = 0
                minWidth = dp(46)
                minimumHeight = 0
                minHeight = dp(32)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    activeTabId = cat.id
                    refresh()
                }
            }
            tabContainer.addView(btn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(5)
            })
        }

        val activeCat = tabs.firstOrNull { it.id == activeTabId } ?: tabs[1]
        symbolGrid.removeAllViews()
        for (sym in activeCat.symbols) {
            val key = Button(context).apply {
                text = sym
                textSize = 17f
                isAllCaps = false
                setTextColor(Color.parseColor("#E6EDF3"))
                background = roundedBg("#1F2630", "#2E3745")
                minimumWidth = 0
                minimumHeight = 0
                setPadding(dp(2), dp(6), dp(2), dp(6))
                setOnClickListener {
                    repository.recordUsage(sym)
                    onSymbolSelected(sym)
                    if (activeTabId == "recent") refresh()
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(40)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            symbolGrid.addView(key, lp)
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(8).toFloat()
        }
    }
}
