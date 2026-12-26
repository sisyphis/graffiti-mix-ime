package com.graffitiime.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.graffitiime.engine.BoshiamyDatabase
import com.graffitiime.engine.CinParser
import java.util.concurrent.Executors

/**
 * Activity allowing users to import their own legal Boshiamy .cin table via Android SAF.
 */
class CinImportActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    private val openCinLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(18), dp(24), dp(18), dp(24))
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left + dp(18), bars.top + dp(18), bars.right + dp(18), bars.bottom + dp(24))
            insets
        }

        root.addView(TextView(this).apply {
            text = "匯入嘸蝦米 .cin 字根表"
            textSize = 20f
            setTextColor(Color.parseColor("#E6EDF3"))
            paint.isFakeBoldText = true
            setPadding(0, 0, 0, dp(8))
        })

        root.addView(TextView(this).apply {
            text = "支援標準 OpenVanilla / XCIN / gcin .cin 格式（UTF-8）。匯入後將建立本機 SQLite B-Tree 索引，供輸入法即時查詢。"
            textSize = 13.5f
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 0, 0, dp(16))
        })

        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#34D399"))
            background = roundedBg("#161B22", "#2E3745")
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        root.addView(statusView)

        root.addView(Button(this).apply {
            text = "選擇本機 .cin 檔案"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#0284C7", "#38BDF8")
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { openCinLauncher.launch(arrayOf("*/*")) }
        })

        root.addView(Button(this).apply {
            text = "清除自訂表格（還原內建範例表）"
            isAllCaps = false
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundedBg("#1F2630", "#7F1D1D")
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener {
                val db = BoshiamyDatabase(this@CinImportActivity)
                db.clearImportedTable()
                db.close()
                refreshStatus()
            }
        })

        root.addView(Button(this).apply {
            text = "返回"
            isAllCaps = false
            setTextColor(Color.parseColor("#CBD5E1"))
            background = roundedBg("#161B22", "#2E3745")
            setOnClickListener { finish() }
        })

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        refreshStatus()
    }

    private fun importFromUri(uri: Uri) {
        statusView.text = "正在解析並建立 SQLite 索引，請稍候..."
        executor.execute {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("無法讀取檔案內容")
                val parsed = CinParser.parse(text)
                if (parsed.entryCount == 0) {
                    runOnUiThread {
                        statusView.text = "匯入失敗：檔案內未偵測到有效的 %chardef 字根資料。"
                    }
                    return@execute
                }
                val db = BoshiamyDatabase(this)
                db.importParsedCin(parsed)
                db.close()
                runOnUiThread {
                    statusView.text = "匯入成功！表格：${parsed.meta.cname}（共 ${parsed.entryCount} 筆字根）。切回輸入法即可使用。"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusView.text = "匯入失敗：${e.message}"
                }
            }
        }
    }

    private fun refreshStatus() {
        val db = BoshiamyDatabase(this)
        statusView.text = if (db.hasCustomTable()) {
            "目前自訂表格：${db.cname}\n已建立索引筆數：${db.entryCount} 筆"
        } else {
            "尚未匯入自訂 .cin 表格。\n輸入法目前使用內建測試範例表。"
        }
        db.close()
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(10).toFloat()
        }
    }
}
