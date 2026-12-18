import { breathe, FFT } from "./fft";

const N = 1024;
const HOP = 512;
const BINS = N / 2 + 1;
const TAPS = 8;
const WARM_SECONDS = 20;
const MIN_TRUST = 0.06;

/**
 * Removes the beat that leaked from the phone speaker into the microphone.
 * `ref` is the beat already lined up with `mic` (same length, same timeline).
 * A normalised LMS filter per frequency band learns the speaker-to-microphone path and subtracts its estimate.
 */
export async function cancelLeak(
  mic: Float32Array,
  ref: Float32Array,
  sampleRate: number,
  onProgress?: (fraction: number) => void,
): Promise<Float32Array> {
  const length = mic.length;
  const out = new Float32Array(length);
  const fft = new FFT(N);
  const win = new Float64Array(N);
  for (let i = 0; i < N; i++) win[i] = Math.sin((Math.PI * i) / N);

  const wRe = new Float64Array(TAPS * BINS);
  const wIm = new Float64Array(TAPS * BINS);
  const hRe = new Float64Array(TAPS * BINS);
  const hIm = new Float64Array(TAPS * BINS);
  const xRe = new Float64Array(N);
  const xIm = new Float64Array(N);
  const yRe = new Float64Array(N);
  const yIm = new Float64Array(N);
  const estRe = new Float64Array(BINS);
  const estIm = new Float64Array(BINS);
  const power = new Float64Array(BINS);
  // Smoothed powers of the estimate and of what is left, per band: their ratio says how much of the band is beat.
  const estPow = new Float64Array(BINS);
  const errPow = new Float64Array(BINS);
  const floor = new Float64Array(BINS);
  const trust = new Float64Array(BINS).fill(1);
  const offs = new Int32Array(TAPS);
  const frames = Math.ceil(length / HOP) + 1;

  async function pass(frameCount: number, mu: number, write: boolean, from: number, to: number) {
    hRe.fill(0);
    hIm.fill(0);
    let pos = 0;
    for (let t = 0; t < frameCount; t++) {
      const start = t * HOP - HOP;
      for (let i = 0; i < N; i++) {
        const s = start + i;
        const inside = s >= 0 && s < length;
        xRe[i] = inside ? ref[s] * win[i] : 0;
        yRe[i] = inside ? mic[s] * win[i] : 0;
      }
      xIm.fill(0);
      yIm.fill(0);
      fft.transform(xRe, xIm);
      fft.transform(yRe, yIm);

      pos = (pos + 1) % TAPS;
      const slot = pos * BINS;
      for (let k = 0; k < BINS; k++) {
        hRe[slot + k] = xRe[k];
        hIm[slot + k] = xIm[k];
      }
      for (let l = 0; l < TAPS; l++) offs[l] = ((pos - l + TAPS) % TAPS) * BINS;

      estRe.fill(0);
      estIm.fill(0);
      power.set(floor);
      for (let l = 0; l < TAPS; l++) {
        const o = offs[l];
        const wo = l * BINS;
        for (let k = 0; k < BINS; k++) {
          const xr = hRe[o + k];
          const xi = hIm[o + k];
          const wr = wRe[wo + k];
          const wi = wIm[wo + k];
          estRe[k] += wr * xr - wi * xi;
          estIm[k] += wr * xi + wi * xr;
          power[k] += xr * xr + xi * xi;
        }
      }
      for (let k = 0; k < BINS; k++) {
        yRe[k] -= estRe[k];
        yIm[k] -= estIm[k];
        const s2 = estRe[k] * estRe[k] + estIm[k] * estIm[k];
        const e2 = yRe[k] * yRe[k] + yIm[k] * yIm[k];
        estPow[k] = 0.9 * estPow[k] + 0.1 * s2;
        errPow[k] = 0.9 * errPow[k] + 0.1 * e2;
        // While a voice fills the band the filter learns slowly, so it never learns to cancel the voice.
        trust[k] = Math.max(MIN_TRUST, estPow[k] / (estPow[k] + errPow[k] + 1e-12));
      }
      for (let l = 0; l < TAPS; l++) {
        const o = offs[l];
        const wo = l * BINS;
        for (let k = 0; k < BINS; k++) {
          const g = (mu * trust[k]) / power[k];
          const xr = hRe[o + k];
          const xi = hIm[o + k];
          const er = yRe[k];
          const ei = yIm[k];
          wRe[wo + k] += g * (er * xr + ei * xi);
          wIm[wo + k] += g * (ei * xr - er * xi);
        }
      }

      if (write) {
        // What the linear filter leaves behind is turned down where the beat still dominates the band.
        for (let k = 0; k < BINS; k++) {
          const e2 = yRe[k] * yRe[k] + yIm[k] * yIm[k];
          const s2 = estRe[k] * estRe[k] + estIm[k] * estIm[k];
          const gain = Math.max(0.2, e2 / (e2 + 0.1 * s2 + 1e-12));
          yRe[k] *= gain;
          yIm[k] *= gain;
        }
        for (let k = 1; k < N / 2; k++) {
          yRe[N - k] = yRe[k];
          yIm[N - k] = -yIm[k];
        }
        fft.transform(yRe, yIm, true);
        for (let i = 0; i < N; i++) {
          const s = start + i;
          if (s >= 0 && s < length) out[s] += yRe[i] * win[i];
        }
      }
      if ((t & 15) === 0) {
        onProgress?.(from + ((to - from) * t) / frameCount);
        await breathe();
      }
    }
  }

  // A band where the beat is momentarily silent must not be normalised by that silence, or the filter would chase
  // the voice. Each band's floor is its own average beat power.
  let totalPower = 0;
  for (let t = 0; t < frames; t += 2) {
    const start = t * HOP - HOP;
    for (let i = 0; i < N; i++) {
      const s = start + i;
      xRe[i] = s >= 0 && s < length ? ref[s] * win[i] : 0;
    }
    xIm.fill(0);
    fft.transform(xRe, xIm);
    for (let k = 0; k < BINS; k++) floor[k] += xRe[k] * xRe[k] + xIm[k] * xIm[k];
    if ((t & 62) === 0) await breathe();
  }
  const counted = Math.ceil(frames / 2);
  for (let k = 0; k < BINS; k++) totalPower += floor[k] / counted;
  for (let k = 0; k < BINS; k++) floor[k] = (TAPS * floor[k]) / counted + (1e-4 * totalPower) / BINS + 1e-9;

  const warm = Math.min(frames, Math.ceil((WARM_SECONDS * sampleRate) / HOP));
  await pass(warm, 0.5, false, 0, 0.1);
  await pass(warm, 0.5, false, 0.1, 0.2);
  await pass(frames, 0.25, true, 0.2, 1);
  onProgress?.(1);
  return out;
}
