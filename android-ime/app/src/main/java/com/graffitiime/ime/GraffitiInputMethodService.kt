package com.graffitiime.ime

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.graffitiime.engine.*

/**
 * GraffitiMix Android InputMethodService:
 * Full-width Palm OS Graffiti 1 (English / Numbers / Punctuation),
 * Boshiamy (Graffiti radicals + .cin SQLite database),
 * Hybrid Handwritten Bopomofo (Natural Multistroke + Unistroke),
 * and Categorized Symbol Table Keyboard.
 */
class GraffitiInputMethodService : InputMethodService() {

    private lateinit var controller: ImeStateController
    private lateinit var symbolRepository: SymbolRepository
    private lateinit var boshiamyDatabase: BoshiamyDatabase
    private lateinit var demoCinStore: InMemoryBoshiamyStore

    private lateinit var composingView: TextView
    private lateinit var candidateContainer: LinearLayout
    private lateinit var disambigContainer: LinearLayout
    private lateinit var writingPad: WritingPadView
    private lateinit var padWrapper: FrameLayout
    private lateinit var toneRail: LinearLayout
    private lateinit var symbolKeyboardView: SymbolKeyboardView
    private val modeButtons = HashMap<InputMode, Button>()
    private lateinit var shiftBtn: Button
    private lateinit var punctBtn: Button

    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    override fun onCreate() {
        super.onCreate()
        val graffitiJson = assets.open("graffiti_templates.json").bufferedReader().use { it.readText() }
        val bopomofoJson = assets.open("bopomofo_templates.json").bufferedReader().use { it.readText() }
        val dictJson = assets.open("bopomofo_dict.json").bufferedReader().use { it.readText() }
        val symbolsJson = assets.open("symbols.json").bufferedReader().use { it.readText() }
        val demoCinText = assets.open("boshiamy_demo.cin").bufferedReader().use { it.readText() }

        demoCinStore = InMemoryBoshiamyStore(CinParser.parse(demoCinText))
        boshiamyDatabase = BoshiamyDatabase(this)
        val activeStore: BoshiamyStore = if (boshiamyDatabase.hasCustomTable()) boshiamyDatabase else demoCinStore

        controller = ImeStateController(
            graffitiRecognizer = GraffitiRecognizer(graffitiJson),
            bopomofoRecognizer = BopomofoRecognizer(bopomofoJson),
            boshiamyEngine = BoshiamyEngine(activeStore),
            bopomofoComposer = BopomofoComposer(dictJson)
        )
        symbolRepository = SymbolRepository(symbolsJson, ImePrefs.get(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::boshiamyDatabase.isInitialized) {
            boshiamyDatabase.close()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncPreferencesAndStore()
        controller.resetComposing()
        if (::writingPad.isInitialized) {
            writingPad.cancelPendingStrokes()
            refreshUi(ImeActionOutcome())
        }
    }

    private fun syncPreferencesAndStore() {
        val timeout = ImePrefs.bopomofoTimeoutMs(this)
        val uniOnly = ImePrefs.unistrokeOnly(this)
        val haptic = ImePrefs.hapticEnabled(this)

        controller.unistrokeOnlyBopomofo = uniOnly
        val targetStore: BoshiamyStore = if (boshiamyDatabase.hasCustomTable()) boshiamyDatabase else demoCinStore
        controller.boshiamyEngine.setStore(targetStore)

        if (::writingPad.isInitialized) {
            writingPad.multiStrokeTimeoutMs = timeout
            writingPad.unistrokeOnly = uniOnly
            writingPad.hapticFeedbackEnabledPref = haptic
        }
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#11161D"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // 1. Candidate & Composing Strip
        val candidateStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0D1219"))
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        composingView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#38BDF8"))
            background = roundedBg("#16283D", "#38BDF8")
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
        }
        candidateStrip.addView(composingView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        candidateContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val candScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(candidateContainer)
        }
        candidateStrip.addView(candScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        disambigContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        candidateStrip.addView(disambigContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6) })

        root.addView(candidateStrip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))

        // 2. Mode Selector Strip (英 / 數 / 蝦 / 注 / 符)
        val modeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
            setBackgroundColor(Color.parseColor("#141A23"))
        }
        val modeSpecs = listOf(
            InputMode.ENGLISH to "英 ABC",
            InputMode.NUMBER to "數 123",
            InputMode.BOSHIAMY to "蝦 嘸蝦米",
            InputMode.BOPOMOFO to "注 注音",
            InputMode.SYMBOL to "符 符號"
        )
        for ((m, label) in modeSpecs) {
            val btn = Button(this).apply {
                text = label
                textSize = 11.5f
                isAllCaps = false
                minimumWidth = 0
                minimumHeight = 0
                setPadding(dp(2), dp(6), dp(2), dp(6))
                setOnClickListener { switchMode(m) }
            }
            modeButtons[m] = btn
            modeBar.addView(btn, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            })
        }
        root.addView(modeBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 3. Center Input Body (WritingPad + Bopomofo Tone Rail OR SymbolKeyboardView)
        val bodyContainer = FrameLayout(this)

        padWrapper = FrameLayout(this)
        writingPad = WritingPadView(this).apply {
            listener = object : WritingPadView.Listener {
                override fun onGraffitiStroke(stroke: List<Pt>) {
                    val outcome = controller.handleGraffitiStroke(stroke)
                    showRecognizedFeedback(listOf(stroke), outcome.recognizedLabel)
                    applyOutcome(outcome)
                }

                override fun onBopomofoImmediateCheck(stroke: List<Pt>): Boolean {
                    val cmd = controller.detectImmediateBopomofoCommand(stroke)
                    if (cmd != null && cmd.type == ResultType.COMMAND) {
                        val outcome = controller.handleCommand(cmd.label).copy(recognizedLabel = cmd.label)
                        showRecognizedFeedback(listOf(stroke), cmd.label)
                        applyOutcome(outcome)
                        return true
                    }
                    return false
                }

                override fun onBopomofoStrokesReady(strokes: List<List<Pt>>) {
                    val outcome = controller.handleBopomofoStrokes(strokes)
                    showRecognizedFeedback(strokes, outcome.recognizedLabel)
                    applyOutcome(outcome)
                }
            }
        }
        padWrapper.addView(writingPad, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        toneRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(6), dp(6), dp(6))
            visibility = View.GONE
        }
        val tones = listOf("SPACE" to "ˉ", "ˊ" to "ˊ", "ˇ" to "ˇ", "ˋ" to "ˋ", "˙" to "˙")
        for ((toneCode, glyph) in tones) {
            val tBtn = Button(this).apply {
                text = glyph
                textSize = 17f
                setTextColor(Color.WHITE)
                background = roundedBg("#CC1F2630", "#334155")
                minimumWidth = 0
                minimumHeight = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    val outcome = controller.handleToneButton(toneCode)
                    applyOutcome(outcome)
                }
            }
            toneRail.addView(tBtn, LinearLayout.LayoutParams(dp(40), 0, 1f).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            })
        }
        padWrapper.addView(toneRail, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.END
        ))

        symbolKeyboardView = SymbolKeyboardView(
            context = this,
            repository = symbolRepository,
            onSymbolSelected = { sym ->
                val outcome = controller.handleSymbolPick(sym)
                applyOutcome(outcome)
            },
            onLockChanged = { locked -> controller.symbolLock = locked },
            onBackClicked = { switchMode(controller.prevNonSymbolMode) }
        ).apply {
            visibility = View.GONE
        }

        bodyContainer.addView(padWrapper, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        bodyContainer.addView(symbolKeyboardView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(bodyContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(235)))

        // 4. Bottom Action Bar (Shift, .Punct, Space, Backspace, Enter)
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(8))
            setBackgroundColor(Color.parseColor("#0D1219"))
        }

        shiftBtn = makeActionBtn("⇧ Shift", 1f) { applyOutcome(controller.cycleShift()) }
        punctBtn = makeActionBtn(". 符號", 1f) { applyOutcome(controller.togglePunctShift()) }
        val spaceBtn = makeActionBtn("空白 ␣", 1.7f) { applyOutcome(controller.handleCommand("SPACE")) }
        val bsBtn = makeActionBtn("⌫", 1f) { applyOutcome(controller.handleCommand("BACKSPACE")) }
        val enterBtn = makeActionBtn("↵", 1f, primary = true) { applyOutcome(controller.handleCommand("RETURN")) }

        actionBar.addView(shiftBtn)
        actionBar.addView(punctBtn)
        actionBar.addView(spaceBtn)
        actionBar.addView(bsBtn)
        actionBar.addView(enterBtn)
        root.addView(actionBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        syncPreferencesAndStore()
        switchMode(InputMode.ENGLISH)
        return root
    }

    private fun makeActionBtn(label: String, weight: Float, primary: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg(if (primary) "#0284C7" else "#1F2630", if (primary) "#38BDF8" else "#2E3745")
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(4), dp(8), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), weight).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun switchMode(newMode: InputMode) {
        writingPad.cancelPendingStrokes()
        val outcome = controller.setMode(newMode)
        applyOutcome(outcome)
    }

    private fun applyOutcome(outcome: ImeActionOutcome) {
        val ic = currentInputConnection
        if (ic != null) {
            if (outcome.deleteLastChar) {
                ic.deleteSurroundingText(1, 0)
            }
            if (!outcome.commitText.isNullOrEmpty()) {
                ic.commitText(outcome.commitText, 1)
            }
            if (outcome.sendEnterKey) {
                val handled = sendDefaultEditorAction(true)
                if (!handled) {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
            }
            if (outcome.composingText.isNotEmpty()) {
                ic.setComposingText(outcome.composingText, 1)
            } else {
                ic.finishComposingText()
            }
        }
        refreshUi(outcome)
    }

    private fun refreshUi(outcome: ImeActionOutcome) {
        val m = controller.mode
        val isSymbol = m == InputMode.SYMBOL
        padWrapper.visibility = if (isSymbol) View.GONE else View.VISIBLE
        symbolKeyboardView.visibility = if (isSymbol) View.VISIBLE else View.GONE
        toneRail.visibility = if (m == InputMode.BOPOMOFO) View.VISIBLE else View.GONE
        writingPad.multiStrokeMode = (m == InputMode.BOPOMOFO)
        if (isSymbol) symbolKeyboardView.refresh()

        for ((modeKey, btn) in modeButtons) {
            val active = modeKey == m
            btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#94A3B8"))
            btn.background = roundedBg(if (active) "#0284C7" else "#1F2630", if (active) "#38BDF8" else "#2E3745")
        }

        writingPad.hudModeText = when (m) {
            InputMode.ENGLISH -> "英文 Graffiti 1"
            InputMode.NUMBER -> "數字 Graffiti 1"
            InputMode.BOSHIAMY -> "嘸蝦米 (${controller.boshiamyEngine.tableName})"
            InputMode.BOPOMOFO -> if (controller.unistrokeOnlyBopomofo) "注音手寫（極速單筆）" else "注音手寫（多筆＋連寫）"
            InputMode.SYMBOL -> "符號表"
        }

        writingPad.watermarkText = when (m) {
            InputMode.ENGLISH -> "全寬單區手寫 • →空白 ←退格 ↙換行 ↑Shift .符號"
            InputMode.NUMBER -> "數字 0–9 • Graffiti 4(L形) 5(左下彎) • →空白 ←退格"
            InputMode.BOSHIAMY -> "手寫字根 a–z • →送出第一字 • v 選第二字"
            InputMode.BOPOMOFO -> "手寫注音 ㄅ–ㄦ • →一聲/送出 ↗ˊ Vˇ ↘ˋ 點˙"
            InputMode.SYMBOL -> ""
        }

        val stateHints = ArrayList<String>()
        if (m == InputMode.ENGLISH) {
            if (controller.shiftState == 1) stateHints.add("⇧ 大寫 (單次)")
            if (controller.shiftState == 2) stateHints.add("⇪ CAPS 鎖定")
        }
        if (controller.punctShift) stateHints.add(". 符號模式（寫符號或再點一次輸出 .）")
        writingPad.hudStateText = stateHints.joinToString(" • ")

        shiftBtn.background = roundedBg(
            if (controller.shiftState > 0) "#163A59" else "#1F2630",
            if (controller.shiftState > 0) "#38BDF8" else "#2E3745"
        )
        punctBtn.background = roundedBg(
            if (controller.punctShift) "#163A59" else "#1F2630",
            if (controller.punctShift) "#38BDF8" else "#2E3745"
        )

        // Composing text
        if (outcome.composingText.isNotEmpty()) {
            composingView.text = outcome.composingText
            composingView.visibility = View.VISIBLE
        } else {
            composingView.visibility = View.GONE
        }

        // Candidate strip
        candidateContainer.removeAllViews()
        for ((idx, item) in outcome.candidates.withIndex()) {
            val btn = Button(this).apply {
                text = if (item.sub.isNotEmpty()) "${item.text}${item.sub}" else item.text
                textSize = 15f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = roundedBg(
                    if (idx == 0) "#163A59" else "#1F2630",
                    if (idx == 0) "#38BDF8" else "#2E3745"
                )
                minimumWidth = 0
                minWidth = dp(40)
                minimumHeight = 0
                minHeight = dp(32)
                setPadding(dp(10), dp(2), dp(10), dp(2))
                setOnClickListener { applyOutcome(controller.pickCandidate(item.index)) }
            }
            candidateContainer.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            ).apply { marginEnd = dp(5) })
        }

        // Disambiguation chips
        disambigContainer.removeAllViews()
        if (outcome.disambigChips.size > 1) {
            disambigContainer.visibility = View.VISIBLE
            for ((idx, label) in outcome.disambigChips.withIndex()) {
                val chip = Button(this).apply {
                    text = label
                    textSize = 13f
                    isAllCaps = false
                    setTextColor(Color.parseColor("#FBBF24"))
                    background = roundedBg(
                        if (idx == 0) "#3D3117" else "#1E242E",
                        if (idx == 0) "#FBBF24" else "#475569"
                    )
                    minimumWidth = 0
                    minWidth = dp(32)
                    minimumHeight = 0
                    minHeight = dp(30)
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                    setOnClickListener { applyOutcome(controller.swapDisambiguation(idx)) }
                }
                disambigContainer.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(32)
                ).apply { marginStart = dp(3) })
            }
        } else {
            disambigContainer.visibility = View.GONE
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
