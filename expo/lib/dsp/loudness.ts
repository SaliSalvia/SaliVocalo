import { breathe } from "./fft";
import { Biquad } from "./vocalChain";

/** The two K-weighting filters of ITU-R BS.1770, designed for any sample rate. */
function kWeighting(sampleRate: number): [Biquad, Biquad] {
  const f0 = 1681.974450955533;
  const gain = 3.999843853973347;
  const q = 0.7071752369554196;
  const k = Math.tan((Math.PI * f0) / sampleRate);
  const vh = Math.pow(10, gain / 20);
  const vb = Math.pow(vh, 0.4996667741545416);
  const a0 = 1 + k / q + k * k;
  const shelf = Biquad.custom(
    (vh + (vb * k) / q + k * k) / a0,
    (2 * (k * k - vh)) / a0,
    (vh - (vb * k) / q + k * k) / a0,
    (2 * (k * k - 1)) / a0,
    (1 - k / q + k * k) / a0,
  );
  const f1 = 38.13547087602444;
  const q1 = 0.5003270373238773;
  const k1 = Math.tan((Math.PI * f1) / sampleRate);
  const d = 1 + k1 / q1 + k1 * k1;
  const high = Biquad.custom(1, -2, 1, (2 * (k1 * k1 - 1)) / d, (1 - k1 / q1 + k1 * k1) / d);
  return [shelf, high];
}

/** Integrated loudness in LUFS (ITU-R BS.1770 / EBU R128 gating). Returns -Infinity for silence. */
export function integratedLufs(channels: Float32Array[], sampleRate: number): number {
  const step = Math.round(sampleRate * 0.1);
  const length = channels[0].length;
  const steps = Math.floor(length / step);
  if (steps < 4) return -Infinity;
  const sums = new Float64Array(steps);
  for (const channel of channels) {
    const [shelf, high] = kWeighting(sampleRate);
    for (let s = 0; s < steps; s++) {
      let acc = 0;
      const base = s * step;
      for (let i = 0; i < step; i++) {
        const y = high.step(shelf.step(channel[base + i]));
        acc += y * y;
      }
      sums[s] += acc;
    }
  }
  const blocks = steps - 3;
  const power = new Float64Array(blocks);
  for (let b = 0; b < blocks; b++) power[b] = (sums[b] + sums[b + 1] + sums[b + 2] + sums[b + 3]) / (4 * step);
  const toLufs = (p: number) => -0.691 + 10 * Math.log10(p);
  const absolute = Math.pow(10, (-70 + 0.691) / 10);
  let sum = 0;
  let count = 0;
  for (let b = 0; b < blocks; b++) {
    if (power[b] > absolute) {
      sum += power[b];
      count++;
    }
  }
  if (!count) return -Infinity;
  const relative = (sum / count) * 0.1;
  sum = 0;
  count = 0;
  for (let b = 0; b < blocks; b++) {
    if (power[b] > absolute && power[b] > relative) {
      sum += power[b];
      count++;
    }
  }
  return count ? toLufs(sum / count) : -Infinity;
}

const OS_TAPS = 16;
const OS_HALF = OS_TAPS / 2 - 1;
const phases: Float64Array[] = [1, 2, 3].map((p) => {
  const h = new Float64Array(OS_TAPS);
  let sum = 0;
  for (let k = 0; k < OS_TAPS; k++) {
    const t = p / 4 - (k - OS_HALF);
    const sinc = Math.abs(t) < 1e-9 ? 1 : Math.sin(Math.PI * t) / (Math.PI * t);
    const window = 0.5 + 0.5 * Math.cos((Math.PI * t) / (OS_TAPS / 2));
    h[k] = sinc * window;
    sum += h[k];
  }
  for (let k = 0; k < OS_TAPS; k++) h[k] /= sum;
  return h;
});

/** Largest magnitude between sample `i` and the next one, reconstructed at four times the sample rate. */
function interPeak(x: Float32Array, i: number): number {
  let peak = Math.abs(x[i]);
  if (i < OS_HALF || i + OS_TAPS - OS_HALF > x.length) return peak;
  for (let p = 0; p < 3; p++) {
    const h = phases[p];
    let v = 0;
    const base = i - OS_HALF;
    for (let k = 0; k < OS_TAPS; k++) v += x[base + k] * h[k];
    if (v < 0) v = -v;
    if (v > peak) peak = v;
  }
  return peak;
}

/** True peak in dBTP across all channels. */
export function truePeakDb(channels: Float32Array[]): number {
  let samplePeak = 0;
  for (const c of channels) for (let i = 0; i < c.length; i++) if (Math.abs(c[i]) > samplePeak) samplePeak = Math.abs(c[i]);
  let peak = samplePeak;
  const near = samplePeak * 0.5;
  for (const c of channels) {
    for (let i = 0; i < c.length; i++) {
      if (Math.abs(c[i]) >= near || (i + 1 < c.length && Math.abs(c[i + 1]) >= near)) {
        const v = interPeak(c, i);
        if (v > peak) peak = v;
      }
    }
  }
  return peak > 0 ? 20 * Math.log10(peak) : -Infinity;
}

/** Look-ahead true-peak limiter, in place. No output sample or inter-sample peak passes `ceilingDb`. */
async function limit(channels: Float32Array[], sampleRate: number, ceilingDb: number): Promise<void> {
  const length = channels[0].length;
  const ceiling = Math.pow(10, (ceilingDb - 0.2) / 20);
  const look = Math.max(8, Math.round(sampleRate * 0.005));
  const need = new Float32Array(length);
  const releaseCoef = Math.exp(-1 / (0.08 * sampleRate));
  const watch = ceiling * 0.6;
  let held = 1;
  for (let i = 0; i < length; i++) {
    let peak = 0;
    for (const c of channels) {
      const a = Math.abs(c[i]);
      const b = i + 1 < length ? Math.abs(c[i + 1]) : 0;
      const v = a >= watch || b >= watch ? interPeak(c, i) : a;
      if (v > peak) peak = v;
    }
    const g = peak > ceiling ? ceiling / peak : 1;
    held = Math.min(g, 1 - (1 - held) * releaseCoef);
    need[i] = held;
    if ((i & 0xffff) === 0) await breathe();
  }
  // Sliding minimum over the look-ahead window, then a moving average of the same length:
  // the smoothed gain is never above what any sample in reach needs.
  const minimum = new Float32Array(length);
  const queue = new Int32Array(look + 1);
  let head = 0;
  let tail = 0;
  let next = 0;
  for (let i = 0; i < length; i++) {
    const end = Math.min(length - 1, i + look - 1);
    while (next <= end) {
      while (tail > head && need[queue[(tail - 1) % (look + 1)]] >= need[next]) tail--;
      queue[tail % (look + 1)] = next;
      tail++;
      next++;
    }
    while (queue[head % (look + 1)] < i) head++;
    minimum[i] = need[queue[head % (look + 1)]];
    if ((i & 0xffff) === 0) await breathe();
  }
  let acc = 0;
  for (let i = 0; i < length; i++) {
    acc += minimum[i];
    if (i >= look) acc -= minimum[i - look];
    const count = i < look ? i + 1 : look;
    const g = Math.min(1, acc / count);
    need[i] = g;
  }
  // A window that starts before the signal has fewer terms; the first samples still take the stricter value.
  for (let i = 0; i < Math.min(look, length); i++) need[i] = Math.min(need[i], minimum[i]);
  for (const c of channels) for (let i = 0; i < length; i++) c[i] *= need[i];
}

/**
 * Masters in place: brings integrated loudness to `targetLufs` and holds true peaks under `ceilingDb`.
 * Returns what was measured on the finished audio.
 */
export async function master(
  channels: Float32Array[],
  sampleRate: number,
  targetLufs: number,
  ceilingDb = -1,
  onProgress?: (fraction: number) => void,
): Promise<{ lufs: number; truePeakDb: number }> {
  let lufs = integratedLufs(channels, sampleRate);
  if (!Number.isFinite(lufs)) return { lufs, truePeakDb: -Infinity };
  for (let round = 0; round < 4; round++) {
    const delta = targetLufs - lufs;
    if (round > 0 && Math.abs(delta) < 0.2) break;
    const gain = Math.pow(10, Math.min(delta, 40) / 20);
    for (const c of channels) for (let i = 0; i < c.length; i++) c[i] *= gain;
    onProgress?.(0.1 + round * 0.22);
    await breathe();
    await limit(channels, sampleRate, ceilingDb);
    lufs = integratedLufs(channels, sampleRate);
    onProgress?.(0.3 + round * 0.22);
    await breathe();
  }
  onProgress?.(1);
  return { lufs, truePeakDb: truePeakDb(channels) };
}
