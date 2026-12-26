/**
 * Bopomofo (注音) Syllable Composer & Multi-syllable Phrase Engine.
 * Enforces Mandarin syllable structure [Initial][Medial][Final][Tone],
 * computes exact phonologically valid next symbols for recognizer boosting,
 * and ranks multi-syllable phrase & single-character candidates.
 */

export const INITIALS = new Set('ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙ'.split(''));
export const MEDIALS = new Set('ㄧㄨㄩ'.split(''));
export const FINALS = new Set('ㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦ'.split(''));
export const TONES = new Set(['ˊ', 'ˇ', 'ˋ', '˙']);

export class BopomofoComposer {
  constructor(dictData) {
    this.chars = dictData.chars || {};
    this.phrases = dictData.phrases || {};
    this.allSyllables = Object.keys(this.chars);
    this.syllableSet = new Set(this.allSyllables);
    this.userFreq = new Map(); // learned frequency boost

    // Multi-syllable buffer: completed syllables + current in-progress syllable slots
    this.completedSyllables = [];
    this.current = { initial: '', medial: '', final: '', tone: '' };
  }

  hasBuffer() {
    return this.completedSyllables.length > 0 || this.currentBase().length > 0;
  }

  hasCurrentSyllable() {
    return this.currentBase().length > 0;
  }

  currentBase() {
    return this.current.initial + this.current.medial + this.current.final;
  }

  currentFull() {
    return this.currentBase() + this.current.tone;
  }

  displayString() {
    const parts = [...this.completedSyllables];
    const cur = this.currentFull();
    if (cur) parts.push(cur);
    return parts.join(' ');
  }

  clear() {
    this.completedSyllables = [];
    this.current = { initial: '', medial: '', final: '', tone: '' };
  }

  /**
   * Compute the exact set of phonologically valid next Bopomofo symbols
   * given the current partial syllable, based on real syllables in bopomofo_dict.json.
   */
  getValidNextSymbols() {
    const base = this.currentBase();
    const valid = new Set();

    if (!base) {
      for (const s of INITIALS) valid.add(s);
      for (const s of MEDIALS) valid.add(s);
      for (const s of FINALS) valid.add(s);
      return valid;
    }

    // Check which continuations produce a valid syllable prefix or complete syllable
    for (const syl of this.allSyllables) {
      if (syl.startsWith(base)) {
        const rest = syl.slice(base.length);
        if (rest.length > 0) {
          valid.add(rest[0]);
        }
      }
    }
    return valid;
  }

  /**
   * Add a recognized Bopomofo symbol or tone.
   * Returns { changed: boolean }
   */
  addSymbol(sym) {
    if (INITIALS.has(sym)) {
      if (this.currentBase().length > 0 && (this.current.medial || this.current.final)) {
        // Auto-finalize previous syllable as 1st tone if it's a valid reading
        if (this.syllableSet.has(this.currentBase())) {
          this.completedSyllables.push(this.currentBase());
          this.current = { initial: sym, medial: '', final: '', tone: '' };
          return { changed: true };
        }
      }
      this.current.initial = sym;
      return { changed: true };
    }

    if (MEDIALS.has(sym)) {
      this.current.medial = sym;
      return { changed: true };
    }

    if (FINALS.has(sym)) {
      this.current.final = sym;
      return { changed: true };
    }

    if (TONES.has(sym)) {
      const base = this.currentBase();
      if (!base) return { changed: false };
      const full = base + sym;
      if (this.syllableSet.has(full)) {
        this.completedSyllables.push(full);
        this.current = { initial: '', medial: '', final: '', tone: '' };
        return { changed: true };
      }
      // Keep tone attached even if rare, so user can fix via chip bar
      this.current.tone = sym;
      return { changed: true };
    }

    return { changed: false };
  }

  /**
   * Replace the most recently added symbol (used by Top-3 stroke disambiguation chips).
   */
  replaceLastSymbol(newSym) {
    // If current is empty and we just finalized a syllable, reopen it
    if (!this.currentBase() && this.completedSyllables.length > 0) {
      const prev = this.completedSyllables.pop();
      this._loadIntoCurrent(prev);
      if (this.current.tone) {
        this.current.tone = '';
      } else if (this.current.final) {
        this.current.final = '';
      } else if (this.current.medial) {
        this.current.medial = '';
      } else if (this.current.initial) {
        this.current.initial = '';
      }
      return this.addSymbol(newSym);
    }

    if (this.current.tone) this.current.tone = '';
    else if (this.current.final) this.current.final = '';
    else if (this.current.medial) this.current.medial = '';
    else if (this.current.initial) this.current.initial = '';

    return this.addSymbol(newSym);
  }

  /**
   * Handle Space / 1st-tone gesture (→):
   * - If current syllable has symbols and is a valid 1st-tone syllable, finalize it!
   * - Otherwise if we have completed syllables, commit the top candidate!
   */
  handleSpace() {
    const base = this.currentBase();
    if (base) {
      if (this.syllableSet.has(base)) {
        this.completedSyllables.push(base);
        this.current = { initial: '', medial: '', final: '', tone: '' };
        return { action: 'FINALIZED_FIRST_TONE', committed: null };
      }
      // If current has a partial reading that matches a single char directly, finalize
      const cands = this.getCandidates();
      if (cands.length > 0) {
        return { action: 'COMMIT', committed: this.commitCandidate(0) };
      }
      return { action: 'NONE', committed: null };
    }

    if (this.completedSyllables.length > 0) {
      return { action: 'COMMIT', committed: this.commitCandidate(0) };
    }
    return { action: 'PASSTHROUGH_SPACE', committed: ' ' };
  }

  backspace() {
    if (this.current.tone) { this.current.tone = ''; return true; }
    if (this.current.final) { this.current.final = ''; return true; }
    if (this.current.medial) { this.current.medial = ''; return true; }
    if (this.current.initial) { this.current.initial = ''; return true; }
    if (this.completedSyllables.length > 0) {
      const prev = this.completedSyllables.pop();
      this._loadIntoCurrent(prev);
      // Remove its last element (tone or final/medial/initial)
      if (this.current.tone) this.current.tone = '';
      else if (this.current.final) this.current.final = '';
      else if (this.current.medial) this.current.medial = '';
      else this.current.initial = '';
      return true;
    }
    return false;
  }

  _loadIntoCurrent(syl) {
    this.current = { initial: '', medial: '', final: '', tone: '' };
    for (const ch of syl) {
      if (INITIALS.has(ch)) this.current.initial = ch;
      else if (MEDIALS.has(ch)) this.current.medial = ch;
      else if (FINALS.has(ch)) this.current.final = ch;
      else if (TONES.has(ch)) this.current.tone = ch;
    }
  }

  /**
   * Return ranked candidates:
   * 1. Multi-syllable phrase matches (longest prefix first)
   * 2. Single-character matches for first/active syllable
   */
  getCandidates(limit = 24) {
    const seq = [...this.completedSyllables];
    const cur = this.currentFull();
    if (cur) seq.push(cur);
    if (seq.length === 0) return [];

    const results = [];
    const seen = new Set();

    // 1. Multi-syllable phrases (longest match first, from len down to 2)
    for (let len = Math.min(seq.length, 4); len >= 2; len--) {
      const key = seq.slice(0, len).join(' ');
      const phrases = this.phrases[key];
      if (phrases) {
        for (const p of phrases) {
          if (!seen.has(p)) {
            seen.add(p);
            results.push({ text: p, consumeCount: len, isPhrase: true });
          }
        }
      }
    }

    // 2. Single-character matches for seq[0]
    const first = seq[0];
    const exactChars = this.chars[first];
    if (exactChars) {
      const sorted = [...exactChars].sort((a, b) => (this.userFreq.get(b) || 0) - (this.userFreq.get(a) || 0));
      for (const ch of sorted) {
        if (!seen.has(ch)) {
          seen.add(ch);
          results.push({ text: ch, consumeCount: 1, isPhrase: false });
          if (results.length >= limit) break;
        }
      }
    } else if (this.completedSyllables.length === 0 && cur) {
      // Partial syllable preview: show chars whose syllable starts with current base (e.g. before tone is written)
      for (const tone of ['', 'ˊ', 'ˇ', 'ˋ', '˙']) {
        const list = this.chars[cur + tone];
        if (!list) continue;
        for (const ch of list.slice(0, 5)) {
          if (!seen.has(ch)) {
            seen.add(ch);
            results.push({ text: ch, consumeCount: 1, isPhrase: false, previewTone: tone || 'ˉ' });
            if (results.length >= limit) break;
          }
        }
        if (results.length >= limit) break;
      }
    }

    return results.slice(0, limit);
  }

  commitCandidate(index) {
    const cands = this.getCandidates();
    if (index < 0 || index >= cands.length) return null;
    const picked = cands[index];
    this.userFreq.set(picked.text, (this.userFreq.get(picked.text) || 0) + 1);

    let toConsume = picked.consumeCount;
    while (toConsume > 0 && this.completedSyllables.length > 0) {
      this.completedSyllables.shift();
      toConsume--;
    }
    if (toConsume > 0) {
      this.current = { initial: '', medial: '', final: '', tone: '' };
    }
    return picked.text;
  }
}
