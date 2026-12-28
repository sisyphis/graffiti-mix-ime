package com.graffitiime.ime

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.graffitiime.engine.*
import java.util.concurrent.Executors

/**
 * GraffitiMix Android InputMethodService:
 * Full-width Palm OS Graffiti 1 (English / Numbers / Punctuation),
 * Boshiamy (Graffiti radicals + .cin SQLite + continuous DP segmentation),
 * Hybrid Handwritten Bopomofo (Natural Multistroke + Unistroke),
 * Traditional Chinese Pinyin (Graffiti a-z auto-segmentation),
 * and Categorized Symbol Table Keyboard.
 */
class GraffitiInputMethodService : InputMethodService() {

    private lateinit var controller: ImeStateController
    private lateinit var symbolRepository: SymbolRepository
    private lateinit var boshiamyDatabase: BoshiamyDatabase
    private lateinit var demoCinStore: InMemoryBoshiamyStore
    private lateinit var phraseLexicon: PhraseLexicon

    private lateinit var rootView: LinearLayout
    private lateinit var addWordBar: LinearLayout
    private lateinit var addWordPreviewView: TextView
    private lateinit var addWordConfirmBtn: Button
    private lateinit var addWordBtn: Button
    private lateinit var modeBar: LinearLayout
    private lateinit var composingRow: LinearLayout
    private lateinit var composingScroll: HorizontalScrollView
    private lateinit var composingView: TextView
    private lateinit var candidateContainer: LinearLayout
    private lateinit var disambigContainer: LinearLayout
    private lateinit var writingPad: WritingPadView
    private lateinit var padWrapper: FrameLayout
    private lateinit var toneRail: LinearLayout
    private lateinit var bopomofoKeyboardView: BopomofoKeyboardView
    private lateinit var symbolKeyboardView: SymbolKeyboardView
    private val modeButtons = LinkedHashMap<InputMode, Button>()
    private var renderedModeOrder: List<InputMode> = emptyList()
    private lateinit var shiftBtn: ActionKeyView
    private lateinit var punctBtn: ActionKeyView

    private var addWordMode: Boolean = false
    private val addWordBuffer = StringBuilder()
    private var addWordQuickPicks: List<String> = emptyList()
    private var addWordStatusBanner: String? = null
    private var clearBannerRunnable: Runnable? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val dbExecutor = Executors.newSingleThreadExecutor()
    private var activeRepeatRunnable: Runnable? = null

    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()

    private fun recordPhraseAsync(phrase: String) {
        dbExecutor.execute {
            try {
                boshiamyDatabase.recordUserPhrase(phrase)
            } catch (_: Exception) {
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val graffitiJson = assets.open("graffiti_templates.json").bufferedReader().use { it.readText() }
        val bopomofoJson = assets.open("bopomofo_templates.json").bufferedReader().use { it.readText() }
        val dictJson = assets.open("bopomofo_dict.json").bufferedReader().use { it.readText() }
        val symbolsJson = assets.open("symbols.json").bufferedReader().use { it.readText() }
        val demoCinText = assets.open("boshiamy_demo.cin").bufferedReader().use { it.readText() }

        demoCinStore = InMemoryBoshiamyStore(CinParser.parse(demoCinText))
        boshiamyDatabase = BoshiamyDatabase(this)
        phraseLexicon = PhraseLexicon(dictJson).apply {
            loadUserFrequencies(boshiamyDatabase.loadUserPhrases())
            loadManualPhrases(boshiamyDatabase.loadManualPhrases())
        }

        val activeStore: BoshiamyStore = if (boshiamyDatabase.hasCustomTable()) boshiamyDatabase else demoCinStore
        val boshiamyEngine = BoshiamyEngine(activeStore, phraseLexicon).apply {
            continuousMode = ImePrefs.boshiamyContinuous(this@GraffitiInputMethodService)
            onPhraseCommitted = ::recordPhraseAsync
        }
        val bopomofoComposer = BopomofoComposer(dictJson, phraseLexicon).apply {
            onPhraseCommitted = ::recordPhraseAsync
        }
        val pinyinComposer = PinyinComposer(dictJson, phraseLexicon).apply {
            onPhraseCommitted = ::recordPhraseAsync
        }

        controller = ImeStateController(
            graffitiRecognizer = GraffitiRecognizer(graffitiJson),
            bopomofoRecognizer = BopomofoRecognizer(bopomofoJson),
            boshiamyEngine = boshiamyEngine,
            bopomofoComposer = bopomofoComposer,
            pinyinComposer = pinyinComposer
        )
        symbolRepository = SymbolRepository(symbolsJson, ImePrefs.get(this))
    }

    override fun onDestroy() {
        stopRepeatKey()
        clearBannerRunnable?.let { mainHandler.removeCallbacks(it) }
        dbExecutor.shutdown()
        super.onDestroy()
        if (::boshiamyDatabase.isInitialized) {
            boshiamyDatabase.close()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopRepeatKey()
        exitAddWordMode(refresh = false)
        super.onFinishInputView(finishingInput)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        stopRepeatKey()
        exitAddWordMode(refresh = false)
        syncPreferencesAndStore()
        controller.resetComposing()
        if (::writingPad.isInitialized) {
            writingPad.cancelPendingStrokes()
            val ordered = ImePrefs.activeOrderedModes(this)
            val targetMode = if (!restarting || controller.mode !in ordered) {
                ImePrefs.initialMode(this)
            } else {
                controller.mode
            }
            val outcome = controller.setMode(targetMode)
            if (targetMode == InputMode.SYMBOL) {
                symbolKeyboardView.setPreferredTabForMode(controller.prevNonSymbolMode.isChineseMode())
            }
            refreshUi(outcome)
        }
    }

    private fun syncPreferencesAndStore() {
        val timeout = ImePrefs.bopomofoTimeoutMs(this)
        val uniOnly = ImePrefs.unistrokeOnly(this)
        val haptic = ImePrefs.hapticEnabled(this)
        val boshiamyCont = ImePrefs.boshiamyContinuous(this)

        controller.unistrokeOnlyBopomofo = uniOnly
        controller.boshiamyEngine.continuousMode = boshiamyCont
        phraseLexicon.loadUserFrequencies(boshiamyDatabase.loadUserPhrases())
        phraseLexicon.loadManualPhrases(boshiamyDatabase.loadManualPhrases())

        val targetStore: BoshiamyStore = if (boshiamyDatabase.hasCustomTable()) boshiamyDatabase else demoCinStore
        controller.boshiamyEngine.setStore(targetStore)
        controller.boshiamyEngine.invalidateCache()

        if (::writingPad.isInitialized) {
            writingPad.multiStrokeTimeoutMs = timeout
            writingPad.unistrokeOnly = uniOnly
            writingPad.hapticFeedbackEnabledPref = haptic
        }
        if (::bopomofoKeyboardView.isInitialized) {
            bopomofoKeyboardView.hapticFeedbackEnabledPref = haptic
        }
        if (::modeBar.isInitialized) {
            rebuildModeBarIfNeeded()
        }
    }

    private fun rebuildModeBarIfNeeded() {
        val desiredOrder = ImePrefs.activeOrderedModes(this)
        if (desiredOrder == renderedModeOrder && modeButtons.isNotEmpty()) return
        renderedModeOrder = desiredOrder
        modeBar.removeAllViews()
        modeButtons.clear()

        for (m in desiredOrder) {
            val btn = Button(this).apply {
                text = m.shortLabel
                textSize = 14.5f
                isAllCaps = false
                minimumWidth = 0
                minimumHeight = 0
                setPadding(dp(2), dp(4), dp(2), dp(4))
                setOnClickListener { switchMode(m) }
            }
            modeButtons[m] = btn
            modeBar.addView(btn, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            })
        }
    }

    override fun onCreateInputView(): View {
        @Suppress("DEPRECATION")
        window?.window?.navigationBarColor = Color.parseColor("#0D1219")

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1219"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Prevent Android's bottom IME navigation bar (collapse keyboard button & switcher)
        // from overlapping the bottom action bar (especially the leftmost Shift key).
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val navInsets = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(navInsets.left, 0, navInsets.right, navInsets.bottom)
            insets
        }

        // 0. Manual Add-Word Bar (visible only while in independent add-word mode)
        addWordBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setBackgroundColor(Color.parseColor("#112622"))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            visibility = View.GONE
        }
        val addWordBadge = TextView(this).apply {
            text = "加詞"
            textSize = 12f
            setTextColor(Color.parseColor("#34D399"))
            background = roundedBg("#0A3629", "#34D399")
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        addWordBar.addView(addWordBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        addWordPreviewView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        addWordBar.addView(addWordPreviewView, LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ))

        addWordConfirmBtn = Button(this).apply {
            text = "✓ 加入"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#059669", "#34D399")
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { confirmAddWordBuffer() }
        }
        addWordBar.addView(addWordConfirmBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(30)
        ).apply { marginStart = dp(6) })

        val addWordCancelBtn = Button(this).apply {
            text = "✕"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor("#CBD5E1"))
            background = roundedBg("#1F2630", "#475569")
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { exitAddWordMode(refresh = true) }
        }
        addWordBar.addView(addWordCancelBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(30)
        ).apply { marginStart = dp(4) })

        rootView.addView(addWordBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)))

        // 1. Two-row Composing & Candidate Strip (LIME-inspired: long codes stay above candidates)
        val candidateStrip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1219"))
        }

        composingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B1017"))
            setPadding(dp(8), dp(2), dp(8), dp(1))
            visibility = View.GONE
        }
        composingView = TextView(this).apply {
            textSize = 12.5f
            maxLines = 1
            isSingleLine = true
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(dp(2), dp(0), dp(2), dp(0))
        }
        composingScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(composingView)
        }
        composingRow.addView(composingScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        candidateStrip.addView(composingRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val candidateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        candidateContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val candScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(candidateContainer)
        }
        candidateRow.addView(candScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        disambigContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        candidateRow.addView(disambigContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6) })

        addWordBtn = Button(this).apply {
            text = "+詞"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#34D399"))
            background = roundedBg("#162421", "#2D6A57")
            minimumWidth = 0
            minWidth = dp(40)
            minimumHeight = 0
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { onAddWordButtonClicked() }
        }
        candidateRow.addView(addWordBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(32)
        ).apply { marginStart = dp(6) })

        candidateStrip.addView(candidateRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)))
        rootView.addView(candidateStrip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // 2. Mode Selector Strip (customizable order, short single-char labels: 英 / 數 / 蝦 / 注 / 拼 / 符)
        modeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
            setBackgroundColor(Color.parseColor("#141A23"))
        }
        rebuildModeBarIfNeeded()
        rootView.addView(modeBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 3. Center Input Body (WritingPad + Bopomofo Tone Rail OR SymbolKeyboardView)
        val bodyContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#11161D"))
        }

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

        bopomofoKeyboardView = BopomofoKeyboardView(
            context = this,
            onKeyPressed = { sym ->
                applyOutcome(controller.handleBopomofoKey(sym))
            }
        ).apply {
            visibility = View.GONE
        }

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
        bodyContainer.addView(bopomofoKeyboardView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        bodyContainer.addView(symbolKeyboardView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        rootView.addView(bodyContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(235)))

        // 4. Bottom Action Bar (uniform vector-icon keys with baseline alignment disabled & safe bottom clearance)
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(dp(56), dp(6), dp(56), dp(12))
            setBackgroundColor(Color.parseColor("#0D1219"))
        }

        shiftBtn = makeActionKey(ActionKeyView.IconType.SHIFT, 1f, contentDesc = "Shift") {
            applyOutcome(controller.cycleShift())
        }
        punctBtn = makeActionKey(ActionKeyView.IconType.PUNCT_ZH, 1f, contentDesc = "標點符號") {
            writingPad.cancelPendingStrokes()
            applyOutcome(controller.togglePunctShift())
        }
        val spaceBtn = makeActionKey(ActionKeyView.IconType.SPACE, 1.6f, contentDesc = "空白") {}
        attachRepeatableTouchListener(
            btn = spaceBtn,
            initialDelayMs = 400L,
            repeatIntervalMs = 90L,
            blockRepeatWhenComposing = true
        ) {
            applyOutcome(controller.handleCommand("SPACE"))
        }

        val bsBtn = makeActionKey(ActionKeyView.IconType.BACKSPACE, 1f, contentDesc = "退格") {}
        attachRepeatableTouchListener(
            btn = bsBtn,
            initialDelayMs = 400L,
            repeatIntervalMs = 65L,
            blockRepeatWhenComposing = false
        ) {
            applyOutcome(controller.handleCommand("BACKSPACE"))
        }

        val enterBtn = makeActionKey(ActionKeyView.IconType.ENTER, 1f, primary = true, contentDesc = "換行") {
            applyOutcome(controller.handleCommand("RETURN"))
        }

        actionBar.addView(shiftBtn)
        actionBar.addView(punctBtn)
        actionBar.addView(spaceBtn)
        actionBar.addView(bsBtn)
        actionBar.addView(enterBtn)
        rootView.addView(actionBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        syncPreferencesAndStore()
        switchMode(ImePrefs.initialMode(this))
        ViewCompat.requestApplyInsets(rootView)
        return rootView
    }

    private fun stopRepeatKey() {
        activeRepeatRunnable?.let { mainHandler.removeCallbacks(it) }
        activeRepeatRunnable = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachRepeatableTouchListener(
        btn: View,
        initialDelayMs: Long,
        repeatIntervalMs: Long,
        blockRepeatWhenComposing: Boolean,
        action: () -> Unit
    ) {
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopRepeatKey()
                    v.isPressed = true
                    val hadComposing = controller.hasComposingBuffer()
                    if (ImePrefs.hapticEnabled(this)) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    action()
                    if (!(blockRepeatWhenComposing && hadComposing)) {
                        val r = object : Runnable {
                            override fun run() {
                                action()
                                mainHandler.postDelayed(this, repeatIntervalMs)
                            }
                        }
                        activeRepeatRunnable = r
                        mainHandler.postDelayed(r, initialDelayMs)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    stopRepeatKey()
                    true
                }
                else -> false
            }
        }
    }

    private fun makeActionKey(
        iconType: ActionKeyView.IconType,
        weight: Float,
        primary: Boolean = false,
        contentDesc: String,
        onClick: () -> Unit
    ): ActionKeyView {
        return ActionKeyView(this, iconType).apply {
            contentDescription = contentDesc
            background = roundedBg(if (primary) "#0284C7" else "#1F2630", if (primary) "#38BDF8" else "#2E3745")
            layoutParams = LinearLayout.LayoutParams(0, dp(42), weight).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener {
                if (ImePrefs.hapticEnabled(this@GraffitiInputMethodService)) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                onClick()
            }
        }
    }

    // ---------- Manual Add-Word Mode (Option C: selection capture + cursor-before quick picks + composing) ----------

    private fun onAddWordButtonClicked() {
        if (addWordMode) {
            exitAddWordMode(refresh = true)
            return
        }
        val ic = currentInputConnection
        val selected = ic?.getSelectedText(0)?.toString()?.trim().orEmpty()
        if (selected.isNotEmpty()) {
            if (selected.length in 2..PhraseLexicon.MAX_MANUAL_LEN) {
                saveManualPhrase(selected)
                return
            } else {
                showStatusBanner("請框選 2–${PhraseLexicon.MAX_MANUAL_LEN} 字加入詞庫")
                return
            }
        }
        enterAddWordMode()
    }

    private fun enterAddWordMode() {
        if (::writingPad.isInitialized) writingPad.cancelPendingStrokes()
        controller.resetComposing()
        currentInputConnection?.finishComposingText()

        addWordMode = true
        addWordBuffer.clear()
        val before = currentInputConnection?.getTextBeforeCursor(8, 0)?.toString().orEmpty()
        addWordQuickPicks = extractQuickPickCandidates(before)
        addWordStatusBanner = null
        clearBannerRunnable?.let { mainHandler.removeCallbacks(it) }

        refreshUi(controller.setMode(controller.mode))
    }

    private fun exitAddWordMode(refresh: Boolean) {
        if (!addWordMode && addWordBuffer.isEmpty() && addWordQuickPicks.isEmpty()) return
        addWordMode = false
        addWordBuffer.clear()
        addWordQuickPicks = emptyList()
        if (::writingPad.isInitialized) writingPad.cancelPendingStrokes()
        controller.resetComposing()
        if (refresh && ::rootView.isInitialized) {
            refreshUi(controller.setMode(controller.mode))
        }
    }

    private fun confirmAddWordBuffer() {
        val phrase = addWordBuffer.toString().trim()
        if (phrase.length !in 2..PhraseLexicon.MAX_MANUAL_LEN) {
            showStatusBanner("新詞長度需為 2–${PhraseLexicon.MAX_MANUAL_LEN} 字")
            return
        }
        exitAddWordMode(refresh = false)
        saveManualPhrase(phrase)
    }

    private fun saveManualPhrase(phrase: String) {
        val clean = phrase.trim()
        if (clean.length !in 2..PhraseLexicon.MAX_MANUAL_LEN) return
        val isNew = phraseLexicon.addManualPhrase(clean)
        dbExecutor.execute {
            try {
                boshiamyDatabase.addManualPhrase(clean)
            } catch (_: Exception) {
            }
        }
        showStatusBanner(if (isNew) "✓ 已加入「$clean」" else "✓ 已更新「$clean」")
    }

    private fun showStatusBanner(msg: String) {
        addWordStatusBanner = msg
        clearBannerRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            addWordStatusBanner = null
            if (::rootView.isInitialized) {
                refreshUi(controller.setMode(controller.mode))
            }
        }
        clearBannerRunnable = r
        mainHandler.postDelayed(r, 2200L)
        if (::rootView.isInitialized) {
            refreshUi(controller.setMode(controller.mode))
        }
    }

    private fun extractQuickPickCandidates(beforeCursor: String): List<String> {
        if (beforeCursor.isEmpty()) return emptyList()
        // Collect trailing contiguous word characters (stop at whitespace or punctuation)
        var start = beforeCursor.length
        while (start > 0 && beforeCursor.length - start < 6) {
            val ch = beforeCursor[start - 1]
            if (ch.isWhitespace() || isPunctuationSeparator(ch)) break
            start--
        }
        val chunk = beforeCursor.substring(start)
        if (chunk.length < 2) return emptyList()
        val picks = ArrayList<String>()
        for (len in 2..chunk.length) {
            picks.add(chunk.substring(chunk.length - len))
        }
        return picks
    }

    private fun isPunctuationSeparator(ch: Char): Boolean {
        val type = Character.getType(ch)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            ch == '\n' || ch == '\r' || ch == '\t'
    }

    private fun switchMode(newMode: InputMode) {
        writingPad.cancelPendingStrokes()
        val outcome = controller.setMode(newMode)
        if (newMode == InputMode.SYMBOL) {
            symbolKeyboardView.setPreferredTabForMode(controller.prevNonSymbolMode.isChineseMode())
        } else {
            ImePrefs.setLastMode(this, newMode)
        }
        applyOutcome(outcome)
    }

    private fun applyOutcome(outcome: ImeActionOutcome) {
        if (addWordMode) {
            if (outcome.deleteLastChar && addWordBuffer.isNotEmpty()) {
                addWordBuffer.deleteCharAt(addWordBuffer.length - 1)
            }
            if (!outcome.commitText.isNullOrEmpty()) {
                val filtered = outcome.commitText.filter { !it.isWhitespace() }
                if (filtered.isNotEmpty()) {
                    val remaining = PhraseLexicon.MAX_MANUAL_LEN - addWordBuffer.length
                    if (remaining > 0) {
                        addWordBuffer.append(filtered.take(remaining))
                    }
                }
            }
            if (outcome.sendEnterKey && addWordBuffer.length in 2..PhraseLexicon.MAX_MANUAL_LEN) {
                confirmAddWordBuffer()
                return
            }
            refreshUi(outcome)
            return
        }

        val ic = currentInputConnection
        if (ic != null) {
            if (outcome.deleteLastChar) {
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    // Delete entire highlighted selection
                    ic.commitText("", 1)
                } else if (outcome.commitText.isNullOrEmpty()) {
                    // Pure backspace: send KEYCODE_DEL so Android editors handle emoji/surrogates/cursor cleanly
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                } else {
                    // Disambiguation replacement (delete 1 char before committing replacement)
                    ic.deleteSurroundingText(1, 0)
                }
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
        val isBopomofoKeyboard = m == InputMode.BOPOMOFO && !controller.punctShift
        padWrapper.visibility = if (isSymbol || isBopomofoKeyboard) View.GONE else View.VISIBLE
        bopomofoKeyboardView.visibility = if (isBopomofoKeyboard) View.VISIBLE else View.GONE
        symbolKeyboardView.visibility = if (isSymbol) View.VISIBLE else View.GONE
        toneRail.visibility = View.GONE
        writingPad.multiStrokeMode = false
        if (isSymbol) symbolKeyboardView.refresh()

        for ((modeKey, btn) in modeButtons) {
            val active = modeKey == m
            btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#94A3B8"))
            btn.background = roundedBg(if (active) "#0284C7" else "#1F2630", if (active) "#38BDF8" else "#2E3745")
        }

        // Add-Word Bar & +詞 button state
        addWordBar.visibility = if (addWordMode) View.VISIBLE else View.GONE
        if (addWordMode) {
            val buf = addWordBuffer.toString()
            if (buf.isEmpty()) {
                addWordPreviewView.text = if (addWordQuickPicks.isNotEmpty()) {
                    "點下方快選詞，或直接手寫新詞 (2–8字)"
                } else {
                    "請手寫輸入新詞 (2–8字)，完成按「✓ 加入」"
                }
                addWordPreviewView.setTextColor(Color.parseColor("#94A3B8"))
            } else {
                addWordPreviewView.text = "「$buf」 (${buf.length}/${PhraseLexicon.MAX_MANUAL_LEN})"
                addWordPreviewView.setTextColor(Color.WHITE)
            }
            val canConfirm = buf.length in 2..PhraseLexicon.MAX_MANUAL_LEN
            addWordConfirmBtn.isEnabled = canConfirm
            addWordConfirmBtn.alpha = if (canConfirm) 1f else 0.45f
            addWordBtn.text = "退出"
            addWordBtn.setTextColor(Color.WHITE)
            addWordBtn.background = roundedBg("#059669", "#34D399")
        } else {
            addWordBtn.text = "+詞"
            addWordBtn.setTextColor(Color.parseColor("#34D399"))
            addWordBtn.background = roundedBg("#162421", "#2D6A57")
        }

        writingPad.hudModeText = when (m) {
            InputMode.ENGLISH -> "英文 Graffiti 1"
            InputMode.NUMBER -> "數字 Graffiti 1"
            InputMode.BOSHIAMY -> {
                val suffix = if (controller.boshiamyEngine.continuousMode) "連續輸入" else "單字模式"
                "嘸蝦米 (${controller.boshiamyEngine.tableName} • $suffix)"
            }
            InputMode.BOPOMOFO -> if (controller.unistrokeOnlyBopomofo) "注音手寫（極速單筆）" else "注音手寫（多筆＋連寫）"
            InputMode.PINYIN -> "漢語拼音（Graffiti 連續輸入）"
            InputMode.SYMBOL -> "符號表"
        }

        writingPad.watermarkText = when (m) {
            InputMode.ENGLISH -> "全寬單區手寫 • →空白 ←退格 ↙換行 ↑Shift .符號"
            InputMode.NUMBER -> "數字 0–9 • Graffiti 4(L形) 5(左下彎) • →空白 ←退格"
            InputMode.BOSHIAMY -> if (controller.boshiamyEngine.continuousMode) {
                "連續手寫字根 a–z（自動斷詞）• →送出首選 • .全形符號"
            } else {
                "手寫字根 a–z • →送出第一字 • v 選第二字 • .全形符號"
            }
            InputMode.BOPOMOFO -> "手寫注音 ㄅ–ㄦ • →一聲/送出 ↗ˊ Vˇ ↘ˋ 點˙"
            InputMode.PINYIN -> "手寫拼音 a–z（ü用v）• 自動斷詞 • →送出首選 • .全形符號"
            InputMode.SYMBOL -> ""
        }

        val stateHints = ArrayList<String>()
        if (addWordMode) {
            stateHints.add("✚ 加詞模式中")
        }
        if (m == InputMode.ENGLISH) {
            if (controller.shiftState == 1) stateHints.add("⇧ 大寫 (單次)")
            if (controller.shiftState == 2) stateHints.add("⇪ CAPS 鎖定")
        }
        if (controller.punctShift) {
            val punctDesc = if (m.isChineseMode()) {
                "。全形符號模式（寫符號或再點一次輸出 。）"
            } else {
                ". 符號模式（寫符號或再點一次輸出 .）"
            }
            stateHints.add(punctDesc)
        }
        writingPad.hudStateText = stateHints.joinToString(" • ")

        shiftBtn.shiftState = controller.shiftState
        shiftBtn.background = roundedBg(
            if (controller.shiftState > 0) "#163A59" else "#1F2630",
            if (controller.shiftState > 0) "#38BDF8" else "#2E3745"
        )
        punctBtn.iconType = if (m.isChineseMode()) ActionKeyView.IconType.PUNCT_ZH else ActionKeyView.IconType.PUNCT_EN
        punctBtn.background = roundedBg(
            if (controller.punctShift) "#163A59" else "#1F2630",
            if (controller.punctShift) "#38BDF8" else "#2E3745"
        )

        // Composing text (own thin row above candidates so long codes don't crowd the list)
        if (outcome.composingText.isNotEmpty()) {
            composingView.text = outcome.composingText
            composingRow.visibility = View.VISIBLE
            composingScroll.post { composingScroll.fullScroll(View.FOCUS_RIGHT) }
        } else {
            composingRow.visibility = View.GONE
        }

        // Candidate strip (normal candidates, OR add-word quick picks, OR brief confirmation banner)
        candidateContainer.removeAllViews()
        if (outcome.candidates.isNotEmpty()) {
            for ((idx, item) in outcome.candidates.withIndex()) {
                val (bgHex, borderHex, textHex) = when {
                    idx == 0 -> Triple("#163A59", "#38BDF8", "#FFFFFF")
                    item.kind == BoshiamyCandidateKind.FULL_PHRASE -> Triple("#0F2D33", "#2DD4BF", "#CCFBF1")
                    item.kind == BoshiamyCandidateKind.PARTIAL -> Triple("#232018", "#B45309", "#FDE68A")
                    item.kind == BoshiamyCandidateKind.PREFIX -> Triple("#191F27", "#2E3745", "#94A3B8")
                    else -> Triple("#1F2630", "#2E3745", "#FFFFFF")
                }
                val labelText = if (item.sub.isNotEmpty()) "${item.text}${item.sub}" else item.text
                val btn = Button(this).apply {
                    text = labelText
                    textSize = 15f
                    isAllCaps = false
                    setTextColor(Color.parseColor(textHex))
                    background = roundedBg(bgHex, borderHex)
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
        } else if (addWordMode && addWordBuffer.isEmpty() && addWordQuickPicks.isNotEmpty()) {
            for (phrase in addWordQuickPicks) {
                val btn = Button(this).apply {
                    text = "+$phrase"
                    textSize = 14f
                    isAllCaps = false
                    setTextColor(Color.parseColor("#A7F3D0"))
                    background = roundedBg("#0F2D25", "#34D399")
                    minimumWidth = 0
                    minWidth = dp(44)
                    minimumHeight = 0
                    minHeight = dp(32)
                    setPadding(dp(10), dp(2), dp(10), dp(2))
                    setOnClickListener {
                        exitAddWordMode(refresh = false)
                        saveManualPhrase(phrase)
                    }
                }
                candidateContainer.addView(btn, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(34)
                ).apply { marginEnd = dp(5) })
            }
        } else if (!addWordStatusBanner.isNullOrEmpty()) {
            val banner = TextView(this).apply {
                text = addWordStatusBanner
                textSize = 13.5f
                setTextColor(Color.parseColor("#6EE7B7"))
                background = roundedBg("#0F2D25", "#34D399")
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }
            candidateContainer.addView(banner, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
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
