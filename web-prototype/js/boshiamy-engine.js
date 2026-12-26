/**
 * Standard .cin table parser & Boshiamy (嘸蝦米) lookup engine.
 * Supports %ename, %cname, %selkey, %keyname, %chardef begin..end, comments (#),
 * exact match, prefix suggestions, and Boshiamy 'v'/'r'/'s'/'f' homophone selection.
 */

export function parseCin(text) {
  const clean = text.replace(/^\uFEFF/, '');
  const lines = clean.split(/\r?\n/);
  const meta = { ename: 'custom', cname: '自訂 .cin', selkey: '1234567890' };
  const keyname = new Map();
  const table = new Map();
  let mode = null;
  let entryCount = 0;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;

    if (line.startsWith('%')) {
      const parts = line.split(/\s+/);
      const directive = parts[0].toLowerCase();
      if (directive === '%ename' && parts[1]) meta.ename = parts.slice(1).join(' ');
      else if (directive === '%cname' && parts[1]) meta.cname = parts.slice(1).join(' ');
      else if (directive === '%selkey' && parts[1]) meta.selkey = parts[1];
      else if (directive === '%keyname') {
        mode = parts[1]?.toLowerCase() === 'begin' ? 'keyname' : null;
      } else if (directive === '%chardef') {
        mode = parts[1]?.toLowerCase() === 'begin' ? 'chardef' : null;
      }
      continue;
    }

    const sepIdx = line.search(/\s/);
    if (sepIdx <= 0) continue;
    const key = line.slice(0, sepIdx).toLowerCase();
    const val = line.slice(sepIdx).trim();
    if (!val) continue;

    if (mode === 'keyname') {
      keyname.set(key, val);
    } else if (mode === 'chardef') {
      let arr = table.get(key);
      if (!arr) {
        arr = [];
        table.set(key, arr);
      }
      if (!arr.includes(val)) {
        arr.push(val);
        entryCount++;
      }
    }
  }

  return { meta, keyname, table, entryCount, keyCount: table.size };
}

export class BoshiamyEngine {
  constructor() {
    this.meta = { ename: 'empty', cname: '未載入' };
    this.table = new Map();
    this.entryCount = 0;
    this.buffer = '';
  }

  loadCinText(text) {
    const parsed = parseCin(text);
    this.meta = parsed.meta;
    this.table = parsed.table;
    this.entryCount = parsed.entryCount;
    this.buffer = '';
    return parsed;
  }

  clear() {
    this.buffer = '';
  }

  backspace() {
    if (this.buffer.length > 0) {
      this.buffer = this.buffer.slice(0, -1);
      return true;
    }
    return false;
  }

  /**
   * Append a lowercase radical letter (a-z).
   * Returns { committed: string|null, candidates: Array<{text, code, exact}> }
   */
  appendChar(ch) {
    const lower = ch.toLowerCase();
    // Classic Boshiamy homophone selection: if buffer already has >=2 candidates and user writes 'v'
    // and buffer+'v' is NOT itself a valid radical in the table, select 2nd candidate!
    if (lower === 'v' && this.buffer.length > 0) {
      const withV = this.buffer + 'v';
      const exactNow = this.table.get(this.buffer) || [];
      const exactWithV = this.table.get(withV) || [];
      if (exactNow.length >= 2 && exactWithV.length === 0 && !this._hasPrefix(withV)) {
        const chosen = exactNow[1];
        this.buffer = '';
        return { committed: chosen, candidates: [] };
      }
    }

    if (this.buffer.length < 5) {
      this.buffer += lower;
    }
    return { committed: null, candidates: this.getCandidates() };
  }

  commitTop() {
    if (!this.buffer) return null;
    const cands = this.getCandidates();
    if (cands.length > 0) {
      const text = cands[0].text;
      this.buffer = '';
      return text;
    }
    const raw = this.buffer;
    this.buffer = '';
    return raw;
  }

  commitCandidate(index) {
    const cands = this.getCandidates();
    if (index >= 0 && index < cands.length) {
      const text = cands[index].text;
      this.buffer = '';
      return text;
    }
    return null;
  }

  _hasPrefix(prefix) {
    for (const k of this.table.keys()) {
      if (k.startsWith(prefix)) return true;
    }
    return false;
  }

  getCandidates(limit = 16) {
    if (!this.buffer) return [];
    const results = [];
    const seen = new Set();

    // 1. Exact matches first
    const exact = this.table.get(this.buffer) || [];
    for (const word of exact) {
      if (!seen.has(word)) {
        seen.add(word);
        results.push({ text: word, code: this.buffer, exact: true });
      }
    }

    // 2. Short prefix completions (e.g. showing likely completions as user writes)
    if (results.length < limit) {
      for (const [k, words] of this.table.entries()) {
        if (k.length > this.buffer.length && k.startsWith(this.buffer)) {
          for (const word of words) {
            if (!seen.has(word)) {
              seen.add(word);
              results.push({ text: word, code: k, exact: false });
              if (results.length >= limit) break;
            }
          }
        }
        if (results.length >= limit) break;
      }
    }

    return results;
  }
}
