import { FFT, nextPow2 } from "./fft";

const DECIMATE = 4;
const SEARCH_SECONDS = 20;

function prepare(x: Float32Array, count: number): Float64Array {
  const out = new Float64Array(count);
  let prev = 0;
  for (let i = 0; i < count; i++) {
    let sum = 0;
    const base = i * DECIMATE;
    for (let j = 0; j < DECIMATE; j++) sum += x[base + j];
    const v = sum / DECIMATE;
    // First difference whitens the signal, so the correlation peak is narrow.
    out[i] = v - prev;
    prev = v;
  }
  return out;
}

/**
 * Finds where the beat (`ref`) starts inside the recording (`mic`), in samples.
 * A positive lag means the beat is heard `lag` samples after the recording began.
 */
export function findLag(ref: Float32Array, mic: Float32Array, sampleRate: number): { lag: number; confidence: number } {
  const limit = sampleRate * SEARCH_SECONDS;
  const m = Math.floor(Math.min(mic.length, limit) / DECIMATE);
  const r = Math.floor(Math.min(ref.length, limit) / DECIMATE);
  if (m < 64 || r < 64) return { lag: 0, confidence: 0 };

  const n = nextPow2(m + r);
  const fft = new FFT(n);
  const aRe = new Float64Array(n);
  const aIm = new Float64Array(n);
  const bRe = new Float64Array(n);
  const bIm = new Float64Array(n);
  aRe.set(prepare(mic, m));
  bRe.set(prepare(ref, r));
  fft.transform(aRe, aIm);
  fft.transform(bRe, bIm);
  for (let i = 0; i < n; i++) {
    const re = aRe[i] * bRe[i] + aIm[i] * bIm[i];
    const im = aIm[i] * bRe[i] - aRe[i] * bIm[i];
    aRe[i] = re;
    aIm[i] = im;
  }
  fft.transform(aRe, aIm, true);

  const rate = sampleRate / DECIMATE;
  const minLag = -Math.floor(0.1 * rate);
  const maxLag = Math.min(Math.floor(3 * rate), m - 1);
  let best = 0;
  let bestAbs = -1;
  let total = 0;
  let count = 0;
  for (let l = minLag; l <= maxLag; l++) {
    const v = Math.abs(aRe[l < 0 ? n + l : l]);
    total += v;
    count++;
    if (v > bestAbs) {
      bestAbs = v;
      best = l;
    }
  }
  const confidence = bestAbs / (total / count + 1e-12);

  // Refine to the sample around the coarse answer.
  const span = Math.min(ref.length, sampleRate * 10);
  let fine = best * DECIMATE;
  let fineAbs = -1;
  for (let l = best * DECIMATE - DECIMATE; l <= best * DECIMATE + DECIMATE; l++) {
    let sum = 0;
    const start = Math.max(0, -l);
    const end = Math.min(span, mic.length - l);
    for (let i = start; i < end; i++) sum += mic[i + l] * ref[i];
    const v = Math.abs(sum);
    if (v > fineAbs) {
      fineAbs = v;
      fine = l;
    }
  }
  return { lag: fine, confidence };
}
