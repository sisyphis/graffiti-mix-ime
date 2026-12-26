/**
 * GraffitiMix IME Interactive Web Prototype Controller
 */
import { GraffitiRecognizer } from './graffiti-recognizer.js';
import { BopomofoRecognizer } from './bopomofo-recognizer.js';
import { BoshiamyEngine } from './boshiamy-engine.js';
import { BopomofoComposer } from './bopomofo-composer.js';

const state = {
  mode: 'ENGLISH', // ENGLISH | NUMBER | BOSHIAMY | BOPOMOFO | SYMBOL
  prevNonSymbolMode: 'ENGLISH',
  shiftState: 0, // 0=off, 1=once, 2=caps
  punctShift: false,
  symbolLock: false,
  activeSymbolTab: 'common',
  recentSymbols: JSON.parse(localStorage.getItem('gmix_recent_symbols') || '["，","。","？","！","「","」"]'),
  bopomofoTimeoutMs: 380,
  unistrokeOnly: false,
  lastStrokeCandidates: [],
  lastStrokeSource: null, // 'BOPOMOFO' | 'BOSHIAMY' | 'ENGLISH' | 'NUMBER'
};

let graffitiRec, bopomofoRec, boshiamy, bopomofo, symbolsData, graffitiData, bopomofoData;

// DOM refs
const editor = document.getElementById('editor');
const statusPill = document.getElementById('status-pill');
const composingBox = document.getElementById('composing-box');
const candidateList = document.getElementById('candidate-list');
const disambigList = document.getElementById('disambig-list');
const padContainer = document.getElementById('pad-container');
const symbolKeyboard = document.getElementById('symbol-keyboard');
const padModeLabel = document.getElementById('pad-mode-label');
const padStateIndicator = document.getElementById('pad-state-indicator');
const padWatermark = document.getElementById('pad-watermark');
const toneRail = document.getElementById('tone-rail');
const canvas = document.getElementById('writing-pad');
const ctx = canvas.getContext('2d');
const cinStatus = document.getElementById('cin-status');
const debugSummary = document.getElementById('debug-summary');
const debugScores = document.getElementById('debug-scores');

// Canvas drawing state
let isDrawing = false;
let activePointerId = null;
let currentStroke = [];
let pendingStrokes = [];
let pendingTimer = null;
let fadingStrokes = [];

async function init() {
  try {
    const [gRes, bRes, dRes, sRes, cRes] = await Promise.all([
      fetch('data/graffiti_templates.json'),
      fetch('data/bopomofo_templates.json'),
      fetch('data/bopomofo_dict.json'),
      fetch('data/symbols.json'),
      fetch('data/boshiamy_demo.cin'),
    ]);

    graffitiData = await gRes.json();
    bopomofoData = await bRes.json();
    const dictData = await dRes.json();
    symbolsData = await sRes.json();
    const demoCin = await cRes.text();

    graffitiRec = new GraffitiRecognizer(graffitiData);
    bopomofoRec = new BopomofoRecognizer(bopomofoData);
    bopomofo = new BopomofoComposer(dictData);
    boshiamy = new BoshiamyEngine();
    const cinInfo = boshiamy.loadCinText(demoCin);

    statusPill.textContent = `就緒 • 注音 ${dictData.meta.charEntryCount} 字 / ${dictData.meta.phraseEntryCount} 詞`;
    cinStatus.textContent = `嘸蝦米字根表：${cinInfo.meta.cname}（${cinInfo.entryCount} 筆字根）`;

    setupCanvas();
    setupControls();
    renderSymbolKeyboard();
    setMode('ENGLISH');
    requestAnimationFrame(renderLoop);
  } catch (err) {
    statusPill.textContent = `初始化失敗：${err.message}`;
    console.error(err);
  }
}

function setupCanvas() {
  const resize = () => {
    const rect = padContainer.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    canvas.width = Math.max(1, Math.floor(rect.width * dpr));
    canvas.height = Math.max(1, Math.floor(rect.height * dpr));
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  };
  resize();
  window.addEventListener('resize', resize);

  const getPos = (e) => {
    const rect = canvas.getBoundingClientRect();
    return [e.clientX - rect.left, e.clientY - rect.top];
  };

  canvas.addEventListener('pointerdown', (e) => {
    if (state.mode === 'SYMBOL') return;
    if (e.target !== canvas) return;
    e.preventDefault();
    canvas.setPointerCapture(e.pointerId);
    activePointerId = e.pointerId;
    isDrawing = true;

    if (pendingTimer) {
      clearTimeout(pendingTimer);
      pendingTimer = null;
    }
    currentStroke = [getPos(e)];
  });

  canvas.addEventListener('pointermove', (e) => {
    if (!isDrawing || e.pointerId !== activePointerId) return;
    e.preventDefault();
    const pt = getPos(e);
    const prev = currentStroke[currentStroke.length - 1];
    if (!prev || Math.hypot(pt[0] - prev[0], pt[1] - prev[1]) >= 2) {
      currentStroke.push(pt);
    }
  });

  const finishPointer = (e) => {
    if (!isDrawing || e.pointerId !== activePointerId) return;
    isDrawing = false;
    activePointerId = null;
    const stroke = currentStroke;
    currentStroke = [];
    if (stroke.length === 0) return;

    onStrokeFinished(stroke);
  };

  canvas.addEventListener('pointerup', finishPointer);
  canvas.addEventListener('pointercancel', finishPointer);
}

function addFadingStrokes(strokes, label) {
  const now = performance.now();
  fadingStrokes.push({ strokes, label, startTime: now, duration: 520 });
}

function onStrokeFinished(stroke) {
  const t0 = performance.now();

  if (state.mode === 'BOPOMOFO') {
    const context = {
      expectedNextSet: bopomofo.getValidNextSymbols(),
      hasSyllable: bopomofo.hasCurrentSyllable(),
      unistrokeOnly: state.unistrokeOnly,
    };

    // Zero-latency command check when this is the first stroke
    if (pendingStrokes.length === 0) {
      const cmd = bopomofoRec.detectImmediateCommand(stroke, context);
      if (cmd && cmd.type === 'COMMAND') {
        addFadingStrokes([stroke], cmd.label);
        handleBopomofoResult(cmd, performance.now() - t0, 1);
        return;
      }
    }

    pendingStrokes.push(stroke);

    // If unistrokeOnly or reached 3 strokes or tap -> recognize immediately
    if (state.unistrokeOnly || pendingStrokes.length >= 3 || (pendingStrokes.length === 1 && stroke.length <= 2)) {
      flushPendingBopomofo(t0);
    } else {
      pendingTimer = setTimeout(() => {
        pendingTimer = null;
        flushPendingBopomofo(performance.now());
      }, state.bopomofoTimeoutMs);
    }
    return;
  }

  // Graffiti 1 modes: ENGLISH, NUMBER, BOSHIAMY (plus PUNCTUATION shift)
  const effectiveMode = state.punctShift ? 'PUNCTUATION' : state.mode;
  const result = graffitiRec.recognize(stroke, effectiveMode);
  const elapsed = performance.now() - t0;
  addFadingStrokes([stroke], result ? result.label : '');
  if (result) {
    handleGraffitiResult(result, effectiveMode, elapsed);
  }
}

function flushPendingBopomofo(t0) {
  if (pendingStrokes.length === 0) return;
  const strokes = pendingStrokes;
  pendingStrokes = [];
  const context = {
    expectedNextSet: bopomofo.getValidNextSymbols(),
    hasSyllable: bopomofo.hasCurrentSyllable(),
    unistrokeOnly: state.unistrokeOnly,
  };
  const result = bopomofoRec.recognize(strokes, context);
  const elapsed = performance.now() - t0;
  addFadingStrokes(strokes, result ? result.label : '');
  if (result) {
    handleBopomofoResult(result, elapsed, strokes.length);
  }
}

function handleGraffitiResult(result, effectiveMode, elapsedMs) {
  renderDebug(result, effectiveMode, elapsedMs, 1);

  if (result.type === 'TAP' && result.label === 'PUNCT') {
    state.punctShift = true;
    updateHud();
    return;
  }

  // Reset single-shot punctuation shift after consuming a punctuation stroke
  const wasPunct = state.punctShift;
  if (wasPunct) {
    state.punctShift = false;
  }

  if (result.type === 'COMMAND') {
    handleCommand(result.label);
    updateHud();
    return;
  }

  if (wasPunct) {
    commitPendingBuffersBeforeDirectInsert();
    insertText(result.label);
    updateHud();
    return;
  }

  if (state.mode === 'BOSHIAMY') {
    const res = boshiamy.appendChar(result.label);
    state.lastStrokeCandidates = result.topCandidates.slice(0, 3);
    state.lastStrokeSource = 'BOSHIAMY';
    if (res.committed) {
      insertText(res.committed);
      state.lastStrokeCandidates = [];
    }
    renderCandidates();
    updateHud();
    return;
  }

  if (state.mode === 'ENGLISH') {
    let ch = result.label;
    ch = state.shiftState > 0 ? ch.toUpperCase() : ch.toLowerCase();
    if (state.shiftState === 1) state.shiftState = 0;
    insertText(ch);
    state.lastStrokeCandidates = result.topCandidates.slice(0, 3).map(c => ({
      ...c,
      label: state.shiftState > 0 ? c.label.toUpperCase() : c.label.toLowerCase(),
    }));
    state.lastStrokeSource = 'ENGLISH';
    renderCandidates();
    updateHud();
    return;
  }

  if (state.mode === 'NUMBER') {
    insertText(result.label);
    state.lastStrokeCandidates = result.topCandidates.slice(0, 3);
    state.lastStrokeSource = 'NUMBER';
    renderCandidates();
    updateHud();
  }
}

function handleBopomofoResult(result, elapsedMs, strokeCount) {
  renderDebug(result, 'BOPOMOFO', elapsedMs, strokeCount);

  if (result.type === 'COMMAND') {
    handleCommand(result.label);
    updateHud();
    return;
  }

  bopomofo.addSymbol(result.label);
  state.lastStrokeCandidates = result.topCandidates.filter(c => c.label !== 'SPACE').slice(0, 3);
  state.lastStrokeSource = 'BOPOMOFO';
  renderCandidates();
  updateHud();
}

function handleCommand(cmd) {
  if (cmd === 'BACKSPACE') {
    if (state.mode === 'BOSHIAMY' && boshiamy.backspace()) {
      state.lastStrokeCandidates = [];
      renderCandidates();
      return;
    }
    if (state.mode === 'BOPOMOFO' && bopomofo.backspace()) {
      state.lastStrokeCandidates = [];
      renderCandidates();
      return;
    }
    deleteTextBeforeCursor();
    return;
  }

  if (cmd === 'SPACE') {
    if (state.mode === 'BOSHIAMY' && boshiamy.buffer.length > 0) {
      const committed = boshiamy.commitTop();
      if (committed) insertText(committed);
      state.lastStrokeCandidates = [];
      renderCandidates();
      return;
    }
    if (state.mode === 'BOPOMOFO' && bopomofo.hasBuffer()) {
      const res = bopomofo.handleSpace();
      if (res.committed) insertText(res.committed);
      state.lastStrokeCandidates = [];
      renderCandidates();
      return;
    }
    insertText(' ');
    return;
  }

  if (cmd === 'RETURN') {
    if (state.mode === 'BOSHIAMY' && boshiamy.buffer.length > 0) {
      insertText(boshiamy.buffer);
      boshiamy.clear();
      renderCandidates();
      return;
    }
    if (state.mode === 'BOPOMOFO' && bopomofo.hasBuffer()) {
      const cands = bopomofo.getCandidates();
      if (cands.length > 0) {
        insertText(bopomofo.commitCandidate(0));
      } else {
        insertText(bopomofo.displayString());
        bopomofo.clear();
      }
      renderCandidates();
      return;
    }
    insertText('\n');
    return;
  }

  if (cmd === 'SHIFT') {
    state.shiftState = (state.shiftState + 1) % 3;
    updateHud();
  }
}

function commitPendingBuffersBeforeDirectInsert() {
  if (state.mode === 'BOSHIAMY' && boshiamy.buffer.length > 0) {
    const t = boshiamy.commitTop();
    if (t) insertText(t);
    renderCandidates();
  } else if (state.mode === 'BOPOMOFO' && bopomofo.hasBuffer()) {
    const cands = bopomofo.getCandidates();
    if (cands.length > 0) insertText(bopomofo.commitCandidate(0));
    bopomofo.clear();
    renderCandidates();
  }
}

function insertText(str) {
  const start = editor.selectionStart ?? editor.value.length;
  const end = editor.selectionEnd ?? editor.value.length;
  editor.value = editor.value.slice(0, start) + str + editor.value.slice(end);
  const nextPos = start + str.length;
  editor.selectionStart = editor.selectionEnd = nextPos;
  editor.focus();
}

function deleteTextBeforeCursor() {
  const start = editor.selectionStart ?? editor.value.length;
  const end = editor.selectionEnd ?? editor.value.length;
  if (start !== end) {
    editor.value = editor.value.slice(0, start) + editor.value.slice(end);
    editor.selectionStart = editor.selectionEnd = start;
  } else if (start > 0) {
    // Handle surrogate pairs (emoji) cleanly
    const before = Array.from(editor.value.slice(0, start));
    before.pop();
    const newBefore = before.join('');
    editor.value = newBefore + editor.value.slice(end);
    editor.selectionStart = editor.selectionEnd = newBefore.length;
  }
  editor.focus();
}

function setMode(newMode) {
  if (pendingTimer) {
    clearTimeout(pendingTimer);
    pendingTimer = null;
    pendingStrokes = [];
  }
  if (newMode !== 'SYMBOL') {
    state.prevNonSymbolMode = newMode;
  }
  state.mode = newMode;
  state.punctShift = false;
  state.lastStrokeCandidates = [];

  document.querySelectorAll('.mode-btn').forEach(btn => {
    btn.classList.toggle('active', btn.dataset.mode === newMode);
  });

  const isSymbol = newMode === 'SYMBOL';
  padContainer.classList.toggle('hidden', isSymbol);
  symbolKeyboard.classList.toggle('hidden', !isSymbol);
  toneRail.classList.toggle('hidden', newMode !== 'BOPOMOFO');

  renderCandidates();
  updateHud();
}

function updateHud() {
  const labels = {
    ENGLISH: '英文 Graffiti 1',
    NUMBER: '數字 Graffiti 1',
    BOSHIAMY: '嘸蝦米（Graffiti 字根）',
    BOPOMOFO: state.unistrokeOnly ? '注音手寫（極速單筆）' : '注音手寫（多筆＋連寫混合）',
    SYMBOL: '符號表鍵盤',
  };
  padModeLabel.textContent = labels[state.mode] || state.mode;

  const watermarks = {
    ENGLISH: '全寬單區手寫板 • →空白 ←退格 ↙換行 ↑Shift .符號',
    NUMBER: '數字模式 0–9 • 經典 Graffiti 4(L形) 5(左下彎) • →空白 ←退格',
    BOSHIAMY: '手寫英文字根 a–z • →送出第一字 • v 選第二字 • ←刪字根',
    BOPOMOFO: '手寫注音 ㄅ–ㄦ（自然多筆或一筆連寫）• →一聲/送出 ↗ˊ Vˇ ↘ˋ 點˙',
  };
  padWatermark.textContent = watermarks[state.mode] || '';

  const indicators = [];
  if (state.mode === 'ENGLISH') {
    if (state.shiftState === 1) indicators.push('⇧ 大寫 (單次)');
    if (state.shiftState === 2) indicators.push('⇪ CAPS 鎖定');
  }
  if (state.punctShift) indicators.push('. 符號模式（請寫符號或再點一次輸出 .）');

  if (indicators.length > 0) {
    padStateIndicator.textContent = indicators.join(' • ');
    padStateIndicator.classList.remove('hidden');
  } else {
    padStateIndicator.classList.add('hidden');
  }

  document.getElementById('act-shift').classList.toggle('active', state.shiftState > 0);
  document.getElementById('act-punct').classList.toggle('active', state.punctShift);
}

function renderCandidates() {
  candidateList.innerHTML = '';
  let composingText = '';
  let items = [];

  if (state.mode === 'BOSHIAMY') {
    composingText = boshiamy.buffer;
    items = boshiamy.getCandidates().map((c, idx) => ({
      text: c.text,
      sub: c.exact ? '' : c.code.slice(boshiamy.buffer.length),
      onClick: () => {
        const committed = boshiamy.commitCandidate(idx);
        if (committed) insertText(committed);
        state.lastStrokeCandidates = [];
        renderCandidates();
      },
    }));
  } else if (state.mode === 'BOPOMOFO') {
    composingText = bopomofo.displayString();
    items = bopomofo.getCandidates().map((c, idx) => ({
      text: c.text,
      sub: c.previewTone || '',
      onClick: () => {
        const committed = bopomofo.commitCandidate(idx);
        if (committed) insertText(committed);
        state.lastStrokeCandidates = [];
        renderCandidates();
      },
    }));
  }

  if (composingText) {
    composingBox.textContent = composingText;
    composingBox.classList.remove('hidden');
  } else {
    composingBox.classList.add('hidden');
  }

  items.forEach((it, i) => {
    const btn = document.createElement('button');
    btn.className = 'cand-btn' + (i === 0 ? ' primary' : '');
    btn.textContent = it.text;
    if (it.sub) {
      const span = document.createElement('span');
      span.className = 'cand-sub';
      span.textContent = it.sub;
      btn.appendChild(span);
    }
    btn.addEventListener('click', it.onClick);
    candidateList.appendChild(btn);
  });

  // Render Top-3 stroke disambiguation chips
  disambigList.innerHTML = '';
  if (state.lastStrokeCandidates.length > 1) {
    disambigList.classList.remove('hidden');
    state.lastStrokeCandidates.forEach((cand, idx) => {
      const chip = document.createElement('button');
      chip.className = 'disambig-chip' + (idx === 0 ? ' active' : '');
      chip.textContent = cand.label;
      chip.title = `切換辨識結果為「${cand.label}」`;
      chip.addEventListener('click', () => applyDisambiguationSwap(cand.label, idx));
      disambigList.appendChild(chip);
    });
  } else {
    disambigList.classList.add('hidden');
  }
}

function applyDisambiguationSwap(newLabel, pickedIdx) {
  if (pickedIdx === 0) return;
  if (state.lastStrokeSource === 'BOPOMOFO') {
    bopomofo.replaceLastSymbol(newLabel);
  } else if (state.lastStrokeSource === 'BOSHIAMY') {
    boshiamy.backspace();
    const res = boshiamy.appendChar(newLabel);
    if (res.committed) insertText(res.committed);
  } else if (state.lastStrokeSource === 'ENGLISH' || state.lastStrokeSource === 'NUMBER') {
    deleteTextBeforeCursor();
    insertText(newLabel);
  }
  // Move picked item to index 0
  const [picked] = state.lastStrokeCandidates.splice(pickedIdx, 1);
  state.lastStrokeCandidates.unshift(picked);
  renderCandidates();
}

function renderSymbolKeyboard() {
  const tabsEl = document.getElementById('symbol-tabs');
  const gridEl = document.getElementById('symbol-grid');
  tabsEl.innerHTML = '';

  const allTabs = [
    { id: 'recent', name: '最近', symbols: state.recentSymbols },
    ...symbolsData.categories,
  ];

  allTabs.forEach(cat => {
    const btn = document.createElement('button');
    btn.className = 'sym-tab' + (state.activeSymbolTab === cat.id ? ' active' : '');
    btn.textContent = cat.name;
    btn.addEventListener('click', () => {
      state.activeSymbolTab = cat.id;
      renderSymbolKeyboard();
    });
    tabsEl.appendChild(btn);
  });

  const activeCat = allTabs.find(c => c.id === state.activeSymbolTab) || allTabs[1];
  gridEl.innerHTML = '';
  activeCat.symbols.forEach(sym => {
    const key = document.createElement('button');
    key.className = 'sym-key';
    key.textContent = sym;
    key.addEventListener('click', () => {
      commitPendingBuffersBeforeDirectInsert();
      insertText(sym);
      // Update recent symbols
      state.recentSymbols = [sym, ...state.recentSymbols.filter(s => s !== sym)].slice(0, 18);
      localStorage.setItem('gmix_recent_symbols', JSON.stringify(state.recentSymbols));
      if (!state.symbolLock) {
        setMode(state.prevNonSymbolMode);
      }
    });
    gridEl.appendChild(key);
  });
}

function renderDebug(result, modeName, elapsedMs, strokeCount) {
  debugSummary.innerHTML = `模式 <strong>${modeName}</strong> • 筆數 <strong>${strokeCount}</strong> • 辨識結果 <strong style="color:var(--green)">${result.label}</strong> (${(result.score * 100).toFixed(0)}%) • ${elapsedMs.toFixed(1)} ms`;
  debugScores.innerHTML = '';
  (result.topCandidates || []).slice(0, 5).forEach(c => {
    const pct = Math.round((c.score || 0) * 100);
    const row = document.createElement('div');
    row.className = 'score-row';
    row.innerHTML = `
      <span><strong>${c.label}</strong></span>
      <div class="score-bar-track"><div class="score-bar-fill" style="width:${pct}%"></div></div>
      <span style="text-align:right;color:var(--muted)">${pct}%</span>
    `;
    debugScores.appendChild(row);
  });
}

function setupControls() {
  document.querySelectorAll('.mode-btn').forEach(btn => {
    btn.addEventListener('click', () => setMode(btn.dataset.mode));
  });

  document.querySelectorAll('.tone-key').forEach(btn => {
    btn.addEventListener('click', () => {
      const tone = btn.dataset.tone;
      if (tone === 'SPACE') {
        handleCommand('SPACE');
      } else {
        bopomofo.addSymbol(tone);
        renderCandidates();
      }
    });
  });

  document.getElementById('act-shift').addEventListener('click', () => handleCommand('SHIFT'));
  document.getElementById('act-punct').addEventListener('click', () => {
    state.punctShift = !state.punctShift;
    updateHud();
  });
  document.getElementById('act-space').addEventListener('click', () => handleCommand('SPACE'));
  document.getElementById('act-backspace').addEventListener('click', () => handleCommand('BACKSPACE'));
  document.getElementById('act-enter').addEventListener('click', () => handleCommand('RETURN'));
  document.getElementById('btn-clear-text').addEventListener('click', () => {
    editor.value = '';
    boshiamy.clear();
    bopomofo.clear();
    state.lastStrokeCandidates = [];
    renderCandidates();
  });

  document.getElementById('symbol-lock').addEventListener('change', (e) => {
    state.symbolLock = e.target.checked;
  });
  document.getElementById('btn-symbol-back').addEventListener('click', () => {
    setMode(state.prevNonSymbolMode);
  });

  const slider = document.getElementById('timeout-slider');
  const valLabel = document.getElementById('timeout-val');
  slider.addEventListener('input', () => {
    state.bopomofoTimeoutMs = Number(slider.value);
    valLabel.textContent = `${state.bopomofoTimeoutMs} ms`;
  });

  document.getElementById('chk-unistroke-only').addEventListener('change', (e) => {
    state.unistrokeOnly = e.target.checked;
    updateHud();
  });

  // .cin Importer
  const fileInput = document.getElementById('cin-file-input');
  const openPicker = () => fileInput.click();
  document.getElementById('btn-cin').addEventListener('click', openPicker);
  document.getElementById('btn-cin-inline').addEventListener('click', openPicker);

  const loadCinFile = async (file) => {
    if (!file) return;
    const text = await file.text();
    const info = boshiamy.loadCinText(text);
    cinStatus.textContent = `已匯入：${file.name}（${info.meta.cname}，共 ${info.entryCount} 筆字根）`;
    setMode('BOSHIAMY');
  };

  fileInput.addEventListener('change', () => loadCinFile(fileInput.files[0]));

  const dropZone = document.getElementById('cin-drop-zone');
  dropZone.addEventListener('dragover', (e) => {
    e.preventDefault();
    dropZone.classList.add('dragover');
  });
  dropZone.addEventListener('dragleave', () => dropZone.classList.remove('dragover'));
  dropZone.addEventListener('drop', (e) => {
    e.preventDefault();
    dropZone.classList.remove('dragover');
    if (e.dataTransfer.files[0]) loadCinFile(e.dataTransfer.files[0]);
  });

  // Stroke Guide Modal
  const modal = document.getElementById('guide-modal');
  document.getElementById('btn-guide').addEventListener('click', () => {
    modal.classList.remove('hidden');
    renderGuideTab('letters');
  });
  document.getElementById('btn-close-guide').addEventListener('click', () => modal.classList.add('hidden'));
  modal.addEventListener('click', (e) => {
    if (e.target === modal) modal.classList.add('hidden');
  });
  document.querySelectorAll('.guide-tab').forEach(tab => {
    tab.addEventListener('click', () => {
      document.querySelectorAll('.guide-tab').forEach(t => t.classList.remove('active'));
      tab.classList.add('active');
      renderGuideTab(tab.dataset.tab);
    });
  });
}

function makeStrokeSvg(strokes) {
  const colors = ['#38bdf8', '#fbbf24', '#f472b6', '#a78bfa'];
  let paths = '';
  strokes.forEach((pts, idx) => {
    if (!pts || pts.length < 2) {
      if (pts && pts.length === 1) {
        paths += `<circle cx="${pts[0][0]}" cy="${pts[0][1]}" r="6" fill="#34d399" />`;
      }
      return;
    }
    const d = pts.map((p, i) => `${i === 0 ? 'M' : 'L'}${p[0]},${p[1]}`).join(' ');
    const col = colors[idx % colors.length];
    const start = pts[0];
    paths += `
      <path d="${d}" fill="none" stroke="${col}" stroke-width="5" stroke-linecap="round" stroke-linejoin="round" />
      <circle cx="${start[0]}" cy="${start[1]}" r="5.5" fill="#34d399" />
    `;
  });
  return `<svg viewBox="0 0 100 100" width="76" height="76" style="background:#0b1017;border-radius:8px">${paths}</svg>`;
}

function renderGuideTab(tab) {
  const grid = document.getElementById('guide-grid');
  grid.innerHTML = '';

  const appendCard = (label, strokes, hint) => {
    const div = document.createElement('div');
    div.className = 'guide-item';
    div.innerHTML = `
      <div class="guide-label">${label}</div>
      ${strokes ? makeStrokeSvg(strokes) : ''}
      <div class="guide-hint">${hint || ''}</div>
    `;
    grid.appendChild(div);
  };

  if (tab === 'letters') {
    graffitiData.letters.forEach(it => appendCard(it.label, [it.variants[0]], it.hint));
  } else if (tab === 'numbers') {
    graffitiData.numbers.forEach(it => appendCard(it.label, [it.variants[0]], it.hint));
  } else if (tab === 'punctuation') {
    graffitiData.commands.forEach(c => appendCard(c.display, null, c.hint));
    graffitiData.punctuation.forEach(it => appendCard(it.label, [it.variants[0]], it.hint));
  } else if (tab === 'bopomofo-multi') {
    bopomofoData.symbols.forEach(it => appendCard(it.label, it.multistroke[0], it.hint));
  } else if (tab === 'bopomofo-uni') {
    bopomofoData.symbols.forEach(it => appendCard(it.label, [it.unistroke[0]], it.hint));
  }
}

function drawSmoothStroke(pts, color, width, alpha = 1) {
  if (!pts || pts.length === 0) return;
  ctx.save();
  ctx.globalAlpha = alpha;
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineWidth = width;
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';

  if (pts.length === 1) {
    ctx.beginPath();
    ctx.arc(pts[0][0], pts[0][1], width / 2, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();
    return;
  }

  ctx.beginPath();
  ctx.moveTo(pts[0][0], pts[0][1]);
  for (let i = 1; i < pts.length - 1; i++) {
    const midX = (pts[i][0] + pts[i + 1][0]) / 2;
    const midY = (pts[i][1] + pts[i + 1][1]) / 2;
    ctx.quadraticCurveTo(pts[i][0], pts[i][1], midX, midY);
  }
  const last = pts[pts.length - 1];
  ctx.lineTo(last[0], last[1]);
  ctx.stroke();

  // Start point dot
  ctx.fillStyle = '#34d399';
  ctx.beginPath();
  ctx.arc(pts[0][0], pts[0][1], 4.5, 0, Math.PI * 2);
  ctx.fill();
  ctx.restore();
}

function renderLoop(now) {
  const rect = padContainer.getBoundingClientRect();
  ctx.clearRect(0, 0, rect.width, rect.height);

  // 1. Fading recognized strokes + floating label
  fadingStrokes = fadingStrokes.filter(item => {
    const progress = (now - item.startTime) / item.duration;
    if (progress >= 1) return false;
    const alpha = 1 - progress;
    item.strokes.forEach(s => drawSmoothStroke(s, '#38bdf8', 4.5, alpha * 0.75));
    if (item.label) {
      ctx.save();
      ctx.globalAlpha = alpha;
      ctx.font = '700 28px sans-serif';
      ctx.fillStyle = '#34d399';
      ctx.textAlign = 'center';
      ctx.fillText(item.label, rect.width / 2, rect.height / 2 + 10 - progress * 20);
      ctx.restore();
    }
    return true;
  });

  // 2. Pending multi-strokes (in Bopomofo mode awaiting next stroke)
  pendingStrokes.forEach(s => drawSmoothStroke(s, '#fbbf24', 5, 0.92));

  // 3. Active drawing stroke
  if (currentStroke.length > 0) {
    drawSmoothStroke(currentStroke, '#38bdf8', 5.5, 1);
  }

  requestAnimationFrame(renderLoop);
}

init();
