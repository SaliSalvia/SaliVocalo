import { describe, expect, test } from "bun:test";

import { findLag } from "./align";
import { cancelLeak } from "./leak";
import { integratedLufs, master, truePeakDb } from "./loudness";
import { encodeMp3 } from "./mp3";
import { DEFAULT_TARGET_LUFS, runPipeline } from "./pipeline";
import { decodeWav, encodeWav24 } from "./wav";

const SR = 44100;

function seeded(seed: number) {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296 - 0.5;
  };
}

/** A beat-like signal: bass tone, noisy hits four times a second and a moving lead. */
function beat(seconds: number): Float32Array {
  const rnd = seeded(7);
  const out = new Float32Array(Math.floor(seconds * SR));
  for (let i = 0; i < out.length; i++) {
    const t = i / SR;
    const hit = Math.exp(-((t * 4) % 1) * 9);
    out[i] = 0.25 * Math.sin(2 * Math.PI * 82 * t) + 0.5 * hit * rnd() + 0.15 * Math.sin(2 * Math.PI * (440 + 200 * Math.sin(t * 1.7)) * t);
  }
  return out;
}

/** A voice-like signal: harmonics of a gliding pitch, spoken in phrases with pauses. */
function voice(seconds: number): Float32Array {
  const out = new Float32Array(Math.floor(seconds * SR));
  let phase = 0;
  for (let i = 0; i < out.length; i++) {
    const t = i / SR;
    phase += (2 * Math.PI * (180 + 40 * Math.sin(t * 2.3))) / SR;
    const speaking = t > 0.8 && (t * 0.7) % 1 < 0.75 ? 1 : 0;
    out[i] = speaking * 0.3 * (Math.sin(phase) + 0.5 * Math.sin(2 * phase) + 0.3 * Math.sin(3 * phase) + 0.2 * Math.sin(5 * phase));
  }
  return out;
}

/** The beat as the microphone hears it: delayed, quieter and smeared by a short room echo. */
function leaked(ref: Float32Array, lag: number, length: number, gain = 0.3): Float32Array {
  const out = new Float32Array(length);
  for (let i = lag; i < length; i++) {
    const j = i - lag;
    if (j >= ref.length) break;
    out[i] = gain * (ref[j] + 0.4 * (j >= 37 ? ref[j - 37] : 0) - 0.2 * (j >= 190 ? ref[j - 190] : 0));
  }
  return out;
}

const energy = (x: Float32Array, from = 0) => {
  let e = 0;
  for (let i = from; i < x.length; i++) e += x[i] * x[i];
  return e;
};

describe("alignment", () => {
  test("finds where the beat starts inside the recording, to the sample", () => {
    const ref = beat(6);
    const lag = 23817;
    const mic = leaked(ref, lag, SR * 7);
    const v = voice(7);
    for (let i = 0; i < mic.length; i++) mic[i] += v[i];
    const found = findLag(ref, mic, SR);
    expect(Math.abs(found.lag - lag)).toBeLessThanOrEqual(1);
    expect(found.confidence).toBeGreaterThan(4);
  });
});

describe("leak removal", () => {
  test("takes the beat out of a recording that holds only the leaked beat", async () => {
    const ref = beat(8);
    const mic = leaked(ref, 0, ref.length);
    const out = await cancelLeak(mic, ref, SR);
    const reduction = 10 * Math.log10(energy(mic, SR) / energy(out, SR));
    expect(reduction).toBeGreaterThan(15);
  });

  test("leaves a voice alone when nothing leaked", async () => {
    const ref = beat(6);
    const v = voice(6);
    const out = await cancelLeak(v, ref, SR);
    const change = 10 * Math.log10(energy(out, SR) / energy(v, SR));
    expect(Math.abs(change)).toBeLessThan(1.5);
  });
});

describe("loudness", () => {
  test("a full-scale 997 Hz sine in one channel measures -3.01 LUFS", () => {
    const x = new Float32Array(SR * 5);
    for (let i = 0; i < x.length; i++) x[i] = Math.sin((2 * Math.PI * 997 * i) / SR);
    expect(integratedLufs([x], SR)).toBeCloseTo(-3.01, 1);
  });

  test("mastering lands on -14 LUFS and stays under -1 dBTP", async () => {
    const b = beat(10);
    const v = voice(10);
    const left = new Float32Array(b.length);
    for (let i = 0; i < left.length; i++) left[i] = 0.2 * (b[i] + v[i]);
    const channels = [left, new Float32Array(left)];
    const result = await master(channels, SR, DEFAULT_TARGET_LUFS);
    expect(Math.abs(integratedLufs(channels, SR) - -14)).toBeLessThan(0.5);
    expect(result.lufs).toBeCloseTo(integratedLufs(channels, SR), 5);
    expect(truePeakDb(channels)).toBeLessThanOrEqual(-1);
  });

  test("a louder target still never passes -1 dBTP", async () => {
    const b = beat(8);
    const channels = [new Float32Array(b), new Float32Array(b)];
    await master(channels, SR, -9);
    expect(truePeakDb(channels)).toBeLessThanOrEqual(-1);
  });
});

describe("output files", () => {
  test("24-bit WAV keeps the audio", () => {
    const a = voice(1);
    const b = beat(1);
    const bytes = encodeWav24([a, b], SR);
    expect(bytes.length).toBe(44 + a.length * 2 * 3);
    const back = decodeWav(bytes);
    expect(back.sampleRate).toBe(SR);
    expect(back.channels.length).toBe(2);
    let worst = 0;
    for (let i = 0; i < a.length; i++) worst = Math.max(worst, Math.abs(back.channels[0][i] - a[i]), Math.abs(back.channels[1][i] - b[i]));
    expect(worst).toBeLessThan(1 / 8388607);
  });

  test("MP3 is written at 320 kbps", async () => {
    const a = voice(4);
    const bytes = await encodeMp3([a, a], SR, 320);
    const kbps = (bytes.length * 8) / 4 / 1000;
    expect(kbps).toBeGreaterThan(300);
    expect(kbps).toBeLessThan(335);
  });
});

describe("whole pipeline", () => {
  test("a take over a beat comes out mastered, on the beat's timeline", async () => {
    const ref = beat(8);
    const lag = 22050;
    const mic = leaked(ref, lag, SR * 8, 0.2);
    const v = voice(8);
    for (let i = 0; i < mic.length; i++) mic[i] += v[i];
    const seen = new Set<string>();
    const result = await runPipeline(
      { vocal: mic, sampleRate: SR, beat: [ref, ref], expectedLag: lag, targetLufs: -14 },
      (stage, state) => seen.add(`${stage}:${state}`),
    );
    expect(Math.abs(result.lag - lag)).toBeLessThanOrEqual(1);
    expect(result.channels[0].length).toBe(mic.length - lag);
    expect(Math.abs(result.lufs - -14)).toBeLessThan(0.5);
    expect(result.truePeakDb).toBeLessThanOrEqual(-1);
    for (const stage of ["align", "leak", "denoise", "chain", "mix", "master", "export"]) expect(seen.has(`${stage}:done`)).toBe(true);
  });

  test("a voice note with no beat skips the beat stages and is still mastered", async () => {
    const v = voice(6);
    const rnd = seeded(3);
    for (let i = 0; i < v.length; i++) v[i] += 0.01 * rnd();
    const seen = new Set<string>();
    const result = await runPipeline({ vocal: v, sampleRate: SR, expectedLag: 0, targetLufs: -14 }, (stage, state) =>
      seen.add(`${stage}:${state}`),
    );
    expect(seen.has("align:skipped")).toBe(true);
    expect(seen.has("leak:skipped")).toBe(true);
    expect(seen.has("mix:skipped")).toBe(true);
    expect(Math.abs(result.lufs - -14)).toBeLessThan(0.5);
    expect(result.truePeakDb).toBeLessThanOrEqual(-1);
  });
});

describe("leak removal with a voice on top", () => {
  test("the beat drops by more than 10 dB while the voice stays", async () => {
    const ref = beat(10);
    const leak = leaked(ref, 0, ref.length, 0.25);
    const v = voice(10);
    const mic = new Float32Array(ref.length);
    for (let i = 0; i < mic.length; i++) mic[i] = leak[i] + v[i];
    const out = await cancelLeak(mic, ref, SR);
    const left = new Float32Array(out.length);
    for (let i = 0; i < out.length; i++) left[i] = out[i] - v[i];
    const reduction = 10 * Math.log10(energy(leak, SR) / energy(left, SR));
    expect(reduction).toBeGreaterThan(10);
  });
});
