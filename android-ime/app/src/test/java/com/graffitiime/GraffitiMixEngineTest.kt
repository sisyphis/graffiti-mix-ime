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
}
