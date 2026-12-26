import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { GraffitiRecognizer } from '../js/graffiti-recognizer.js';
import { BopomofoRecognizer } from '../js/bopomofo-recognizer.js';
import { BoshiamyEngine, parseCin } from '../js/boshiamy-engine.js';
import { BopomofoComposer } from '../js/bopomofo-composer.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const dataDir = path.resolve(__dirname, '../data');

const graffitiData = JSON.parse(fs.readFileSync(path.join(dataDir, 'graffiti_templates.json'), 'utf8'));
const bopomofoData = JSON.parse(fs.readFileSync(path.join(dataDir, 'bopomofo_templates.json'), 'utf8'));
const dictData = JSON.parse(fs.readFileSync(path.join(dataDir, 'bopomofo_dict.json'), 'utf8'));
const demoCinText = fs.readFileSync(path.join(dataDir, 'boshiamy_demo.cin'), 'utf8');

// Deterministic PRNG for reproducible jitter tests
function mulberry32(seed) {
  let a = seed;
  return function () {
    a |= 0;
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function jitterStroke(pts, rng, scale = 2.0, offsetX = 40, offsetY = 30, noise = 2.2) {
  return pts.map(([x, y]) => [
    x * scale + offsetX + (rng() - 0.5) * noise * 2,
    y * scale + offsetY + (rng() - 0.5) * noise * 2,
  ]);
}

test('Graffiti 1 Letters A-Z recognize with >=96% accuracy under hand-drawn jitter', () => {
  const rec = new GraffitiRecognizer(graffitiData);
  const rng = mulberry32(42);
  let correct = 0;
  let total = 0;
  const failures = [];

  for (const item of graffitiData.letters) {
    for (let trial = 0; trial < 3; trial++) {
      const stroke = jitterStroke(item.variants[0], rng, 1.8 + trial * 0.2, 50, 40, 2.5);
      const res = rec.recognize(stroke, 'ENGLISH');
      total++;
      if (res.label === item.label) {
        correct++;
      } else {
        failures.push(`${item.label} -> ${res.label} (score=${res.score.toFixed(2)})`);
      }
    }
  }

  const acc = correct / total;
  assert.ok(acc >= 0.96, `Letter accuracy ${(acc * 100).toFixed(1)}% < 96%. Failures: ${failures.join(', ')}`);
});

test('Graffiti 1 Digits 0-9 recognize with 100% accuracy under jitter', () => {
  const rec = new GraffitiRecognizer(graffitiData);
  const rng = mulberry32(101);
  const failures = [];

  for (const item of graffitiData.numbers) {
    for (let trial = 0; trial < 3; trial++) {
      const stroke = jitterStroke(item.variants[0], rng, 2.0, 60, 35, 2.2);
      const res = rec.recognize(stroke, 'NUMBER');
      if (res.label !== item.label) {
        failures.push(`${item.label} -> ${res.label}`);
      }
    }
  }
  assert.equal(failures.length, 0, `Digit failures: ${failures.join(', ')}`);
});

test('Graffiti 1 Commands & Punctuation Shift', () => {
  const rec = new GraffitiRecognizer(graffitiData);

  // Space ->
  assert.equal(rec.recognize([[40, 100], [180, 102]], 'ENGLISH').label, 'SPACE');
  // Backspace <-
  assert.equal(rec.recognize([[180, 100], [40, 98]], 'ENGLISH').label, 'BACKSPACE');
  // Shift up
  assert.equal(rec.recognize([[100, 180], [102, 40]], 'ENGLISH').label, 'SHIFT');
  // Return down-left
  assert.equal(rec.recognize([[160, 40], [60, 140]], 'ENGLISH').label, 'RETURN');
  // Tap triggers PUNCT shift in ENGLISH, and '.' in PUNCTUATION
  assert.equal(rec.recognize([[100, 100], [102, 101]], 'ENGLISH').label, 'PUNCT');
  assert.equal(rec.recognize([[100, 100], [101, 101]], 'PUNCTUATION').label, '.');
  // Punctuation strokes
  assert.equal(rec.recognize([[40, 100], [180, 100]], 'PUNCTUATION').label, '-');
  assert.equal(rec.recognize([[100, 30], [100, 170]], 'PUNCTUATION').label, '!');
  assert.equal(rec.recognize([[40, 160], [160, 40]], 'PUNCTUATION').label, '/');
  assert.equal(rec.recognize([[40, 40], [160, 160]], 'PUNCTUATION').label, '\\');
});

test('Bopomofo Hybrid Recognizer: all 37 symbols in multistroke & unistroke + tones', () => {
  const rec = new BopomofoRecognizer(bopomofoData);
  const rng = mulberry32(777);

  let multiCorrect = 0;
  let multiTotal = 0;
  const multiFailures = [];

  let uniCorrect = 0;
  let uniTotal = 0;
  const uniFailures = [];

  for (const item of bopomofoData.symbols) {
    if (item.label === '˙') {
      const tapRes = rec.recognize([[[80, 80], [81, 81]]], { hasSyllable: true });
      assert.equal(tapRes.label, '˙');
      continue;
    }

    const isTone = item.category === 'tone';
    const ctx = { hasSyllable: isTone, unistrokeOnly: false };

    // Natural multistroke test
    const mVariant = item.multistroke[0].map(s => jitterStroke(s, rng, 1.8, 40, 40, 1.8));
    const mRes = rec.recognize(mVariant, ctx);
    multiTotal++;
    if (mRes.label === item.label) {
      multiCorrect++;
    } else {
      multiFailures.push(`${item.label}(${mVariant.length}s) -> ${mRes.label}`);
    }

    // Graffiti unistroke test
    const uStroke = jitterStroke(item.unistroke[0], rng, 1.8, 40, 40, 1.8);
    const uRes = rec.recognize([uStroke], { hasSyllable: isTone, unistrokeOnly: true });
    uniTotal++;
    if (uRes.label === item.label) {
      uniCorrect++;
    } else {
      uniFailures.push(`${item.label}(1s) -> ${uRes.label}`);
    }
  }

  const multiAcc = multiCorrect / multiTotal;
  const uniAcc = uniCorrect / uniTotal;
  assert.ok(multiAcc >= 0.92, `Multistroke Bopomofo accuracy ${(multiAcc * 100).toFixed(1)}% < 92%. Failures: ${multiFailures.join(', ')}`);
  assert.ok(uniAcc >= 0.90, `Unistroke Bopomofo accuracy ${(uniAcc * 100).toFixed(1)}% < 90%. Failures: ${uniFailures.join(', ')}`);
});

test('Boshiamy .cin parser & engine (including v homophone selection)', () => {
  const parsed = parseCin(demoCinText);
  assert.ok(parsed.entryCount >= 150);

  const engine = new BoshiamyEngine();
  engine.loadCinText(demoCinText);

  engine.appendChar('c');
  engine.appendChar('a');
  engine.appendChar('o');
  const cands = engine.getCandidates();
  assert.equal(cands[0].text, '早');
  assert.equal(cands[1].text, '草');

  // 'v' selects 2nd candidate ('草')
  const vRes = engine.appendChar('v');
  assert.equal(vRes.committed, '草');
  assert.equal(engine.buffer, '');

  // Test commitTop
  engine.appendChar('l');
  engine.appendChar('i');
  engine.appendChar('u');
  assert.equal(engine.commitTop(), '劉');
});

test('BopomofoComposer multi-syllable phrase & phonological context', () => {
  const composer = new BopomofoComposer(dictData);

  // Write ㄋㄧˇ ㄏㄠˇ -> 你好
  composer.addSymbol('ㄋ');
  const validAfterN = composer.getValidNextSymbols();
  assert.ok(validAfterN.has('ㄧ'));
  assert.ok(!validAfterN.has('ㄆ')); // another initial is invalid after ㄋ

  composer.addSymbol('ㄧ');
  composer.addSymbol('ˇ');
  composer.addSymbol('ㄏ');
  composer.addSymbol('ㄠ');
  composer.addSymbol('ˇ');

  const cands = composer.getCandidates();
  assert.equal(cands[0].text, '你好');
  assert.equal(composer.commitCandidate(0), '你好');
  assert.equal(composer.hasBuffer(), false);

  // Test 1st tone via Space: ㄊㄞˊ ㄨㄢ -> 台灣
  composer.addSymbol('ㄊ');
  composer.addSymbol('ㄞ');
  composer.addSymbol('ˊ');
  composer.addSymbol('ㄨ');
  composer.addSymbol('ㄢ');
  const sp = composer.handleSpace();
  assert.equal(sp.action, 'FINALIZED_FIRST_TONE');
  assert.equal(composer.getCandidates()[0].text, '台灣');
});
