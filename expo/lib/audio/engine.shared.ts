/** Everything is recorded, processed and written at this rate. */
export const SAMPLE_RATE = 44100;

export interface Decoded {
  sampleRate: number;
  channels: Float32Array[];
}

export interface TakeResult {
  vocal: Float32Array;
  sampleRate: number;
  /** Samples already recorded when the beat was started; the alignment stage falls back to it. */
  beatStart: number;
}

export interface TakeSession {
  stop(): Promise<TakeResult>;
}

export interface TakeOptions {
  beat?: Decoded;
  /** Fixed gain of the beat through the phone speaker while recording, 0.15 to 0.25. */
  monitorGain: number;
  /** Called a few times a second with the input level, 0 to 1. */
  onLevel: (level: number) => void;
}

export interface Player {
  play(track: number, fromSec: number): void;
  /** Stops and returns where playback was, in seconds. */
  pause(): number;
  position(): number;
  dispose(): void;
}

export type MicPermission = "granted" | "denied" | "undetermined";

export interface Engine {
  /** False when this installed app does not contain the audio engine yet. */
  available: boolean;
  micPermission(): Promise<MicPermission>;
  requestMic(): Promise<boolean>;
  decode(bytes: Uint8Array): Promise<Decoded>;
  startTake(options: TakeOptions): Promise<TakeSession>;
  createPlayer(tracks: Decoded[], onEnded: () => void): Player;
}

export function concat(chunks: Float32Array[], total: number): Float32Array {
  const out = new Float32Array(total);
  let at = 0;
  for (const chunk of chunks) {
    out.set(chunk, at);
    at += chunk.length;
  }
  return out;
}

/** Linear resampling, for a microphone that would not open at the app's rate. */
export function resample(x: Float32Array, from: number, to: number): Float32Array {
  if (from === to) return x;
  const length = Math.floor((x.length * to) / from);
  const out = new Float32Array(length);
  const step = from / to;
  for (let i = 0; i < length; i++) {
    const p = i * step;
    const a = Math.floor(p);
    const b = Math.min(x.length - 1, a + 1);
    out[i] = x[a] + (x[b] - x[a]) * (p - a);
  }
  return out;
}

/** Input level for the meter: RMS on a curve that makes speech fill most of the scale. */
export function levelOf(chunk: Float32Array): number {
  let sum = 0;
  for (let i = 0; i < chunk.length; i += 4) sum += chunk[i] * chunk[i];
  const rms = Math.sqrt(sum / Math.max(1, chunk.length / 4));
  const db = 20 * Math.log10(rms + 1e-6);
  return Math.max(0, Math.min(1, (db + 54) / 48));
}
