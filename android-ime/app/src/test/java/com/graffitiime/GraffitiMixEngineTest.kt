package com.graffitiime

import com.graffitiime.engine.*
import com.graffitiime.ime.ImeStateController
import com.graffitiime.ime.InputMode
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Random

class GraffitiMixEngineTest {

    private lateinit var assetsDir: File
    private lateinit var graffitiJson: String
    private lateinit var bopomofoJson: String
    private lateinit var dictJson: String
    private lateinit var demoCin: String

    private lateinit var graffitiRec: GraffitiRecognizer
    private lateinit var bopomofoRec: BopomofoRecognizer
    private lateinit var bopomofoComposer: BopomofoComposer
    private lateinit var boshiamyEngine: BoshiamyEngine

    @Before
    fun setUp() {
        assetsDir = listOf(
            File("src/main/assets"),
            File("app/src/main/assets")
        ).first { it.exists() }

        graffitiJson = File(assetsDir, "graffiti_templates.json").readText()
        bopomofoJson = File(assetsDir, "bopomofo_templates.json").readText()
        dictJson = File(assetsDir, "bopomofo_dict.json").readText()
        demoCin = File(assetsDir, "boshiamy_demo.cin").readText()

        graffitiRec = GraffitiRecognizer(graffitiJson)
        bopomofoRec = BopomofoRecognizer(bopomofoJson)
        bopomofoComposer = BopomofoComposer(dictJson)
        boshiamyEngine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(demoCin)))
    }

    private fun jitter(pts: List<Pt>, rng: Random, scale: Double = 2.0, noise: Double = 2.2): List<Pt> {
        return pts.map { p ->
            Pt(
                p.x * scale + 45.0 + (rng.nextDouble() - 0.5) * noise * 2.0,
                p.y * scale + 35.0 + (rng.nextDouble() - 0.5) * noise * 2.0
            )
        }
    }

    @Test
    fun testGraffitiLettersAtoZWithJitter() {
        val rng = Random(42L)
        var correct = 0
        var total = 0
        val failures = mutableListOf<String>()

        for (entry in graffitiRec.letterGuides) {
            for (trial in 0 until 3) {
                val res = graffitiRec.recognize(jitter(entry.primaryStroke, rng, 1.8 + trial * 0.2, 2.3), GraffitiMode.ENGLISH)
                total++
                if (res?.label == entry.label) {
                    correct++
                } else {
                    failures.add("${entry.label}->${res?.label}")
                }
            }
        }
        val acc = correct.toDouble() / total
        assertTrue("Expected >= 96% letter accuracy, got ${acc * 100}%: $failures", acc >= 0.96)
    }

    @Test
    fun testGraffitiDigits0to9WithJitter() {
        val rng = Random(99L)
        val failures = mutableListOf<String>()

        for (entry in graffitiRec.numberGuides) {
            for (trial in 0 until 3) {
                val res = graffitiRec.recognize(jitter(entry.primaryStroke, rng, 2.0, 2.0), GraffitiMode.NUMBER)
                if (res?.label != entry.label) {
                    failures.add("${entry.label}->${res?.label}")
                }
            }
        }
        assertTrue("Digit failures: $failures", failures.isEmpty())
    }

    @Test
    fun testGraffitiCommandsAndPunctuation() {
        assertEquals("SPACE", graffitiRec.recognize(listOf(Pt(40.0, 100.0), Pt(180.0, 102.0)), GraffitiMode.ENGLISH)?.label)
        assertEquals("BACKSPACE", graffitiRec.recognize(listOf(Pt(180.0, 100.0), Pt(40.0, 98.0)), GraffitiMode.ENGLISH)?.label)
        assertEquals("SHIFT", graffitiRec.recognize(listOf(Pt(100.0, 180.0), Pt(102.0, 40.0)), GraffitiMode.ENGLISH)?.label)
        assertEquals("RETURN", graffitiRec.recognize(listOf(Pt(160.0, 40.0), Pt(60.0, 140.0)), GraffitiMode.ENGLISH)?.label)
        assertEquals("PUNCT", graffitiRec.recognize(listOf(Pt(100.0, 100.0), Pt(102.0, 101.0)), GraffitiMode.ENGLISH)?.label)
        assertEquals(".", graffitiRec.recognize(listOf(Pt(100.0, 100.0), Pt(101.0, 101.0)), GraffitiMode.PUNCTUATION)?.label)
        assertEquals("-", graffitiRec.recognize(listOf(Pt(40.0, 100.0), Pt(180.0, 100.0)), GraffitiMode.PUNCTUATION)?.label)
        assertEquals("!", graffitiRec.recognize(listOf(Pt(100.0, 30.0), Pt(100.0, 170.0)), GraffitiMode.PUNCTUATION)?.label)
        assertEquals("/", graffitiRec.recognize(listOf(Pt(40.0, 160.0), Pt(160.0, 40.0)), GraffitiMode.PUNCTUATION)?.label)
        assertEquals("\\", graffitiRec.recognize(listOf(Pt(40.0, 40.0), Pt(160.0, 160.0)), GraffitiMode.PUNCTUATION)?.label)
    }

    @Test
    fun testBopomofoHybridMultistrokeAndUnistroke() {
        val rng = Random(777L)
        var multiCorrect = 0
        var multiTotal = 0
        val multiFailures = mutableListOf<String>()

        var uniCorrect = 0
        var uniTotal = 0
        val uniFailures = mutableListOf<String>()

        for (g in bopomofoRec.guides) {
            if (g.label == "˙") {
                val tapRes = bopomofoRec.recognize(listOf(listOf(Pt(80.0, 80.0), Pt(81.0, 81.0))), BopomofoRecognizer.Context(hasSyllable = true))
                assertEquals("˙", tapRes?.label)
                continue
            }
            val isTone = g.category == "tone"

            val mStrokes = g.multiStrokes.map { jitter(it, rng, 1.8, 1.7) }
            val mRes = bopomofoRec.recognize(mStrokes, BopomofoRecognizer.Context(hasSyllable = isTone))
            multiTotal++
            if (mRes?.label == g.label) multiCorrect++ else multiFailures.add("${g.label}->${mRes?.label}")

            val uStroke = jitter(g.uniStroke, rng, 1.8, 1.7)
            val uRes = bopomofoRec.recognize(listOf(uStroke), BopomofoRecognizer.Context(hasSyllable = isTone, unistrokeOnly = true))
            uniTotal++
            if (uRes?.label == g.label) uniCorrect++ else uniFailures.add("${g.label}->${uRes?.label}")
        }

        val multiAcc = multiCorrect.toDouble() / multiTotal
        val uniAcc = uniCorrect.toDouble() / uniTotal
        assertTrue("Multistroke accuracy ${multiAcc * 100}% < 92%: $multiFailures", multiAcc >= 0.92)
        assertTrue("Unistroke accuracy ${uniAcc * 100}% < 90%: $uniFailures", uniAcc >= 0.90)
    }

    @Test
    fun testCinParserAndBoshiamyLookup() {
        val parsed = CinParser.parse(demoCin)
        assertTrue("Expected >= 150 entries", parsed.entryCount >= 150)

        assertNull(boshiamyEngine.appendChar("c"))
        assertNull(boshiamyEngine.appendChar("a"))
        assertNull(boshiamyEngine.appendChar("o"))
        val cands = boshiamyEngine.getCandidates()
        assertEquals("早", cands[0].text)
        assertEquals("草", cands[1].text)

        // 'v' selects 2nd candidate ('草')
        assertEquals("草", boshiamyEngine.appendChar("v"))
        assertEquals("", boshiamyEngine.buffer)
    }

    @Test
    fun testBopomofoComposerPhrases() {
        bopomofoComposer.addSymbol("ㄋ")
        val next = bopomofoComposer.getValidNextSymbols()
        assertTrue(next.contains("ㄧ"))
        assertFalse(next.contains("ㄆ"))

        bopomofoComposer.addSymbol("ㄧ")
        bopomofoComposer.addSymbol("ˇ")
        bopomofoComposer.addSymbol("ㄏ")
        bopomofoComposer.addSymbol("ㄠ")
        bopomofoComposer.addSymbol("ˇ")

        val cands = bopomofoComposer.getCandidates()
        assertEquals("你好", cands[0].text)
        assertEquals("你好", bopomofoComposer.commitCandidate(0))
        assertFalse(bopomofoComposer.hasBuffer())
    }

    @Test
    fun testImeStateControllerEndToEnd() {
        val ctrl = ImeStateController(graffitiRec, bopomofoRec, boshiamyEngine, bopomofoComposer)

        // 1. English mode + Shift once
        ctrl.cycleShift()
        val lStroke = graffitiRec.letterGuides.first { it.label == "L" }.primaryStroke.map { Pt(it.x * 2, it.y * 2) }
        val r1 = ctrl.handleGraffitiStroke(lStroke)
        assertEquals("L", r1.commitText)
        assertEquals(0, ctrl.shiftState) // Single-shot shift resets

        // 2. Tap -> Punctuation Shift -> '!' auto-resets punctShift
        ctrl.handleGraffitiStroke(listOf(Pt(50.0, 50.0), Pt(51.0, 51.0)))
        assertTrue(ctrl.punctShift)
        val rPunct = ctrl.handleGraffitiStroke(listOf(Pt(100.0, 20.0), Pt(100.0, 180.0)))
        assertEquals("!", rPunct.commitText)
        assertFalse(ctrl.punctShift)

        // 3. Symbol pick returns to previous mode when unlocked
        ctrl.setMode(InputMode.BOSHIAMY)
        ctrl.setMode(InputMode.SYMBOL)
        val rSym = ctrl.handleSymbolPick("，")
        assertEquals("，", rSym.commitText)
        assertEquals(InputMode.BOSHIAMY, ctrl.mode)

        // 4. Boshiamy mode via Graffiti strokes + Space commit
        val cStroke = graffitiRec.letterGuides.first { it.label == "C" }.primaryStroke.map { Pt(it.x * 2, it.y * 2) }
        val rC = ctrl.handleGraffitiStroke(cStroke)
        assertEquals("c", rC.composingText)
        assertTrue(rC.candidates.isNotEmpty())
        val rCommit = ctrl.handleCommand("SPACE")
        assertEquals("匕", rCommit.commitText)
    }

    private fun arcPoints(cx: Double, cy: Double, rx: Double, ry: Double, startDeg: Double, endDeg: Double, steps: Int = 26): List<Pt> {
        return (0..steps).map { i ->
            val rad = Math.toRadians(startDeg + (endDeg - startDeg) * i / steps)
            Pt(cx + rx * kotlin.math.cos(rad), cy + ry * kotlin.math.sin(rad))
        }
    }

    @Test
    fun testDisambiguateBvsDAndOvsP() {
        val rng = Random(2026L)

        // B & D across trials should not confuse each other
        val bGuide = graffitiRec.letterGuides.first { it.label == "B" }
        val dGuide = graffitiRec.letterGuides.first { it.label == "D" }
        val pGuide = graffitiRec.letterGuides.first { it.label == "P" }

        for (trial in 0 until 5) {
            val bRes = graffitiRec.recognize(jitter(bGuide.primaryStroke, rng, 2.0, 2.0), GraffitiMode.ENGLISH)
            assertEquals("B trial $trial misrecognized as ${bRes?.label}", "B", bRes?.label)

            val dRes = graffitiRec.recognize(jitter(dGuide.primaryStroke, rng, 2.0, 2.0), GraffitiMode.ENGLISH)
            assertEquals("D trial $trial misrecognized as ${dRes?.label}", "D", dRes?.label)

            val pRes = graffitiRec.recognize(jitter(pGuide.primaryStroke, rng, 2.0, 2.0), GraffitiMode.ENGLISH)
            assertEquals("P trial $trial misrecognized as ${pRes?.label}", "P", pRes?.label)
        }

        // O starting at 10, 12, and 2 o'clock both CCW and CW should all recognize as O (not P)
        val oAngles = listOf(
            -90.0 to -450.0,
            -90.0 to 270.0,
            -150.0 to -510.0,
            -150.0 to 210.0,
            -30.0 to -390.0,
            -30.0 to 330.0
        )
        for ((sDeg, eDeg) in oAngles) {
            val pts = arcPoints(120.0, 120.0, 68.0, 76.0, sDeg, eDeg)
            val res = graffitiRec.recognize(pts, GraffitiMode.ENGLISH)
            assertEquals("O ($sDeg->$eDeg) misrecognized as ${res?.label}", "O", res?.label)
        }

        // V vs Q disambiguation (both classic V and tailed V vs Q)
        val vGuide = graffitiRec.letterGuides.first { it.label == "V" }
        val qGuide = graffitiRec.letterGuides.first { it.label == "Q" }
        val tailedV = listOf(
            Pt(32.0, 28.0), Pt(60.0, 102.0), Pt(88.0, 176.0),
            Pt(114.0, 102.0), Pt(140.0, 28.0), Pt(184.0, 28.0)
        )
        for (trial in 0 until 5) {
            val vRes = graffitiRec.recognize(jitter(vGuide.primaryStroke, rng, 2.0, 2.0), GraffitiMode.ENGLISH)
            assertEquals("V trial $trial misrecognized as ${vRes?.label}", "V", vRes?.label)

            val qRes = graffitiRec.recognize(jitter(qGuide.primaryStroke, rng, 2.0, 2.0), GraffitiMode.ENGLISH)
            assertEquals("Q trial $trial misrecognized as ${qRes?.label}", "Q", qRes?.label)
        }
        assertEquals("V", graffitiRec.recognize(tailedV, GraffitiMode.ENGLISH)?.label)
    }

    @Test
    fun testChineseModesOutputFullWidthPunctuation() {
        val lexicon = PhraseLexicon(dictJson)
        val pinyin = PinyinComposer(dictJson, lexicon)
        val ctrl = ImeStateController(graffitiRec, bopomofoRec, boshiamyEngine, bopomofoComposer, pinyin)

        // English -> half-width
        ctrl.setMode(InputMode.ENGLISH)
        ctrl.togglePunctShift()
        assertEquals(".", ctrl.handleGraffitiStroke(listOf(Pt(80.0, 80.0), Pt(81.0, 81.0))).commitText)
        ctrl.togglePunctShift()
        assertEquals("!", ctrl.handleGraffitiStroke(listOf(Pt(100.0, 20.0), Pt(100.0, 180.0))).commitText)

        // Boshiamy / Bopomofo / Pinyin -> full-width
        for (zhMode in listOf(InputMode.BOSHIAMY, InputMode.BOPOMOFO, InputMode.PINYIN)) {
            ctrl.setMode(zhMode)
            ctrl.togglePunctShift()
            assertEquals("Mode $zhMode period", "。", ctrl.handleGraffitiStroke(listOf(Pt(80.0, 80.0), Pt(81.0, 81.0))).commitText)
            ctrl.togglePunctShift()
            assertEquals("Mode $zhMode exclaim", "！", ctrl.handleGraffitiStroke(listOf(Pt(100.0, 20.0), Pt(100.0, 180.0))).commitText)
            ctrl.togglePunctShift()
            assertEquals("Mode $zhMode comma", "，", ctrl.handleGraffitiStroke(listOf(Pt(140.0, 40.0), Pt(80.0, 160.0))).commitText)
            ctrl.togglePunctShift()
            assertEquals("Mode $zhMode slash dunhao", "、", ctrl.handleGraffitiStroke(listOf(Pt(40.0, 160.0), Pt(160.0, 40.0))).commitText)
            ctrl.togglePunctShift()
            assertEquals("Mode $zhMode dash dunhao", "、", ctrl.handleGraffitiStroke(listOf(Pt(40.0, 100.0), Pt(180.0, 100.0))).commitText)
        }
    }

    @Test
    fun testPinyinComposerContinuousAndSingle() {
        val lexicon = PhraseLexicon(dictJson)
        val py = PinyinComposer(dictJson, lexicon)

        for (c in "nihao") py.appendChar(c.toString())
        assertEquals("ni hao", py.displayString())
        assertEquals("你好", py.getCandidates().first().text)
        assertEquals("你好", py.commitTop())
        assertFalse(py.hasBuffer())

        for (c in "shurufa") py.appendChar(c.toString())
        assertEquals("shu ru fa", py.displayString())
        assertEquals("輸入法", py.getCandidates().first().text)
        py.clear()

        // ü -> v
        for (c in "nv") py.appendChar(c.toString())
        assertTrue(py.getCandidates().any { it.text == "女" })
        py.clear()

        for (c in "lv") py.appendChar(c.toString())
        assertTrue(py.getCandidates().any { it.text == "綠" || it.text == "旅" })
        py.clear()

        // Partial commit: pick "你" from "nihao" leaves "hao"
        for (c in "nihao") py.appendChar(c.toString())
        val niIdx = py.getCandidates().indexOfFirst { it.text == "你" }
        assertTrue("Expected '你' in candidates", niIdx >= 0)
        assertEquals("你", py.commitCandidate(niIdx))
        assertEquals("hao", py.buffer)
        assertEquals("hao", py.commitRaw())
        assertFalse(py.hasBuffer())
    }

    @Test
    fun testBoshiamyContinuousInputAndUserPhraseLearning() {
        val sampleCin = """
            %ename testliu
            %cname 測試連打表
            %chardef begin
            rfnc 夢
            tmh 想
            ci 中
            d 的
            cid 某
            caur 輸
            bp 入
            wyu 法
            ab 阿
            cd 貓
            f 四
            w 五
            v 要
            e 一
            i 後
            fw 爆
            fwv 匯
            eei 出
            %chardef end
        """.trimIndent()

        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(sampleCin)), lexicon).apply {
            continuousMode = true
        }

        // Strict lexicon mode (Option A): 夢想 is known, 中的 is NOT in dict, 輸入法 is known.
        // So user gets partial phrase 夢想 first, then 中, 的, then full phrase 輸入法.
        for (c in "rfnctmhcidcaurbpwyu") {
            assertNull(engine.appendChar(c.toString()))
        }
        val cands = engine.getCandidates()
        assertTrue("Expected candidates for continuous Boshiamy", cands.isNotEmpty())
        assertEquals("夢想", cands[0].text)
        assertEquals(BoshiamyCandidateKind.PARTIAL, cands[0].kind)
        assertEquals("夢想", engine.commitCandidate(0))
        assertEquals("cidcaurbpwyu", engine.buffer)
        assertEquals("中", engine.commitCandidate(engine.getCandidates().indexOfFirst { it.text == "中" }))
        assertEquals("dcaurbpwyu", engine.buffer)
        assertEquals("的", engine.commitCandidate(engine.getCandidates().indexOfFirst { it.text == "的" }))
        assertEquals("caurbpwyu", engine.buffer)
        assertEquals("輸入法", engine.commitTop())
        assertEquals("", engine.buffer)

        // Unknown 2-char combo fwveei (匯出 not in dict): picks 匯 first (NOT fragmented noise 四五要一一後),
        // then 出; ldChain learns 匯出 so next time it appears directly as FULL_PHRASE.
        for (c in "fwveei") engine.appendChar(c.toString())
        val exportCands = engine.getCandidates()
        assertEquals("匯", exportCands.first().text)
        assertEquals(BoshiamyCandidateKind.PARTIAL, exportCands.first().kind)
        assertFalse(
            "Fragmented noise should be filtered out",
            exportCands.any { it.text == "四五要一一後" }
        )
        assertEquals("匯", engine.commitCandidate(0))
        assertEquals("eei", engine.buffer)
        assertEquals("出", engine.commitTop())
        assertEquals("", engine.buffer)
        for (c in "fwveei") engine.appendChar(c.toString())
        assertEquals("匯出", engine.getCandidates().first().text)
        engine.clear()

        // User phrase learning promotes custom personal phrase
        lexicon.recordUsage("阿貓")
        lexicon.recordUsage("阿貓")
        for (c in "abcd") engine.appendChar(c.toString())
        assertEquals("阿貓", engine.getCandidates().first().text)
    }

    @Test
    fun testBopomofoAutoLearningAndManualPhraseAcrossEngines() {
        val lexicon = PhraseLexicon(dictJson)
        val committed = mutableListOf<String>()
        val bpmf = BopomofoComposer(dictJson, lexicon).apply {
            onPhraseCommitted = { committed.add(it) }
        }
        val py = PinyinComposer(dictJson, lexicon)

        // 1. Bopomofo auto-learning triggers callback & updates shared lexicon
        bpmf.addSymbol("ㄋ")
        bpmf.addSymbol("ㄧ")
        bpmf.addSymbol("ˇ")
        bpmf.addSymbol("ㄏ")
        bpmf.addSymbol("ㄠ")
        bpmf.addSymbol("ˇ")
        assertEquals("你好", bpmf.commitCandidate(0))
        assertEquals(listOf("你好"), committed)
        assertTrue(lexicon.getUserCount("你好") >= 1)

        // 2. Manual custom phrase not in built-in dict -> works in Bopomofo, Pinyin, and Boshiamy
        val customPhrase = "星際拉麵"
        assertTrue(lexicon.addManualPhrase(customPhrase))

        // Bopomofo (exact tones: ㄒㄧㄥ ㄐㄧˋ ㄌㄚ ㄇㄧㄢˋ)
        for (sym in listOf("ㄒ", "ㄧ", "ㄥ")) bpmf.addSymbol(sym)
        bpmf.handleSpace() // 1st tone
        for (sym in listOf("ㄐ", "ㄧ", "ˋ")) bpmf.addSymbol(sym)
        for (sym in listOf("ㄌ", "ㄚ")) bpmf.addSymbol(sym)
        bpmf.handleSpace() // 1st tone
        for (sym in listOf("ㄇ", "ㄧ", "ㄢ", "ˋ")) bpmf.addSymbol(sym)
        assertEquals(customPhrase, bpmf.getCandidates().first().text)
        bpmf.clear()

        // Pinyin (continuous toneless: xingjilamian)
        for (c in "xingjilamian") py.appendChar(c.toString())
        assertEquals(customPhrase, py.getCandidates().first().text)
        py.clear()
    }

    @Test
    fun testBoshiamySuppressesSingleRadicalNumeralCombos() {
        val numeralCin = """
            %ename testnum
            %cname 測試數字連打表
            %chardef begin
            e 一
            r 二
            s 三
            f 四
            w 五
            l 六
            c 七
            b 八
            k 九
            j 十
            see 紐
            rjj 萃
            fll 已
            h 時
            reh 蕭
            qi 起
            fn 分
            %chardef end
        """.trimIndent()

        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(numeralCin)), lexicon).apply {
            continuousMode = true
        }

        // see -> 紐 (NOT 三一一)
        for (c in "see") engine.appendChar(c.toString())
        val seeCands = engine.getCandidates()
        assertEquals("紐", seeCands.first().text)
        assertFalse("三一一 should not be a priority candidate", seeCands.any { it.text == "三一一" })
        engine.clear()

        // rjj -> 萃 (NOT 二十十)
        for (c in "rjj") engine.appendChar(c.toString())
        val rjjCands = engine.getCandidates()
        assertEquals("萃", rjjCands.first().text)
        assertFalse("二十十 should not be a priority candidate", rjjCands.any { it.text == "二十十" })
        engine.clear()

        // fll -> 已 (NOT 四六六)
        for (c in "fll") engine.appendChar(c.toString())
        val fllCands = engine.getCandidates()
        assertEquals("已", fllCands.first().text)
        assertFalse("四六六 should not be a priority candidate", fllCands.any { it.text == "四六六" })
        engine.clear()

        // reh -> 蕭 (NOT 二一時 even though 一時 is a dictionary phrase)
        for (c in "reh") engine.appendChar(c.toString())
        val rehCands = engine.getCandidates()
        assertEquals("蕭", rehCands.first().text)
        assertFalse("二一時 should not be a priority candidate", rehCands.any { it.text == "二一時" })
        engine.clear()

        // Normal single-numeral phrases like 一起 (e + qi) and 十分 (j + fn) still work
        for (c in "eqi") engine.appendChar(c.toString())
        assertEquals("一起", engine.getCandidates().first().text)
        engine.clear()

        for (c in "jfn") engine.appendChar(c.toString())
        assertEquals("十分", engine.getCandidates().first().text)
        engine.clear()
    }

    @Test
    fun testStylusRobustnessForSpaceHAndC() {
        // 1. Wobbly / end-hooked horizontal swipes should stay SPACE / BACKSPACE (not 'M')
        val spaceHook = listOf(
            Pt(20.0, 100.0), Pt(50.0, 98.0), Pt(80.0, 99.0),
            Pt(110.0, 100.0), Pt(140.0, 99.0), Pt(160.0, 102.0), Pt(150.0, 125.0)
        )
        val spaceWobble = listOf(
            Pt(20.0, 100.0), Pt(30.0, 85.0), Pt(80.0, 100.0), Pt(130.0, 85.0), Pt(140.0, 100.0)
        )
        assertEquals("SPACE", graffitiRec.recognize(spaceHook, GraffitiMode.ENGLISH)?.label)
        assertEquals("SPACE", graffitiRec.recognize(spaceWobble, GraffitiMode.ENGLISH)?.label)

        val bsHook = spaceHook.map { Pt(200.0 - it.x, it.y) }
        assertEquals("BACKSPACE", graffitiRec.recognize(bsHook, GraffitiMode.ENGLISH)?.label)

        // 2. Complete 'h' with a shorter, narrower right leg should recognize as H (not I)
        val hShort = listOf(
            Pt(30.0, 10.0), Pt(30.0, 40.0), Pt(30.0, 70.0), Pt(30.0, 90.0),
            Pt(30.0, 68.0), Pt(32.0, 54.0), Pt(42.0, 50.0), Pt(54.0, 53.0), Pt(56.0, 64.0)
        )
        assertEquals("H", graffitiRec.recognize(hShort, GraffitiMode.ENGLISH)?.label)

        // 3. Slightly curled / jittery 'c' without an inward bar should recognize as C (not G),
        //    while a real G with an inward bar still recognizes as G
        val cCurl = listOf(
            Pt(78.0, 24.0), Pt(62.0, 15.0), Pt(42.0, 15.0), Pt(26.0, 28.0),
            Pt(20.0, 48.0), Pt(24.0, 68.0), Pt(38.0, 82.0), Pt(58.0, 84.0),
            Pt(74.0, 76.0), Pt(82.0, 66.0), Pt(80.0, 58.0)
        )
        assertEquals("C", graffitiRec.recognize(cCurl, GraffitiMode.ENGLISH)?.label)

        val gGuide = graffitiRec.letterGuides.first { it.label == "G" }.primaryStroke
        assertEquals("G", graffitiRec.recognize(gGuide, GraffitiMode.ENGLISH)?.label)
    }

    @Test
    fun testShortLeftLegHAndVUTailSeparation() {
        // 1. Short left leg 'h' (left stem stops mid-way, arches up, right leg drops to bottom)
        val hShortLeft = listOf(
            Pt(24.0, 22.0), Pt(24.0, 42.0), Pt(24.0, 60.0),
            Pt(26.0, 48.0), Pt(36.0, 36.0), Pt(54.0, 34.0), Pt(72.0, 40.0),
            Pt(76.0, 62.0), Pt(76.0, 88.0)
        )
        assertEquals("H", graffitiRec.recognize(hShortLeft, GraffitiMode.ENGLISH)?.label)

        // Ensure L and N are not misclassified as H
        val lGuide = graffitiRec.letterGuides.first { it.label == "L" }.primaryStroke
        val nGuide = graffitiRec.letterGuides.first { it.label == "N" }.primaryStroke
        assertEquals("L", graffitiRec.recognize(lGuide, GraffitiMode.ENGLISH)?.label)
        assertEquals("N", graffitiRec.recognize(nGuide, GraffitiMode.ENGLISH)?.label)

        // 2. V (tail-only standard) vs U (no rightward horizontal tail)
        val vGuide = graffitiRec.letterGuides.first { it.label == "V" }.primaryStroke
        assertEquals("V", graffitiRec.recognize(vGuide, GraffitiMode.ENGLISH)?.label)

        val vHandTail = listOf(
            Pt(18.0, 18.0), Pt(30.0, 50.0), Pt(46.0, 84.0),
            Pt(60.0, 48.0), Pt(72.0, 18.0), Pt(92.0, 20.0)
        )
        assertEquals("V", graffitiRec.recognize(vHandTail, GraffitiMode.ENGLISH)?.label)

        val uGuide = graffitiRec.letterGuides.first { it.label == "U" }.primaryStroke
        assertEquals("U", graffitiRec.recognize(uGuide, GraffitiMode.ENGLISH)?.label)

        // Slightly pointy U without rightward tail should still be U, not V
        val uPointyNoTail = listOf(
            Pt(20.0, 16.0), Pt(28.0, 56.0), Pt(48.0, 86.0),
            Pt(70.0, 56.0), Pt(80.0, 16.0)
        )
        assertEquals("U", graffitiRec.recognize(uPointyNoTail, GraffitiMode.ENGLISH)?.label)
    }

    @Test
    fun testBoshiamyCandidateKindsAndLdChainLearning() {
        val cin = """
            %ename testld
            %cname 測試連打學習
            %chardef begin
            ab 甲
            cd 乙
            ef 丙
            abcd 丁
            %chardef end
        """.trimIndent()
        val lexicon = PhraseLexicon(dictJson)
        val committed = mutableListOf<String>()
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(cin)), lexicon).apply {
            continuousMode = true
            onPhraseCommitted = { committed.add(it) }
        }

        // Single exact code -> EXACT
        engine.appendChar("a")
        engine.appendChar("b")
        assertEquals(BoshiamyCandidateKind.EXACT, engine.getCandidates().first().kind)
        // Prefix candidate -> PREFIX
        assertTrue(engine.getCandidates().any { it.kind == BoshiamyCandidateKind.PREFIX && it.text == "丁" })

        // Continuous segmented typing: type "abcdef", commit partial "甲" (consumes "ab"), then "乙", then "丙"
        engine.appendChar("c")
        engine.appendChar("d")
        engine.appendChar("e")
        engine.appendChar("f")
        val cands = engine.getCandidates()
        // Before learning, unknown combo 甲乙丙 must NOT appear as FULL_PHRASE; user picks valid leading chars
        assertFalse("Unknown combo 甲乙丙 should not appear before learning", cands.any { it.text == "甲乙丙" })
        val partialIdx = cands.indexOfFirst { it.kind == BoshiamyCandidateKind.PARTIAL && it.text == "甲" }
        assertTrue("Expected PARTIAL candidate 甲", partialIdx >= 0)

        assertEquals("甲", engine.commitCandidate(partialIdx))
        assertEquals("cdef", engine.buffer)

        val cands2 = engine.getCandidates()
        val partialIdx2 = cands2.indexOfFirst { it.kind == BoshiamyCandidateKind.PARTIAL && it.text == "乙" }
        assertTrue("Expected PARTIAL candidate 乙", partialIdx2 >= 0)
        assertEquals("乙", engine.commitCandidate(partialIdx2))
        assertEquals("ef", engine.buffer)

        val cands3 = engine.getCandidates()
        val lastIdx = cands3.indexOfFirst { it.text == "丙" }
        assertTrue("Expected final candidate 丙", lastIdx >= 0)
        assertEquals("丙", engine.commitCandidate(lastIdx))
        assertEquals("", engine.buffer)

        assertTrue("Expected combined phrase 甲乙丙 to be learned via ldChain", committed.contains("甲乙丙"))
        assertTrue("Expected 甲乙丙 to be recorded in PhraseLexicon", lexicon.getUserCount("甲乙丙") >= 1)

        // After learning via ldChain, typing abcdef now yields 甲乙丙 as FULL_PHRASE
        for (c in "abcdef") engine.appendChar(c.toString())
        assertEquals("甲乙丙", engine.getCandidates().first().text)
        assertEquals(BoshiamyCandidateKind.FULL_PHRASE, engine.getCandidates().first().kind)
        engine.clear()
    }

    @Test
    fun testBoshiamyTieredCoverageRanking() {
        val cin = """
            %ename testtier
            %cname 測試分級排序
            %chardef begin
            lo 高
            nolr 度
            ubp 降
            spxe 低
            u 入
            bp 少
            sp 有
            e 一
            %chardef end
        """.trimIndent()
        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(cin)), lexicon).apply {
            continuousMode = true
        }

        // lonolrubpspxe -> 高度降低 (4/4 = 100% covered) must beat 高度入少有一 (4/6 = 66.7% covered)
        for (c in "lonolrubpspxe") engine.appendChar(c.toString())
        val cands = engine.getCandidates()
        assertEquals("高度降低", cands.first().text)
    }

    @Test
    fun testYHighTailNotConfusedWithV() {
        val yGuide = graffitiRec.letterGuides.first { it.label == "Y" }.primaryStroke
        assertEquals("Y", graffitiRec.recognize(yGuide, GraffitiMode.ENGLISH)?.label)

        // Hand-drawn lowercase 'y' whose closing tail sweeps up-right ending high and nearly horizontal
        val yHighTail = listOf(
            Pt(22.0, 14.0), Pt(24.0, 38.0), Pt(36.0, 52.0), Pt(56.0, 50.0),
            Pt(68.0, 32.0), Pt(68.0, 16.0), Pt(68.0, 48.0), Pt(68.0, 82.0),
            Pt(50.0, 92.0), Pt(34.0, 80.0), Pt(56.0, 46.0), Pt(86.0, 40.0)
        )
        assertEquals("Y", graffitiRec.recognize(yHighTail, GraffitiMode.ENGLISH)?.label)

        // V with horizontal top tail and U without tail must remain accurate
        val vGuide = graffitiRec.letterGuides.first { it.label == "V" }.primaryStroke
        val uGuide = graffitiRec.letterGuides.first { it.label == "U" }.primaryStroke
        assertEquals("V", graffitiRec.recognize(vGuide, GraffitiMode.ENGLISH)?.label)
        assertEquals("U", graffitiRec.recognize(uGuide, GraffitiMode.ENGLISH)?.label)
    }

    @Test
    fun testBoshiamyRepeatedParticleAndPhraseGuidedCompletion() {
        val cin = """
            %ename testddof
            %cname 測試照與的
            %chardef begin
            d 的
            dd 日
            u 以
            ddof 照
            due 明
            ofdu 囓
            yg 樣
            z 子
            %chardef end
        """.trimIndent()
        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(cin)), lexicon).apply {
            continuousMode = true
        }

        // 1. ddofdu -> 照明 (PREFIX, remaining "e") promoted to #1, beating 的的囓 / 照的以
        for (c in "ddofdu") engine.appendChar(c.toString())
        val duCands = engine.getCandidates()
        assertEquals("照明", duCands.first().text)
        assertEquals(BoshiamyCandidateKind.PREFIX, duCands.first().kind)
        assertEquals("ddofdue", duCands.first().code)
        assertFalse("的的囓 should not be #1", duCands.first().text == "的的囓")
        engine.clear()

        // 2. ddofd -> 照明 (PREFIX, remaining "ue") also promoted to #1
        for (c in "ddofd") engine.appendChar(c.toString())
        assertEquals("照明", engine.getCandidates().first().text)
        engine.clear()

        // 3. Single 'd' -> 的 must remain intact
        engine.appendChar("d")
        assertEquals("的", engine.getCandidates().first().text)
        engine.clear()

        // 4. 'd' + 'ygz' -> 的樣子 must remain intact (no penalty on non-repeated leading particle)
        for (c in "dygz") engine.appendChar(c.toString())
        assertEquals("的樣子", engine.getCandidates().first().text)
        engine.clear()
    }

    @Test
    fun testBoshiamyStrictLexiconModeForOoqqeej() {
        val cin = """
            %ename teststrict
            %cname 測試嚴格詞庫模式
            %chardef begin
            o 口
            q 高
            e 一
            j 世
            jre 爭
            ooqq 戰
            %chardef end
        """.trimIndent()
        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(cin)), lexicon).apply {
            continuousMode = true
        }

        // Case 1: ooqqeej where 爭 is coded differently (eej has no completion to 爭) -> 戰 (longest valid leading char) MUST be #1
        for (c in "ooqqeej") engine.appendChar(c.toString())
        val cands = engine.getCandidates()
        assertEquals("戰", cands.first().text)
        assertEquals(BoshiamyCandidateKind.PARTIAL, cands.first().kind)
        assertEquals(4, cands.first().consumeLength)
        assertFalse("Garbage combo 口高高一一世 must never appear", cands.any { it.text.contains("口高高") })

        // Picking 戰 leaves remaining "eej" in buffer
        assertEquals("戰", engine.commitCandidate(0))
        assertEquals("eej", engine.buffer)
        engine.clear()

        // Case 2: ooqqj where 爭 = jre -> phrase-guided completion emits 戰爭 (PREFIX) first, then 戰 (PARTIAL)
        for (c in "ooqqj") engine.appendChar(c.toString())
        val guided = engine.getCandidates()
        assertEquals("戰爭", guided.first().text)
        assertEquals(BoshiamyCandidateKind.PREFIX, guided.first().kind)
        assertEquals("ooqqjre", guided.first().code)
        assertTrue(guided.any { it.text == "戰" && it.kind == BoshiamyCandidateKind.PARTIAL })
        engine.clear()
    }

    @Test
    fun testUserAndManualPhraseGuidedCompletion() {
        val cin = """
            %ename testufollow
            %cname 測試自訂詞聯想補碼
            %chardef begin
            fw 匯
            eei 出
            ab 貓
            cdef 咖啡
            %chardef end
        """.trimIndent()
        val lexicon = PhraseLexicon(dictJson)
        val engine = BoshiamyEngine(InMemoryBoshiamyStore(CinParser.parse(cin)), lexicon).apply {
            continuousMode = true
        }

        // Before learning, "fw"+"e" has no phrase-guided completion for 匯出
        for (c in "fwe") engine.appendChar(c.toString())
        assertFalse(engine.getCandidates().any { it.text == "匯出" })
        engine.clear()

        // After auto-learning 匯出, "fwe" immediately suggests 匯出 (PREFIX, remaining "ei")
        lexicon.recordUsage("匯出")
        assertTrue(lexicon.getFollowingChars('匯').contains("出"))
        for (c in "fwe") engine.appendChar(c.toString())
        val autoCands = engine.getCandidates()
        assertEquals("匯出", autoCands.first().text)
        assertEquals(BoshiamyCandidateKind.PREFIX, autoCands.first().kind)
        assertEquals("fweei", autoCands.first().code)
        engine.clear()

        // Manual phrase 貓咖啡 also triggers following-char completion & survives clearUserFrequencies()
        lexicon.addManualPhrase("貓咖啡")
        assertEquals("咖", lexicon.getFollowingChars('貓').first())
        lexicon.clearUserFrequencies()
        assertFalse(lexicon.getFollowingChars('匯').contains("出"))
        assertTrue(lexicon.getFollowingChars('貓').contains("咖"))
    }
}
