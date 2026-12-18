import { breathe } from "./fft";

/** One second-order filter section (RBJ cookbook designs), transposed direct form II. */
export class Biquad {
  private z1 = 0;
  private z2 = 0;
  constructor(
    private b0: number,
    private b1: number,
    private b2: number,
    private a1: number,
    private a2: number,
  ) {}

  static highpass(sampleRate: number, freq: number, q = Math.SQRT1_2): Biquad {
    const w = (2 * Math.PI * freq) / sampleRate;
    const alpha = Math.sin(w) / (2 * q);
    const c = Math.cos(w);
    const a0 = 1 + alpha;
    return new Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, (-2 * c) / a0, (1 - alpha) / a0);
  }

  static peaking(sampleRate: number, freq: number, gainDb: number, q: number): Biquad {
    const a = Math.pow(10, gainDb / 40);
    const w = (2 * Math.PI * freq) / sampleRate;
    const alpha = Math.sin(w) / (2 * q);
    const c = Math.cos(w);
    const a0 = 1 + alpha / a;
    return new Biquad((1 + alpha * a) / a0, (-2 * c) / a0, (1 - alpha * a) / a0, (-2 * c) / a0, (1 - alpha / a) / a0);
  }

  static highshelf(sampleRate: number, freq: number, gainDb: number): Biquad {
    const a = Math.pow(10, gainDb / 40);
    const w = (2 * Math.PI * freq) / sampleRate;
    const c = Math.cos(w);
    const alpha = (Math.sin(w) / 2) * Math.SQRT2;
    const r = 2 * Math.sqrt(a) * alpha;
    const a0 = a + 1 - (a - 1) * c + r;
    return new Biquad(
      (a * (a + 1 + (a - 1) * c + r)) / a0,
      (-2 * a * (a - 1 + (a + 1) * c)) / a0,
      (a * (a + 1 + (a - 1) * c - r)) / a0,
      (2 * (a - 1 - (a + 1) * c)) / a0,
      (a + 1 - (a - 1) * c - r) / a0,
    );
  }

  static custom(b0: number, b1: number, b2: number, a1: number, a2: number): Biquad {
    return new Biquad(b0, b1, b2, a1, a2);
  }

  step(x: number): number {
    const y = this.b0 * x + this.z1;
    this.z1 = this.b1 * x - this.a1 * y + this.z2;
    this.z2 = this.b2 * x - this.a2 * y;
    return y;
  }

  run(buf: Float32Array): void {
    for (let i = 0; i < buf.length; i++) buf[i] = this.step(buf[i]);
  }
}

/** Mean square of the parts where someone is actually singing or speaking. */
export function activeMeanSquare(x: Float32Array, sampleRate: number): number {
  const block = Math.max(1, Math.floor(sampleRate * 0.05));
  const count = Math.floor(x.length / block);
  if (count === 0) return 0;
  const ms = new Float64Array(count);
  let top = 0;
  for (let b = 0; b < count; b++) {
    let s = 0;
    for (let i = b * block; i < (b + 1) * block; i++) s += x[i] * x[i];
    ms[b] = s / block;
    if (ms[b] > top) top = ms[b];
  }
  let sum = 0;
  let used = 0;
  for (let b = 0; b < count; b++) {
    if (ms[b] > top * 0.003) {
      sum += ms[b];
      used++;
    }
  }
  return used ? sum / used : 0;
}

const TARGET_RMS_DB = -20;

/**
 * Studio vocal chain: level, high-pass, mud cut, de-esser, compressor, presence and air.
 * Returns a new buffer; the input is left as it was.
 */
export async function vocalChain(
  input: Float32Array,
  sampleRate: number,
  onProgress?: (fraction: number) => void,
): Promise<Float32Array> {
  const x = new Float32Array(input);
  const ms = activeMeanSquare(x, sampleRate);
  if (ms < 1e-12) return x;
  const level = Math.min(31.6, Math.pow(10, TARGET_RMS_DB / 20) / Math.sqrt(ms));
  for (let i = 0; i < x.length; i++) x[i] *= level;
  onProgress?.(0.1);
  await breathe();

  Biquad.highpass(sampleRate, 90).run(x);
  Biquad.highpass(sampleRate, 90).run(x);
  Biquad.peaking(sampleRate, 250, -1.5, 1).run(x);
  onProgress?.(0.3);
  await breathe();

  // De-esser: only the band above 5.5 kHz is turned down, and only while it is harsh.
  const split = Biquad.highpass(sampleRate, 5500);
  const essAttack = Math.exp(-1 / (0.001 * sampleRate));
  const essRelease = Math.exp(-1 / (0.06 * sampleRate));
  const essThreshold = -26;
  let essEnv = 0;
  for (let i = 0; i < x.length; i++) {
    const hi = split.step(x[i]);
    const mag = Math.abs(hi);
    essEnv = mag > essEnv ? essAttack * essEnv + (1 - essAttack) * mag : essRelease * essEnv + (1 - essRelease) * mag;
    if (essEnv > 0.05) {
      const over = 20 * Math.log10(essEnv) - essThreshold;
      const cut = Math.min(8, over * 0.75);
      x[i] -= hi * (1 - Math.pow(10, -cut / 20));
    }
  }
  onProgress?.(0.55);
  await breathe();

  // Compressor: 3.5:1 above -24 dB with a 6 dB soft knee.
  const attack = Math.exp(-1 / (0.005 * sampleRate));
  const release = Math.exp(-1 / (0.1 * sampleRate));
  const threshold = -24;
  const knee = 6;
  const slope = 1 - 1 / 3.5;
  const makeup = Math.pow(10, 5 / 20);
  let env = 0;
  for (let i = 0; i < x.length; i++) {
    const mag = Math.abs(x[i]);
    env = mag > env ? attack * env + (1 - attack) * mag : release * env + (1 - release) * mag;
    let reduction = 0;
    if (env > 1e-4) {
      const over = 20 * Math.log10(env) - threshold;
      if (over > knee / 2) reduction = over * slope;
      else if (over > -knee / 2) reduction = (slope * (over + knee / 2) * (over + knee / 2)) / (2 * knee);
    }
    x[i] *= makeup * (reduction > 0 ? Math.pow(10, -reduction / 20) : 1);
  }
  onProgress?.(0.85);
  await breathe();

  Biquad.peaking(sampleRate, 3800, 2.5, 0.8).run(x);
  Biquad.highshelf(sampleRate, 10000, 1.5).run(x);
  onProgress?.(1);
  return x;
}
