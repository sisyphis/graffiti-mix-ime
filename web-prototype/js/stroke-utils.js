/**
 * Shared geometric & stroke processing utilities.
 * Designed for 1:1 algorithmic parity with Kotlin StrokeUtils.kt.
 */

export const RESAMPLE_N = 32;
export const MULTI_RESAMPLE_N = 16;

export function dist(a, b) {
  const dx = a[0] - b[0];
  const dy = a[1] - b[1];
  return Math.hypot(dx, dy);
}

export function pathLength(pts) {
  let total = 0;
  for (let i = 1; i < pts.length; i++) {
    total += dist(pts[i - 1], pts[i]);
  }
  return total;
}

export function boundingBox(pts) {
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  for (const [x, y] of pts) {
    if (x < minX) minX = x;
    if (x > maxX) maxX = x;
    if (y < minY) minY = y;
    if (y > maxY) maxY = y;
  }
  return {
    minX, maxX, minY, maxY,
    width: Math.max(0, maxX - minX),
    height: Math.max(0, maxY - minY),
  };
}

export function resample(rawPts, n = RESAMPLE_N) {
  if (!rawPts || rawPts.length === 0) return [];
  if (rawPts.length === 1) return Array.from({ length: n }, () => [rawPts[0][0], rawPts[0][1]]);

  const pts = rawPts.map(p => [p[0], p[1]]);
  const totalLen = pathLength(pts);
  if (totalLen < 1e-6) {
    return Array.from({ length: n }, () => [pts[0][0], pts[0][1]]);
  }

  const interval = totalLen / (n - 1);
  const newPts = [pts[0]];
  let accum = 0;

  let i = 1;
  while (i < pts.length) {
    const d = dist(pts[i - 1], pts[i]);
    if (accum + d >= interval && d > 1e-9) {
      const t = (interval - accum) / d;
      const qx = pts[i - 1][0] + t * (pts[i][0] - pts[i - 1][0]);
      const qy = pts[i - 1][1] + t * (pts[i][1] - pts[i - 1][1]);
      const q = [qx, qy];
      newPts.push(q);
      pts.splice(i, 0, q);
      accum = 0;
      i++;
    } else {
      accum += d;
      i++;
    }
  }
  while (newPts.length < n) {
    newPts.push([pts[pts.length - 1][0], pts[pts.length - 1][1]]);
  }
  return newPts.slice(0, n);
}

/**
 * Normalize single stroke preserving aspect ratio and orientation (NO rotation).
 * Returns { points, aspect, startDir, endDir, closure }
 */
export function normalizeSingleStroke(rawPts, n = RESAMPLE_N) {
  const resampled = resample(rawPts, n);
  const bb = boundingBox(resampled);
  const scale = Math.max(bb.width, bb.height, 1e-5);
  const cx = (bb.minX + bb.maxX) / 2;
  const cy = (bb.minY + bb.maxY) / 2;

  const points = resampled.map(([x, y]) => [(x - cx) / scale, (y - cy) / scale]);
  const k = Math.min(4, points.length - 1);
  const sdx = points[k][0] - points[0][0];
  const sdy = points[k][1] - points[0][1];
  const sLen = Math.hypot(sdx, sdy) || 1;
  const startDir = [sdx / sLen, sdy / sLen];

  const last = points.length - 1;
  const edx = points[last][0] - points[last - k][0];
  const edy = points[last][1] - points[last - k][1];
  const eLen = Math.hypot(edx, edy) || 1;
  const endDir = [edx / eLen, edy / eLen];

  const closure = dist(points[0], points[last]);
  const aspect = bb.width / Math.max(bb.height, 1e-3);

  return { points, aspect, startDir, endDir, closure };
}

/**
 * Normalize multiple strokes together in one shared bounding box (preserving relative positions).
 */
export function normalizeMultiStroke(rawStrokes, perStrokeN = MULTI_RESAMPLE_N) {
  const allPts = rawStrokes.flat();
  const bb = boundingBox(allPts);
  const scale = Math.max(bb.width, bb.height, 1e-5);
  const cx = (bb.minX + bb.maxX) / 2;
  const cy = (bb.minY + bb.maxY) / 2;

  const strokes = rawStrokes.map(s => {
    const r = resample(s, perStrokeN);
    return r.map(([x, y]) => [(x - cx) / scale, (y - cy) / scale]);
  });

  return {
    strokes,
    flatPoints: strokes.flat(),
    strokeCount: strokes.length,
    aspect: bb.width / Math.max(bb.height, 1e-3),
  };
}

export function isTap(rawPts, tapThreshold = 14) {
  if (!rawPts || rawPts.length === 0) return false;
  const bb = boundingBox(rawPts);
  const len = pathLength(rawPts);
  return len < tapThreshold && Math.max(bb.width, bb.height) < tapThreshold;
}

export function straightLineInfo(rawPts) {
  if (!rawPts || rawPts.length < 2) {
    return { isStraight: false, linearity: 0, angleDeg: 0, length: 0, dx: 0, dy: 0 };
  }
  const len = pathLength(rawPts);
  const start = rawPts[0];
  const end = rawPts[rawPts.length - 1];
  const dx = end[0] - start[0];
  const dy = end[1] - start[1];
  const straightDist = Math.hypot(dx, dy);
  const linearity = len > 1e-5 ? straightDist / len : 0;
  // Angle in degrees: 0 = right, 90 = down, -90 = up, 180/-180 = left
  const angleDeg = (Math.atan2(dy, dx) * 180) / Math.PI;
  return {
    isStraight: linearity >= 0.88 && straightDist >= 18,
    linearity,
    angleDeg,
    length: len,
    straightDist,
    dx,
    dy,
  };
}

/**
 * Orientation-sensitive single-stroke distance combining path distance,
 * start/end direction cosine penalty, closure similarity, and mild aspect penalty.
 */
export function singleStrokeDistance(a, b) {
  const n = Math.min(a.points.length, b.points.length);
  let pathSum = 0;
  for (let i = 0; i < n; i++) {
    pathSum += dist(a.points[i], b.points[i]);
  }
  const pathDist = pathSum / n;

  const startCos = a.startDir[0] * b.startDir[0] + a.startDir[1] * b.startDir[1];
  const endCos = a.endDir[0] * b.endDir[0] + a.endDir[1] * b.endDir[1];
  const dirPenalty = (1 - startCos) * 0.085 + (1 - endCos) * 0.085;

  const closurePenalty = Math.abs(a.closure - b.closure) * 0.09;
  const aspectPenalty = Math.min(Math.abs(Math.log((a.aspect + 0.15) / (b.aspect + 0.15))), 1.5) * 0.04;

  return pathDist + dirPenalty + closurePenalty + aspectPenalty;
}

/**
 * Point-cloud greedy matching distance ($P-style) for multi-stroke tolerance
 * against alternate stroke orders.
 */
function cloudDistance(ptsA, ptsB) {
  const n = ptsA.length;
  const m = ptsB.length;
  if (n === 0 || m === 0) return 10;

  let sumA = 0;
  for (let i = 0; i < n; i++) {
    let best = Infinity;
    for (let j = 0; j < m; j++) {
      const d = dist(ptsA[i], ptsB[j]);
      if (d < best) best = d;
    }
    sumA += best;
  }

  let sumB = 0;
  for (let j = 0; j < m; j++) {
    let best = Infinity;
    for (let i = 0; i < n; i++) {
      const d = dist(ptsB[j], ptsA[i]);
      if (d < best) best = d;
    }
    sumB += best;
  }

  return 0.5 * (sumA / n + sumB / m);
}

/**
 * Ordered stroke-by-stroke distance when stroke counts match.
 */
function orderedMultiDistance(strokesA, strokesB) {
  let total = 0;
  for (let s = 0; s < strokesA.length; s++) {
    const a = strokesA[s];
    const b = strokesB[s];
    const n = Math.min(a.length, b.length);
    let dSum = 0;
    for (let i = 0; i < n; i++) {
      dSum += dist(a[i], b[i]);
    }
    total += dSum / n;
  }
  return total / strokesA.length;
}

/**
 * Hybrid multi-stroke distance: combines ordered stroke distance (when count matches)
 * with bidirectional point-cloud distance (so writing strokes in reverse order still works!).
 */
export function multiStrokeDistance(normA, normB) {
  const cloud = cloudDistance(normA.flatPoints, normB.flatPoints);
  if (normA.strokeCount === normB.strokeCount) {
    const ordered = orderedMultiDistance(normA.strokes, normB.strokes);
    // Favor whichever is better while still retaining direction awareness
    return Math.min(ordered * 0.72 + cloud * 0.28, cloud * 1.15);
  }
  // Stroke count mismatch penalty
  const countDiff = Math.abs(normA.strokeCount - normB.strokeCount);
  return cloud + 0.14 * countDiff;
}

export function distanceToConfidence(d) {
  return Math.max(0, Math.min(1, Math.exp(-2.2 * d)));
}
