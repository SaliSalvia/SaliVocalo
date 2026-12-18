import { findLag } from "./align";
import { denoise } from "./denoise";
import { breathe } from "./fft";
import { cancelLeak } from "./leak";
import { integratedLufs, master } from "./loudness";
import { vocalChain } from "./vocalChain";
import { computePeaks, encodeWav24 } from "./wav";

export const STAGES = ["align", "leak", "denoise", "chain", "mix", "master", "export"] as const;
export type StageId = (typeof STAGES)[number];
export type StageState = "waiting" | "running" | "done" | "skipped";

export const DEFAULT_TARGET_LUFS = -14;
export const CEILING_DBTP = -1;
/** How far under the vocal the beat sits in the mix, in loudness units. */
const BEAT_UNDER_VOCAL_LU = 3;
const MIN_CONFIDENCE = 4;
export const WAVE_BARS = 64;

export interface PipelineInput {
  vocal: Float32Array;
  sampleRate: number;
  /** The full-quality beat, one or two channels, at the same sample rate. */
  beat?: Float32Array[];
  /** Where the beat is expected in the recording when the alignment is unsure, in samples. */
  expectedLag: number;
  targetLufs: number;
}

export interface PipelineResult {
  wav: Uint8Array;
  channels: Float32Array[];
  lag: number;
  lufs: number;
  truePeakDb: number;
  peaks: number[];
  durationSec: number;
}

type Report = (stage: StageId, state: StageState, progress: number) => void;

/** Runs the seven stages on a finished recording. Everything happens on this device. */
export async function runPipeline(input: PipelineInput, report: Report): Promise<PipelineResult> {
  const { vocal, sampleRate, beat, targetLufs } = input;
  const hasBeat = !!beat && beat.length > 0 && beat[0].length > 0;
  let lag = 0;
  let clean = vocal;

  // 1. Line the beat up with the recording.
  if (hasBeat) {
    report("align", "running", 0);
    await breathe();
    const mono = new Float32Array(beat[0].length);
    for (const c of beat) for (let i = 0; i < mono.length; i++) mono[i] += c[i] / beat.length;
    const found = findLag(mono, vocal, sampleRate);
    lag = found.confidence >= MIN_CONFIDENCE ? found.lag : input.expectedLag;
    report("align", "done", 1);

    // 2. Remove the beat that leaked into the microphone, using the beat itself as the reference.
    report("leak", "running", 0);
    const ref = new Float32Array(vocal.length);
    for (let i = Math.max(0, lag); i < vocal.length; i++) {
      const j = i - lag;
      if (j >= mono.length) break;
      ref[i] = mono[j];
    }
    clean = await cancelLeak(vocal, ref, sampleRate, (f) => report("leak", "running", f));
    report("leak", "done", 1);
  } else {
    report("align", "skipped", 1);
    report("leak", "skipped", 1);
  }

  // 3. Noise and room.
  report("denoise", "running", 0);
  clean = await denoise(clean, (f) => report("denoise", "running", f));
  report("denoise", "done", 1);

  // 4. Vocal chain.
  report("chain", "running", 0);
  const voice = await vocalChain(clean, sampleRate, (f) => report("chain", "running", f));
  report("chain", "done", 1);

  // 5. Mix with the original beat on the beat's own timeline.
  let channels: Float32Array[];
  if (hasBeat) {
    report("mix", "running", 0);
    await breathe();
    const start = Math.max(0, lag);
    const length = Math.max(0, voice.length - start);
    const left = new Float32Array(length);
    const right = new Float32Array(length);
    const beatL = beat[0];
    const beatR = beat[1] ?? beat[0];
    const shift = lag < 0 ? -lag : 0;
    const used = Math.min(length, Math.max(0, beatL.length - shift));
    const vocalLufs = integratedLufs([voice], sampleRate);
    const beatLufs = integratedLufs([beatL.subarray(shift, shift + used), beatR.subarray(shift, shift + used)], sampleRate);
    let beatGain = 1;
    if (Number.isFinite(vocalLufs) && Number.isFinite(beatLufs)) {
      beatGain = Math.pow(10, (vocalLufs - BEAT_UNDER_VOCAL_LU - beatLufs) / 20);
    }
    for (let i = 0; i < length; i++) {
      const v = voice[start + i];
      const b = i < used ? i + shift : -1;
      left[i] = v + (b >= 0 ? beatL[b] * beatGain : 0);
      right[i] = v + (b >= 0 ? beatR[b] * beatGain : 0);
      if ((i & 0xffff) === 0) {
        report("mix", "running", i / length);
        await breathe();
      }
    }
    channels = [left, right];
    report("mix", "done", 1);
  } else {
    channels = [voice, new Float32Array(voice)];
    report("mix", "skipped", 1);
  }

  // A short fade keeps the cut at the end from clicking.
  const fade = Math.min(channels[0].length, Math.round(sampleRate * 0.03));
  for (const c of channels) for (let i = 0; i < fade; i++) c[c.length - 1 - i] *= i / fade;

  // 6. Loudness and true-peak limiting.
  report("master", "running", 0);
  const measured = await master(channels, sampleRate, targetLufs, CEILING_DBTP, (f) => report("master", "running", f));
  report("master", "done", 1);

  // 7. Output.
  report("export", "running", 0);
  await breathe();
  const wav = encodeWav24(channels, sampleRate);
  report("export", "running", 0.8);
  await breathe();
  const peaks = computePeaks(channels, WAVE_BARS);
  report("export", "done", 1);

  return {
    wav,
    channels,
    lag,
    lufs: measured.lufs,
    truePeakDb: measured.truePeakDb,
    peaks,
    durationSec: channels[0].length / sampleRate,
  };
}
