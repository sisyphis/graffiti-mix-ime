/**
 * Palm OS Graffiti 1 orientation-sensitive unistroke recognizer.
 * Supports full-width single pad across modes: ENGLISH, NUMBER, PUNCTUATION, BOSHIAMY.
 */
import {
  normalizeSingleStroke,
  singleStrokeDistance,
  isTap,
  straightLineInfo,
  distanceToConfidence,
} from './stroke-utils.js';

export class GraffitiRecognizer {
  constructor(templateData) {
    this.rawData = templateData;
    this.letterTemplates = this._compile(templateData.letters);
    this.numberTemplates = this._compile(templateData.numbers);
    this.punctTemplates = this._compile(templateData.punctuation);
  }

  _compile(list) {
    const out = [];
    for (const item of list) {
      for (const variant of item.variants) {
        out.push({
          label: item.label,
          norm: normalizeSingleStroke(variant),
        });
      }
    }
    return out;
  }

  /**
   * Recognize a single stroke in the given mode.
   * @param {number[][]} rawPoints - [[x, y], ...]
   * @param {'ENGLISH'|'NUMBER'|'PUNCTUATION'|'BOSHIAMY'} mode
   * @param {object} opts - { tapThreshold }
   */
  recognize(rawPoints, mode = 'ENGLISH', opts = {}) {
    const tapThreshold = opts.tapThreshold ?? 14;
    if (!rawPoints || rawPoints.length === 0) return null;

    // 1. Tap detection -> Punctuation shift (or '.' if already in PUNCTUATION mode)
    if (isTap(rawPoints, tapThreshold)) {
      if (mode === 'PUNCTUATION') {
        return {
          type: 'CHAR',
          label: '.',
          score: 0.99,
          topCandidates: [{ label: '.', score: 0.99 }],
        };
      }
      return {
        type: 'TAP',
        label: 'PUNCT',
        score: 0.99,
        topCandidates: [{ label: 'PUNCT', score: 0.99 }],
      };
    }

    // 2. Straight-line fast path for high-precision Palm OS Graffiti 1 commands & lines
    const line = straightLineInfo(rawPoints);
    if (line.isStraight) {
      const a = line.angleDeg; // 0=right, 90=down, -90=up, ±180=left

      if (mode === 'PUNCTUATION') {
        if (a >= -25 && a <= 25) return this._res('CHAR', '-', 0.97);
        if (a >= 155 || a <= -155) return this._res('COMMAND', 'BACKSPACE', 0.97);
        if (a >= 65 && a <= 115) return this._res('CHAR', '!', 0.97);
        if (a >= -115 && a <= -65) return this._res('CHAR', "'", 0.97);
        if (a > 115 && a < 155) return this._res('CHAR', ',', 0.96);
        if (a > -65 && a < -25) return this._res('CHAR', '/', 0.96);
        if (a > 25 && a < 65) return this._res('CHAR', '\\', 0.96);
      } else {
        if (a >= -25 && a <= 25) return this._res('COMMAND', 'SPACE', 0.98);
        if (a >= 155 || a <= -155) return this._res('COMMAND', 'BACKSPACE', 0.98);
        if (a >= -115 && a <= -65) return this._res('COMMAND', 'SHIFT', 0.97);
        if (a >= 118 && a <= 155) return this._res('COMMAND', 'RETURN', 0.97);
        if (a >= 68 && a <= 112) {
          const ch = mode === 'NUMBER' ? '1' : 'I';
          return this._res('CHAR', ch, 0.97);
        }
      }
    }

    // 3. Directional template matching
    const pool =
      mode === 'NUMBER'
        ? this.numberTemplates
        : mode === 'PUNCTUATION'
          ? this.punctTemplates
          : this.letterTemplates;

    const normInput = normalizeSingleStroke(rawPoints);
    const bestByLabel = new Map();

    for (const tpl of pool) {
      const d = singleStrokeDistance(normInput, tpl.norm);
      const prev = bestByLabel.get(tpl.label);
      if (prev === undefined || d < prev) {
        bestByLabel.set(tpl.label, d);
      }
    }

    const ranked = Array.from(bestByLabel.entries())
      .map(([label, d]) => ({ label, distance: d, score: distanceToConfidence(d) }))
      .sort((a, b) => a.distance - b.distance);

    const best = ranked[0];
    return {
      type: 'CHAR',
      label: best.label,
      score: best.score,
      distance: best.distance,
      topCandidates: ranked.slice(0, 5),
    };
  }

  _res(type, label, score) {
    return {
      type,
      label,
      score,
      topCandidates: [{ label, score }],
    };
  }
}
