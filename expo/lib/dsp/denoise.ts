import { breathe, FFT } from "./fft";

const N = 1024;
const HOP = 256;
const BINS = N / 2 + 1;
const OVER_SUBTRACT = 2;
const FLOOR = 0.1;
const REVERB_DELAY = 9; // frames, about 50 ms
const REVERB_AMOUNT = 0.18;

/**
 * Spectral noise gate plus a light late-reverb subtraction.
 * The noise profile is the average spectrum of the quietest stretches, which includes the silence before the first word.
 */
export async function denoise(
  x: Float32Array,
  onProgress?: (fraction: number) => void,
): Promise<Float32Array> {
  const length = x.length;
  const out = new Float32Array(length);
  const fft = new FFT(N);
  const win = new Float64Array(N);
  for (let i = 0; i < N; i++) win[i] = 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / N);
  const re = new Float64Array(N);
  const im = new Float64Array(N);

  // Rank half-overlapped frames by energy and keep the quietest tenth as the noise profile.
  const coarse = Math.floor((length - N) / (N / 2)) + 1;
  const noise = new Float64Array(BINS);
  if (coarse > 0) {
    const energies: { e: number; at: number }[] = [];
    for (let t = 0; t < coarse; t++) {
      const at = t * (N / 2);
      let e = 0;
      for (let i = 0; i < N; i++) e += x[at + i] * x[at + i];
      if (e > 1e-9) energies.push({ e, at });
    }
    energies.sort((a, b) => a.e - b.e);
    const take = Math.min(energies.length, Math.max(8, Math.min(400, Math.floor(energies.length * 0.1))));
    for (let q = 0; q < take; q++) {
      const at = energies[q].at;
      for (let i = 0; i < N; i++) re[i] = x[at + i] * win[i];
      im.fill(0);
      fft.transform(re, im);
      for (let k = 0; k < BINS; k++) noise[k] += (re[k] * re[k] + im[k] * im[k]) / take;
    }
    onProgress?.(0.05);
    await breathe();
  }

  const smooth = new Float64Array(BINS);
  const history = new Float64Array(REVERB_DELAY * BINS);
  const gain = new Float64Array(BINS);
  const prevGain = new Float64Array(BINS).fill(1);
  const frames = Math.ceil(length / HOP) + 3;
  const norm = 1 / 1.5;

  for (let t = 0; t < frames; t++) {
    const start = t * HOP - (N - HOP);
    for (let i = 0; i < N; i++) {
      const s = start + i;
      re[i] = s >= 0 && s < length ? x[s] * win[i] : 0;
    }
    im.fill(0);
    fft.transform(re, im);

    const slot = (t % REVERB_DELAY) * BINS;
    for (let k = 0; k < BINS; k++) {
      const p = re[k] * re[k] + im[k] * im[k];
      const ps = t === 0 ? p : 0.5 * smooth[k] + 0.5 * p;
      smooth[k] = ps;
      const late = REVERB_AMOUNT * history[slot + k];
      history[slot + k] = ps;
      const gate = Math.sqrt(Math.max(0, 1 - (OVER_SUBTRACT * noise[k]) / (ps + 1e-12)));
      const dry = Math.max(0.35, 1 - (0.8 * late) / (ps + 1e-12));
      gain[k] = Math.max(FLOOR, gate) * dry;
    }
    for (let k = 0; k < BINS; k++) {
      const lo = gain[k > 0 ? k - 1 : k];
      const hi = gain[k < BINS - 1 ? k + 1 : k];
      // Gains open at once and close slowly, which keeps the gate from chirping.
      const g = Math.max(0.25 * lo + 0.5 * gain[k] + 0.25 * hi, prevGain[k] * 0.85);
      prevGain[k] = g;
      re[k] *= g;
      im[k] *= g;
    }
    for (let k = 1; k < N / 2; k++) {
      re[N - k] = re[k];
      im[N - k] = -im[k];
    }
    fft.transform(re, im, true);
    for (let i = 0; i < N; i++) {
      const s = start + i;
      if (s >= 0 && s < length) out[s] += re[i] * win[i] * norm;
    }
    if ((t & 31) === 0) {
      onProgress?.(0.05 + (0.95 * t) / frames);
      await breathe();
    }
  }
  onProgress?.(1);
  return out;
}
