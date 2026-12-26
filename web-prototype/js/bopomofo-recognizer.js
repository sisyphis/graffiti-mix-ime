/**
 * Hybrid Handwritten Bopomofo Recognizer:
 * Supports BOTH natural multistroke writing AND Graffiti-style unistroke connected writing,
 * enhanced with Mandarin phonological context boosting.
 */
import {
  normalizeSingleStroke,
  normalizeMultiStroke,
  singleStrokeDistance,
  multiStrokeDistance,
  isTap,
  straightLineInfo,
  distanceToConfidence,
} from './stroke-utils.js';

export class BopomofoRecognizer {
  constructor(templateData) {
    this.rawData = templateData;
    this.singleTemplates = [];
    this.multiTemplates = [];
    this.categories = new Map();

    for (const item of templateData.symbols) {
      this.categories.set(item.label, item.category);
      if (item.label === '˙') continue; // handled via tap detection

      for (const uni of item.unistroke || []) {
        this.singleTemplates.push({
          label: item.label,
          category: item.category,
          norm: normalizeSingleStroke(uni),
          isUni: true,
        });
      }

      for (const multi of item.multistroke || []) {
        if (multi.length === 1) {
          this.singleTemplates.push({
            label: item.label,
            category: item.category,
            norm: normalizeSingleStroke(multi[0]),
            isUni: false,
          });
        } else if (multi.length > 1) {
          this.multiTemplates.push({
            label: item.label,
            category: item.category,
            norm: normalizeMultiStroke(multi),
            strokeCount: multi.length,
          });
        }
      }
    }
  }

  /**
   * Check whether a single just-finished stroke is an immediate zero-latency command
   * (Backspace ←, Return ↙, Space/1st-tone long swipe →, or Neutral tone tap ˙).
   */
  detectImmediateCommand(rawStroke, context = {}) {
    const tapThreshold = context.tapThreshold ?? 14;
    if (isTap(rawStroke, tapThreshold)) {
      if (context.hasSyllable) {
        return { type: 'CHAR', label: '˙', score: 0.98, topCandidates: [{ label: '˙', score: 0.98 }] };
      }
      return null;
    }

    const line = straightLineInfo(rawStroke);
    if (!line.isStraight) return null;

    const a = line.angleDeg;
    if (a >= 155 || a <= -155) {
      return { type: 'COMMAND', label: 'BACKSPACE', score: 0.98, topCandidates: [{ label: 'BACKSPACE', score: 0.98 }] };
    }
    if (a >= 118 && a <= 152 && line.straightDist >= 45) {
      return { type: 'COMMAND', label: 'RETURN', score: 0.96, topCandidates: [{ label: 'RETURN', score: 0.96 }] };
    }
    // Rightward swipe: distinguish 'ㄧ' (medial) vs 'SPACE' (1st tone / commit)
    if (a >= -20 && a <= 20) {
      const canUseYi = !context.expectedNextSet || context.expectedNextSet.has('ㄧ');
      const longSwipe = line.straightDist >= (context.spaceSwipeThreshold ?? 150);
      if (context.hasSyllable && (!canUseYi || longSwipe)) {
        return {
          type: 'COMMAND',
          label: 'SPACE',
          score: 0.96,
          topCandidates: canUseYi
            ? [{ label: 'SPACE', score: 0.96 }, { label: 'ㄧ', score: 0.85 }]
            : [{ label: 'SPACE', score: 0.96 }],
        };
      }
      if (!context.hasSyllable && longSwipe && !context.preferYiOnEmpty) {
        return {
          type: 'CHAR',
          label: 'ㄧ',
          score: 0.95,
          topCandidates: [{ label: 'ㄧ', score: 0.95 }, { label: 'SPACE', score: 0.82 }],
        };
      }
    }
    return null;
  }

  /**
   * Recognize 1 or more accumulated strokes into a Bopomofo symbol or tone.
   * @param {number[][][]} rawStrokes
   * @param {object} context - { expectedNextSet: Set<string>|null, hasSyllable: boolean, unistrokeOnly: boolean }
   */
  recognize(rawStrokes, context = {}) {
    if (!rawStrokes || rawStrokes.length === 0) return null;

    const expected = context.expectedNextSet || null;
    const hasSyllable = Boolean(context.hasSyllable);
    const unistrokeOnly = Boolean(context.unistrokeOnly);

    // Single-stroke special checks (tap, tones, straight commands)
    if (rawStrokes.length === 1) {
      const s = rawStrokes[0];
      if (isTap(s, context.tapThreshold ?? 14)) {
        return {
          type: 'CHAR',
          label: '˙',
          score: 0.98,
          topCandidates: [{ label: '˙', score: 0.98 }],
        };
      }

      const line = straightLineInfo(s);
      if (line.isStraight) {
        const a = line.angleDeg;
        if (a >= 155 || a <= -155) {
          return { type: 'COMMAND', label: 'BACKSPACE', score: 0.98, topCandidates: [{ label: 'BACKSPACE', score: 0.98 }] };
        }
        if (a >= -22 && a <= 22) {
          const canUseYi = !expected || expected.has('ㄧ');
          if (hasSyllable && !canUseYi) {
            return { type: 'COMMAND', label: 'SPACE', score: 0.97, topCandidates: [{ label: 'SPACE', score: 0.97 }] };
          }
          return {
            type: 'CHAR',
            label: 'ㄧ',
            score: 0.96,
            topCandidates: hasSyllable
              ? [{ label: 'ㄧ', score: 0.96 }, { label: 'SPACE', score: 0.88 }]
              : [{ label: 'ㄧ', score: 0.96 }],
          };
        }
        if (hasSyllable && a >= -68 && a <= -24) {
          return { type: 'CHAR', label: 'ˊ', score: 0.96, topCandidates: [{ label: 'ˊ', score: 0.96 }, { label: 'ㄑ', score: 0.5 }] };
        }
        if (hasSyllable && a >= 24 && a <= 68) {
          return { type: 'CHAR', label: 'ˋ', score: 0.96, topCandidates: [{ label: 'ˋ', score: 0.96 }, { label: 'ㄟ', score: 0.55 }] };
        }
        if (a >= 118 && a <= 154) {
          return { type: 'COMMAND', label: 'RETURN', score: 0.95, topCandidates: [{ label: 'RETURN', score: 0.95 }] };
        }
      }
    }

    const bestByLabel = new Map();

    if (rawStrokes.length === 1) {
      const normSingle = normalizeSingleStroke(rawStrokes[0]);
      for (const tpl of this.singleTemplates) {
        if (tpl.category === 'tone' && !hasSyllable) continue;
        let d = singleStrokeDistance(normSingle, tpl.norm);
        if (unistrokeOnly && !tpl.isUni) d += 0.01;
        d = this._applyContextBoost(d, tpl.label, tpl.category, expected, hasSyllable);
        const prev = bestByLabel.get(tpl.label);
        if (prev === undefined || d < prev) bestByLabel.set(tpl.label, d);
      }
    } else {
      const normMulti = normalizeMultiStroke(rawStrokes);
      for (const tpl of this.multiTemplates) {
        if (tpl.category === 'tone' && !hasSyllable) continue;
        let d = multiStrokeDistance(normMulti, tpl.norm);
        d = this._applyContextBoost(d, tpl.label, tpl.category, expected, hasSyllable);
        const prev = bestByLabel.get(tpl.label);
        if (prev === undefined || d < prev) bestByLabel.set(tpl.label, d);
      }
      // Also allow 2-stroke accidental split of a 1-stroke symbol with mild penalty
      const mergedSingle = normalizeSingleStroke(rawStrokes.flat());
      for (const tpl of this.singleTemplates) {
        if (tpl.category === 'tone') continue;
        let d = singleStrokeDistance(mergedSingle, tpl.norm) + 0.16;
        d = this._applyContextBoost(d, tpl.label, tpl.category, expected, hasSyllable);
        const prev = bestByLabel.get(tpl.label);
        if (prev === undefined || d < prev) bestByLabel.set(tpl.label, d);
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

  _applyContextBoost(distance, label, category, expectedNextSet, hasSyllable) {
    if (!hasSyllable && category === 'tone') {
      return distance + 0.35;
    }
    if (!expectedNextSet || expectedNextSet.size === 0) {
      return distance;
    }
    if (expectedNextSet.has(label)) {
      return distance * 0.80; // 20% soft boost for phonologically valid next symbol
    }
    // Slight penalty for phonologically invalid continuation, without hard-blocking
    return distance * 1.12;
  }
}
