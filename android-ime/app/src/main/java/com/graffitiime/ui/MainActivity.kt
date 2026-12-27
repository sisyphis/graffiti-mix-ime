package com.graffitiime.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.graffitiime.engine.BoshiamyDatabase
import com.graffitiime.ime.ImePrefs
import com.graffitiime.ime.InputMode

/**
 * Main Setup Wizard, Settings & Testing Playground Activity for GraffitiMix IME.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var cinStatusText: TextView
    private lateinit var learnedPhraseStatusText: TextView
    private lateinit var modeOrderContainer: LinearLayout
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    private val exportPhrasesLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) exportUserPhrasesToUri(uri)
    }

    private val importPhrasesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importUserPhrasesFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
            clipToPadding = false
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Header
        root.addView(TextView(this).apply {
            text = "GraffitiMix 塗鴉蝦音輸入法"
            textSize = 22f
            setTextColor(Color.parseColor("#E6EDF3"))
            paint.isFakeBoldText = true
        })
        root.addView(TextView(this).apply {
            text = "Palm OS Graffiti 1 • 嘸蝦米連打 • 手寫注音 • 漢語拼音 • 符號表"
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
            hint = "步驟三：點此試寫（英/數/蝦/注/拼/符）..."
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

        // Card 3: Input Mode Order & Visibility
        val modeCard = makeCard("3. 輸入法排列順序與顯示")
        modeCard.addView(TextView(this).apply {
            text = "可自由調整鍵盤上方 [英/數/蝦/注/拼/符] 的順序與顯示狀態；排在最前面的啟用輸入法即為預設模式。"
            textSize = 12.5f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 0, 0, dp(10))
        })

        modeOrderContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        modeCard.addView(modeOrderContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })
        renderModeOrderList()

        val rememberSwitch = Switch(this).apply {
            text = "開啟鍵盤時記住上次使用的輸入法"
            setTextColor(Color.parseColor("#E6EDF3"))
            isChecked = ImePrefs.rememberLastMode(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                ImePrefs.setRememberLastMode(this@MainActivity, checked)
            }
        }
        modeCard.addView(rememberSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        modeCard.addView(Button(this).apply {
            text = "還原預設排列順序"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            background = roundedBg("#1F2630", "#334155")
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                ImePrefs.setModeOrder(this@MainActivity, ImePrefs.DEFAULT_MODE_ORDER)
                ImePrefs.setEnabledModes(this@MainActivity, ImePrefs.DEFAULT_MODE_ORDER.toSet())
                renderModeOrderList()
            }
        })
        root.addView(modeCard)

        // Card 4: Handwriting & Dictionary Preferences
        val prefs = ImePrefs.get(this)
        val prefCard = makeCard("4. 手寫辨識與詞庫設定")

        val boshiamyContSwitch = Switch(this).apply {
            text = "嘸蝦米連續輸入（免空白自動斷詞＋常用詞）"
            setTextColor(Color.parseColor("#E6EDF3"))
            isChecked = ImePrefs.boshiamyContinuous(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                ImePrefs.setBoshiamyContinuous(this@MainActivity, checked)
            }
        }
        prefCard.addView(boshiamyContSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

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
            text = "手寫完成與按鍵震動回饋"
            setTextColor(Color.parseColor("#E6EDF3"))
            isChecked = ImePrefs.hapticEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(ImePrefs.KEY_HAPTIC_ENABLED, checked).apply()
            }
        }
        prefCard.addView(hapticSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        learnedPhraseStatusText = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, dp(6))
        }
        prefCard.addView(learnedPhraseStatusText)

        val phraseBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        phraseBtnRow.addView(Button(this).apply {
            text = "📤 匯出慣用詞庫"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedBg("#1F2630", "#38BDF8")
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                exportPhrasesLauncher.launch("graffiti_user_phrases.txt")
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })

        phraseBtnRow.addView(Button(this).apply {
            text = "📥 匯入慣用詞庫"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedBg("#1F2630", "#34D399")
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                importPhrasesLauncher.launch(arrayOf("text/plain", "*/*"))
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        prefCard.addView(phraseBtnRow)

        prefCard.addView(Button(this).apply {
            text = "清除個人慣用詞學習紀錄"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundedBg("#1F2630", "#7F1D1D")
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                val db = BoshiamyDatabase(this@MainActivity)
                db.clearUserPhrases()
                db.close()
                refreshDbStatus()
                Toast.makeText(this@MainActivity, "已清除個人慣用詞紀錄", Toast.LENGTH_SHORT).show()
            }
        })

        root.addView(prefCard)

        scroll.addView(root)
        setContentView(scroll)
        ViewCompat.requestApplyInsets(scroll)
    }

    private fun exportUserPhrasesToUri(uri: Uri) {
        try {
            val db = BoshiamyDatabase(this)
            val phrases = db.exportUserPhrases()
            db.close()
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                writer.write("# GraffitiMix IME Personal User Phrases (phrase<TAB>freq)\n")
                for ((phrase, freq) in phrases) {
                    writer.write("$phrase\t$freq\n")
                }
            }
            Toast.makeText(this, "已匯出 ${phrases.size} 筆個人慣用詞", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "匯出失敗：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importUserPhrasesFromUri(uri: Uri) {
        try {
            val entries = ArrayList<Pair<String, Int>>()
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                reader.lineSequence().forEach { raw ->
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("#")) return@forEach
                    val parts = line.split(Regex("\\s+"))
                    val phrase = parts[0].trim()
                    val freq = parts.getOrNull(1)?.toIntOrNull() ?: 1
                    if (phrase.isNotEmpty()) entries.add(phrase to freq)
                }
            }
            val db = BoshiamyDatabase(this)
            val count = db.importUserPhrases(entries)
            db.close()
            refreshDbStatus()
            Toast.makeText(this, "已匯入 $count 筆個人慣用詞", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "匯入失敗：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDbStatus()
        renderModeOrderList()
    }

    private fun renderModeOrderList() {
        val order = ImePrefs.modeOrder(this).toMutableList()
        val enabled = ImePrefs.enabledModes(this).toMutableSet()
        modeOrderContainer.removeAllViews()

        for ((index, mode) in order.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg("#0F141B", "#263040")
                setPadding(dp(10), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }

            val badge = TextView(this).apply {
                text = mode.shortLabel
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBg("#0284C7", "#38BDF8")
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }
            row.addView(badge, LinearLayout.LayoutParams(dp(34), dp(30)).apply { marginEnd = dp(10) })

            val label = TextView(this).apply {
                text = mode.displayName
                textSize = 14f
                setTextColor(if (mode in enabled) Color.parseColor("#E6EDF3") else Color.parseColor("#64748B"))
            }
            row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val upBtn = makeSmallOrderBtn("▲", enabled = index > 0) {
                val moved = order.removeAt(index)
                order.add(index - 1, moved)
                ImePrefs.setModeOrder(this, order)
                renderModeOrderList()
            }
            row.addView(upBtn, LinearLayout.LayoutParams(dp(36), dp(32)).apply { marginEnd = dp(4) })

            val downBtn = makeSmallOrderBtn("▼", enabled = index < order.lastIndex) {
                val moved = order.removeAt(index)
                order.add(index + 1, moved)
                ImePrefs.setModeOrder(this, order)
                renderModeOrderList()
            }
            row.addView(downBtn, LinearLayout.LayoutParams(dp(36), dp(32)).apply { marginEnd = dp(6) })

            val toggle = Switch(this).apply {
                isChecked = mode in enabled
                setOnCheckedChangeListener { btn, isChecked ->
                    val cur = ImePrefs.enabledModes(this@MainActivity).toMutableSet()
                    if (isChecked) {
                        cur.add(mode)
                    } else {
                        cur.remove(mode)
                        if (cur.none { it != InputMode.SYMBOL }) {
                            btn.isChecked = true
                            Toast.makeText(this@MainActivity, "至少需保留一種輸入模式", Toast.LENGTH_SHORT).show()
                            return@setOnCheckedChangeListener
                        }
                    }
                    ImePrefs.setEnabledModes(this@MainActivity, cur)
                    label.setTextColor(if (isChecked) Color.parseColor("#E6EDF3") else Color.parseColor("#64748B"))
                }
            }
            row.addView(toggle)

            modeOrderContainer.addView(row)
        }
    }

    private fun makeSmallOrderBtn(symbol: String, enabled: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = symbol
            textSize = 12f
            isEnabled = enabled
            setTextColor(if (enabled) Color.WHITE else Color.parseColor("#475569"))
            background = roundedBg(if (enabled) "#1F2630" else "#121720", if (enabled) "#38BDF8" else "#1E293B")
            minimumWidth = 0
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            setOnClickListener { onClick() }
        }
    }

    private fun refreshDbStatus() {
        val db = BoshiamyDatabase(this)
        val cinText = if (db.hasCustomTable()) {
            "目前使用自訂字根表：${db.cname}（共 ${db.entryCount} 筆字根）"
        } else {
            "目前使用內建測試範例表（請匯入合法持有的 liu.cin / boshiamy.cin）"
        }
        val learnedCount = db.userPhraseCount()
        val manualCount = db.manualPhraseCount()
        db.close()
        cinStatusText.text = cinText
        learnedPhraseStatusText.text = "個人慣用詞庫：共 $learnedCount 筆（含手動加詞 $manualCount 筆，蝦／注／拼共用）"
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
