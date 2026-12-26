package com.graffitiime.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.graffitiime.engine.BoshiamyDatabase
import com.graffitiime.ime.ImePrefs

/**
 * Main Setup Wizard, Settings & Testing Playground Activity for GraffitiMix IME.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var cinStatusText: TextView
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(28))
        }

        // Header
        root.addView(TextView(this).apply {
            text = "GraffitiMix 塗鴉蝦音輸入法"
            textSize = 22f
            setTextColor(Color.parseColor("#E6EDF3"))
            paint.isFakeBoldText = true
        })
        root.addView(TextView(this).apply {
            text = "Palm OS Graffiti 1 • 嘸蝦米 • 混合式手寫注音 • 符號表鍵盤"
            textSize = 13f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, dp(4), 0, dp(16))
        })

        // Card 1: Setup Wizard
        val setupCard = makeCard("1. 啟用與切換輸入法")
        setupCard.addView(makeActionButton("步驟一：前往系統設定啟用 GraffitiMix") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        setupCard.addView(makeActionButton("步驟二：切換為 GraffitiMix 輸入法") {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        })
        setupCard.addView(EditText(this).apply {
            hint = "步驟三：點此試寫（英/數/嘸蝦米/注音/符號）..."
            setHintTextColor(Color.parseColor("#6E7681"))
            setTextColor(Color.parseColor("#E6EDF3"))
            minLines = 3
            gravity = Gravity.TOP
            background = roundedBg("#0B0F14", "#2E3745")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        })
        root.addView(setupCard)

        // Card 2: Boshiamy .cin & Stroke Guide
        val toolsCard = makeCard("2. 嘸蝦米字根表與筆畫圖卡")
        cinStatusText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(0, 0, 0, dp(8))
        }
        toolsCard.addView(cinStatusText)
        toolsCard.addView(makeActionButton("📂 匯入我的嘸蝦米 .cin 字根表") {
            startActivity(Intent(this, CinImportActivity::class.java))
        })
        toolsCard.addView(makeActionButton("📖 檢視 Graffiti 與注音手寫筆畫圖卡") {
            startActivity(Intent(this, StrokeGuideActivity::class.java))
        })
        root.addView(toolsCard)

        // Card 3: Handwriting Preferences
        val prefs = ImePrefs.get(this)
        val prefCard = makeCard("3. 手寫辨識參數設定")

        val currentTimeout = ImePrefs.bopomofoTimeoutMs(this).toInt()
        val timeoutLabel = TextView(this).apply {
            text = "注音多筆畫停頓時間：$currentTimeout ms"
            textSize = 13.5f
            setTextColor(Color.parseColor("#E6EDF3"))
        }
        prefCard.addView(timeoutLabel)

        val seekBar = SeekBar(this).apply {
            max = 620 // 180..800
            progress = (currentTimeout - 180).coerceIn(0, 620)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val ms = 180 + p
                    timeoutLabel.text = "注音多筆畫停頓時間：$ms ms"
                    prefs.edit().putInt(ImePrefs.KEY_BOPOMOFO_TIMEOUT, ms).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        prefCard.addView(seekBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4); bottomMargin = dp(10) })

        val uniSwitch = Switch(this).apply {
            text = "注音極速單筆模式（抬手立即辨識）"
            setTextColor(Color.parseColor("#E6EDF3"))
            isChecked = ImePrefs.unistrokeOnly(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(ImePrefs.KEY_UNISTROKE_ONLY, checked).apply()
            }
        }
        prefCard.addView(uniSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val hapticSwitch = Switch(this).apply {
            text = "手寫完成震動回饋"
            setTextColor(Color.parseColor("#E6EDF3"))
            isChecked = ImePrefs.hapticEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(ImePrefs.KEY_HAPTIC_ENABLED, checked).apply()
            }
        }
        prefCard.addView(hapticSwitch)
        root.addView(prefCard)

        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshCinStatus()
    }

    private fun refreshCinStatus() {
        val db = BoshiamyDatabase(this)
        val text = if (db.hasCustomTable()) {
            "目前使用自訂字根表：${db.cname}（共 ${db.entryCount} 筆字根）"
        } else {
            "目前使用內建測試範例表（請匯入合法持有的 liu.cin / boshiamy.cin）"
        }
        db.close()
        cinStatusText.text = text
    }

    private fun makeCard(title: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#161B22", "#2E3745")
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }

            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 15f
                setTextColor(Color.parseColor("#38BDF8"))
                paint.isFakeBoldText = true
                setPadding(0, 0, 0, dp(10))
            })
        }
    }

    private fun makeActionButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = roundedBg("#1F2630", "#38BDF8")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(12).toFloat()
        }
    }
}
