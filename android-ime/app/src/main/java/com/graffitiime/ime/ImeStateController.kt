package com.graffitiime.ime

import com.graffitiime.engine.*

enum class InputMode(val shortLabel: String, val displayName: String) {
    ENGLISH("英", "英文 Graffiti"),
    NUMBER("數", "數字 Graffiti"),
    BOSHIAMY("蝦", "嘸蝦米"),
    BOPOMOFO("注", "注音鍵盤"),
    PINYIN("拼", "漢語拼音"),
    SYMBOL("符", "符號表");

    fun isChineseMode(): Boolean =
        this == BOSHIAMY || this == BOPOMOFO || this == PINYIN
}

data class CandidateItem(
    val text: String,
    val sub: String = "",
    val index: Int,
    val kind: BoshiamyCandidateKind = BoshiamyCandidateKind.EXACT
)

data class ImeActionOutcome(
    val commitText: String? = null,
    val deleteLastChar: Boolean = false,
    val sendEnterKey: Boolean = false,
    val composingText: String = "",
    val candidates: List<CandidateItem> = emptyList(),
    val disambigChips: List<String> = emptyList(),
    val recognizedLabel: String = ""
)

/**
 * Pure Kotlin IME state machine (UI-independent, fully unit-testable on JVM).
 */
class ImeStateController(
    val graffitiRecognizer: GraffitiRecognizer,
    val bopomofoRecognizer: BopomofoRecognizer,
    val boshiamyEngine: BoshiamyEngine,
    val bopomofoComposer: BopomofoComposer,
    val pinyinComposer: PinyinComposer? = null
) {
    var mode: InputMode = InputMode.ENGLISH
        private set
    var prevNonSymbolMode: InputMode = InputMode.ENGLISH
        private set
    var shiftState: Int = 0 // 0=off, 1=once, 2=caps
        private set
    var punctShift: Boolean = false
        private set
    var symbolLock: Boolean = false
    var unistrokeOnlyBopomofo: Boolean = false

    private var chineseQuoteOpen: Boolean = false
    private var lastDisambigCandidates: MutableList<String> = mutableListOf()
    private var lastStrokeMode: InputMode? = null

    fun hasComposingBuffer(): Boolean = when (mode) {
        InputMode.BOSHIAMY -> boshiamyEngine.buffer.isNotEmpty()
        InputMode.BOPOMOFO -> bopomofoComposer.hasBuffer()
        InputMode.PINYIN -> pinyinComposer?.hasBuffer() == true
        else -> false
    }

    fun setMode(newMode: InputMode): ImeActionOutcome {
        if (newMode != InputMode.SYMBOL) {
            prevNonSymbolMode = newMode
        }
        mode = newMode
        punctShift = false
        lastDisambigCandidates.clear()
        return buildOutcome()
    }

    fun togglePunctShift(): ImeActionOutcome {
        punctShift = !punctShift
        return buildOutcome()
    }

    fun cycleShift(): ImeActionOutcome {
        shiftState = (shiftState + 1) % 3
        return buildOutcome()
    }

    private fun mapPunctuationForCurrentMode(rawPunct: String): String {
        if (!mode.isChineseMode()) return rawPunct
        return when (rawPunct) {
            "." -> "。"
            "," -> "，"
            "?" -> "？"
            "!" -> "！"
            ":" -> "："
            ";" -> "；"
            "(" -> "（"
            ")" -> "）"
            "/" -> "、"
            "'" -> "’"
            "\"" -> {
                chineseQuoteOpen = !chineseQuoteOpen
                if (chineseQuoteOpen) "「" else "」"
            }
            "-" -> "、"
            "\\" -> "＼"
            "@" -> "＠"
            "$" -> "＄"
            "+" -> "＋"
            "=" -> "＝"
            "*" -> "＊"
            else -> rawPunct
        }
    }

    fun handleGraffitiStroke(rawPoints: List<Pt>): ImeActionOutcome {
        val effectiveMode = if (punctShift) {
            GraffitiMode.PUNCTUATION
        } else {
            when (mode) {
                InputMode.NUMBER -> GraffitiMode.NUMBER
                InputMode.BOSHIAMY -> GraffitiMode.BOSHIAMY
                InputMode.PINYIN -> GraffitiMode.PINYIN
                else -> GraffitiMode.ENGLISH
            }
        }

        val res = graffitiRecognizer.recognize(rawPoints, effectiveMode) ?: return buildOutcome()

        if (res.type == ResultType.TAP && res.label == "PUNCT") {
            punctShift = true
            return buildOutcome(recognizedLabel = if (mode.isChineseMode()) "。" else ".")
        }

        val wasPunct = punctShift
        if (wasPunct) punctShift = false

        if (res.type == ResultType.COMMAND) {
            return handleCommand(res.label).copy(recognizedLabel = res.label)
        }

        if (wasPunct) {
            val flushed = flushPendingBuffers()
            lastDisambigCandidates.clear()
            val mapped = mapPunctuationForCurrentMode(res.label)
            return buildOutcome(commitText = (flushed ?: "") + mapped, recognizedLabel = mapped)
        }

        return when (mode) {
            InputMode.BOSHIAMY -> {
                val committed = boshiamyEngine.appendChar(res.label)
                lastStrokeMode = InputMode.BOSHIAMY
                lastDisambigCandidates = if (committed != null) {
                    mutableListOf()
                } else {
                    res.topCandidates.take(3).map { it.label.lowercase() }.toMutableList()
                }
                buildOutcome(commitText = committed, recognizedLabel = res.label.lowercase())
            }
            InputMode.PINYIN -> {
                val py = pinyinComposer
                if (py != null) {
                    py.appendChar(res.label)
                    lastStrokeMode = InputMode.PINYIN
                    lastDisambigCandidates = res.topCandidates.take(3).map { it.label.lowercase() }.toMutableList()
                    buildOutcome(recognizedLabel = res.label.lowercase())
                } else {
                    buildOutcome()
                }
            }
            InputMode.ENGLISH -> {
                val upper = shiftState > 0
                val ch = if (upper) res.label.uppercase() else res.label.lowercase()
                if (shiftState == 1) shiftState = 0
                lastStrokeMode = InputMode.ENGLISH
                lastDisambigCandidates = res.topCandidates.take(3)
                    .map { if (upper) it.label.uppercase() else it.label.lowercase() }
                    .toMutableList()
                buildOutcome(commitText = ch, recognizedLabel = ch)
            }
            InputMode.NUMBER -> {
                lastStrokeMode = InputMode.NUMBER
                lastDisambigCandidates = res.topCandidates.take(3).map { it.label }.toMutableList()
                buildOutcome(commitText = res.label, recognizedLabel = res.label)
            }
            else -> buildOutcome()
        }
    }

    fun detectImmediateBopomofoCommand(rawStroke: List<Pt>): RecognitionResult? {
        val ctx = BopomofoRecognizer.Context(
            expectedNextSet = bopomofoComposer.getValidNextSymbols(),
            hasSyllable = bopomofoComposer.hasCurrentSyllable(),
            unistrokeOnly = unistrokeOnlyBopomofo
        )
        return bopomofoRecognizer.detectImmediateCommand(rawStroke, ctx)
    }

    fun handleBopomofoStrokes(rawStrokes: List<List<Pt>>): ImeActionOutcome {
        val ctx = BopomofoRecognizer.Context(
            expectedNextSet = bopomofoComposer.getValidNextSymbols(),
            hasSyllable = bopomofoComposer.hasCurrentSyllable(),
            unistrokeOnly = unistrokeOnlyBopomofo
        )
        val res = bopomofoRecognizer.recognize(rawStrokes, ctx) ?: return buildOutcome()
        if (res.type == ResultType.COMMAND) {
            return handleCommand(res.label).copy(recognizedLabel = res.label)
        }
        bopomofoComposer.addSymbol(res.label)
        lastStrokeMode = InputMode.BOPOMOFO
        lastDisambigCandidates = res.topCandidates
            .filter { it.label != "SPACE" }
            .take(3)
            .map { it.label }
            .toMutableList()
        return buildOutcome(recognizedLabel = res.label)
    }

    fun handleBopomofoKey(symbol: String): ImeActionOutcome {
        bopomofoComposer.addSymbol(symbol)
        lastStrokeMode = InputMode.BOPOMOFO
        lastDisambigCandidates.clear()
        return buildOutcome(recognizedLabel = symbol)
    }

    fun handleToneButton(tone: String): ImeActionOutcome {
        if (tone == "SPACE") return handleCommand("SPACE")
        bopomofoComposer.addSymbol(tone)
        lastDisambigCandidates.clear()
        return buildOutcome(recognizedLabel = tone)
    }

    fun handleSymbolPick(symbol: String): ImeActionOutcome {
        val flushed = flushPendingBuffers()
        val commit = (flushed ?: "") + symbol
        if (!symbolLock) {
            mode = prevNonSymbolMode
        }
        lastDisambigCandidates.clear()
        return buildOutcome(commitText = commit, recognizedLabel = symbol)
    }

    fun pickCandidate(index: Int): ImeActionOutcome {
        val committed = when (mode) {
            InputMode.BOSHIAMY -> boshiamyEngine.commitCandidate(index)
            InputMode.BOPOMOFO -> bopomofoComposer.commitCandidate(index)
            InputMode.PINYIN -> pinyinComposer?.commitCandidate(index)
            else -> null
        }
        lastDisambigCandidates.clear()
        return buildOutcome(commitText = committed)
    }

    fun swapDisambiguation(pickedIndex: Int): ImeActionOutcome {
        if (pickedIndex !in 1 until lastDisambigCandidates.size) return buildOutcome()
        val newLabel = lastDisambigCandidates.removeAt(pickedIndex)
        lastDisambigCandidates.add(0, newLabel)

        return when (lastStrokeMode) {
            InputMode.BOPOMOFO -> {
                bopomofoComposer.replaceLastSymbol(newLabel)
                buildOutcome(recognizedLabel = newLabel)
            }
            InputMode.BOSHIAMY -> {
                boshiamyEngine.backspace()
                val committed = boshiamyEngine.appendChar(newLabel)
                buildOutcome(commitText = committed, recognizedLabel = newLabel)
            }
            InputMode.PINYIN -> {
                pinyinComposer?.replaceLastChar(newLabel)
                buildOutcome(recognizedLabel = newLabel)
            }
            InputMode.ENGLISH, InputMode.NUMBER -> {
                buildOutcome(commitText = newLabel, deleteLastChar = true, recognizedLabel = newLabel)
            }
            else -> buildOutcome()
        }
    }

    fun handleCommand(cmd: String): ImeActionOutcome {
        return when (cmd) {
            "BACKSPACE" -> {
                if (mode == InputMode.BOSHIAMY && boshiamyEngine.backspace()) {
                    lastDisambigCandidates.clear()
                    buildOutcome()
                } else if (mode == InputMode.BOPOMOFO && bopomofoComposer.backspace()) {
                    lastDisambigCandidates.clear()
                    buildOutcome()
                } else if (mode == InputMode.PINYIN && pinyinComposer?.backspace() == true) {
                    lastDisambigCandidates.clear()
                    buildOutcome()
                } else {
                    lastDisambigCandidates.clear()
                    buildOutcome(deleteLastChar = true)
                }
            }
            "SPACE" -> {
                if (mode == InputMode.BOSHIAMY && boshiamyEngine.buffer.isNotEmpty()) {
                    val committed = boshiamyEngine.commitTop()
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = committed)
                } else if (mode == InputMode.BOPOMOFO && bopomofoComposer.hasBuffer()) {
                    val sp = bopomofoComposer.handleSpace()
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = sp.committed)
                } else if (mode == InputMode.PINYIN && pinyinComposer?.hasBuffer() == true) {
                    val committed = pinyinComposer.commitTop()
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = committed)
                } else {
                    buildOutcome(commitText = " ")
                }
            }
            "RETURN" -> {
                if (mode == InputMode.BOSHIAMY && boshiamyEngine.buffer.isNotEmpty()) {
                    val raw = boshiamyEngine.buffer
                    boshiamyEngine.clear()
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = raw)
                } else if (mode == InputMode.BOPOMOFO && bopomofoComposer.hasBuffer()) {
                    val cands = bopomofoComposer.getCandidates()
                    val text = if (cands.isNotEmpty()) bopomofoComposer.commitCandidate(0) else {
                        val s = bopomofoComposer.displayString()
                        bopomofoComposer.clear()
                        s
                    }
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = text)
                } else if (mode == InputMode.PINYIN && pinyinComposer?.hasBuffer() == true) {
                    val raw = pinyinComposer.commitRaw()
                    lastDisambigCandidates.clear()
                    buildOutcome(commitText = raw)
                } else {
                    buildOutcome(sendEnterKey = true)
                }
            }
            "SHIFT" -> cycleShift()
            else -> buildOutcome()
        }
    }

    private fun flushPendingBuffers(): String? {
        return when (mode) {
            InputMode.BOSHIAMY -> if (boshiamyEngine.buffer.isNotEmpty()) boshiamyEngine.commitTop() else null
            InputMode.BOPOMOFO -> if (bopomofoComposer.hasBuffer()) {
                val t = bopomofoComposer.commitCandidate(0)
                bopomofoComposer.clear()
                t
            } else null
            InputMode.PINYIN -> if (pinyinComposer?.hasBuffer() == true) {
                val t = pinyinComposer.commitTop()
                pinyinComposer.clear()
                t
            } else null
            else -> null
        }
    }

    fun resetComposing() {
        boshiamyEngine.clear()
        bopomofoComposer.clear()
        pinyinComposer?.clear()
        lastDisambigCandidates.clear()
        punctShift = false
    }

    private fun buildOutcome(
        commitText: String? = null,
        deleteLastChar: Boolean = false,
        sendEnterKey: Boolean = false,
        recognizedLabel: String = ""
    ): ImeActionOutcome {
        val composing = when (mode) {
            InputMode.BOSHIAMY -> boshiamyEngine.buffer
            InputMode.BOPOMOFO -> bopomofoComposer.displayString()
            InputMode.PINYIN -> pinyinComposer?.displayString().orEmpty()
            else -> ""
        }
        val candidates = when (mode) {
            InputMode.BOSHIAMY -> boshiamyEngine.getCandidates().mapIndexed { idx, c ->
                CandidateItem(
                    text = c.text,
                    sub = if (c.exact) "" else c.code.removePrefix(boshiamyEngine.buffer),
                    index = idx,
                    kind = c.kind
                )
            }
            InputMode.BOPOMOFO -> bopomofoComposer.getCandidates().mapIndexed { idx, c ->
                CandidateItem(text = c.text, sub = c.previewTone, index = idx)
            }
            InputMode.PINYIN -> pinyinComposer?.getCandidates().orEmpty().mapIndexed { idx, c ->
                CandidateItem(text = c.text, sub = c.previewPinyin, index = idx)
            }
            else -> emptyList()
        }
        return ImeActionOutcome(
            commitText = commitText,
            deleteLastChar = deleteLastChar,
            sendEnterKey = sendEnterKey,
            composingText = composing,
            candidates = candidates,
            disambigChips = if (lastDisambigCandidates.size > 1) lastDisambigCandidates.toList() else emptyList(),
            recognizedLabel = recognizedLabel
        )
    }
}
