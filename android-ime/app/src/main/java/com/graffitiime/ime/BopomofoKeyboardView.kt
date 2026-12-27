package com.graffitiime.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.Button
import android.widget.LinearLayout

/**
 * Standard Daqian (大千式) 41-key 4-row Bopomofo keyboard view.
 * Replaces handwritten Bopomofo input while reusing BopomofoComposer & shared PhraseLexicon.
 */
class BopomofoKeyboardView(
    context: Context,
    private val onKeyPressed: (String) -> Unit
) : LinearLayout(context) {

    companion object {
        private val ROWS = listOf(
            listOf("ㄅ", "ㄉ", "ˇ", "ˋ", "ㄓ", "ˊ", "˙", "ㄚ", "ㄞ", "ㄢ", "ㄦ"),
            listOf("ㄆ", "ㄊ", "ㄍ", "ㄐ", "ㄔ", "ㄗ", "ㄧ", "ㄛ", "ㄟ", "ㄣ"),
            listOf("ㄇ", "ㄋ", "ㄎ", "ㄑ", "ㄕ", "ㄘ", "ㄨ", "ㄜ", "ㄠ", "ㄤ"),
            listOf("ㄈ", "ㄌ", "ㄏ", "ㄒ", "ㄖ", "ㄙ", "ㄩ", "ㄝ", "ㄡ", "ㄥ")
        )
        private val TONE_KEYS = setOf("ˊ", "ˇ", "ˋ", "˙")
    }

    var hapticFeedbackEnabledPref: Boolean = true

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#101620"))
        setPadding(dp(4), dp(6), dp(4), dp(4))

        for (rowKeys in ROWS) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
            }
            for (symbol in rowKeys) {
                val isTone = symbol in TONE_KEYS
                val btn = Button(context).apply {
                    text = symbol
                    textSize = if (isTone) 18f else 17f
                    isAllCaps = false
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(if (isTone) Color.parseColor("#7DD3FC") else Color.WHITE)
                    background = roundedBg(
                        if (isTone) "#162A3E" else "#1F2630",
                        if (isTone) "#38BDF8" else "#2E3745"
                    )
                    minimumWidth = 0
                    minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        if (hapticFeedbackEnabledPref) {
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                        onKeyPressed(symbol)
                    }
                }
                row.addView(btn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                })
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(3)
                bottomMargin = dp(3)
            })
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(7).toFloat()
        }
    }
}
