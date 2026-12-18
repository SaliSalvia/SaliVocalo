import { useSyncExternalStore } from "react";

import { type Decoded, SAMPLE_RATE } from "./audio/engine.shared";
import { engine } from "./audio/engine";
import { runPipeline, STAGES, type StageId, type StageState } from "./dsp/pipeline";
import { decodeWav } from "./dsp/wav";
import { readFile, writeFile } from "./files";
import { FILES } from "./files.shared";
import { getSettings, getTake, updateTake } from "./store";

export interface StageView {
  state: StageState;
  progress: number;
}

export interface ProcessState {
  takeId: string | null;
  running: boolean;
  failed: boolean;
  done: boolean;
  stages: Record<StageId, StageView>;
}

const fresh = (): Record<StageId, StageView> =>
  Object.fromEntries(STAGES.map((stage) => [stage, { state: "waiting", progress: 0 }])) as Record<StageId, StageView>;

let state: ProcessState = { takeId: null, running: false, failed: false, done: false, stages: fresh() };
const listeners = new Set<() => void>();
let lastNotify = 0;

function set(next: Partial<ProcessState>, force = true) {
  state = { ...state, ...next };
  const now = Date.now();
  if (!force && now - lastNotify < 80) return;
  lastNotify = now;
  for (const notify of listeners) notify();
}

const subscribe = (notify: () => void) => {
  listeners.add(notify);
  return () => {
    listeners.delete(notify);
  };
};
const read = () => state;

export function useProcess(): ProcessState {
  return useSyncExternalStore(subscribe, read, read);
}

/** Audio just recorded, kept so processing does not read it back from storage. */
let handoff: { takeId: string; vocal: Float32Array; beat?: Decoded } | null = null;
export function handOver(takeId: string, vocal: Float32Array, beat?: Decoded) {
  handoff = { takeId, vocal, beat };
}

/** Runs the seven stages for a take and stores the mastered file. Keeps going if the screen is left. */
export async function processTake(takeId: string): Promise<void> {
  if (state.running) return;
  const take = getTake(takeId);
  if (!take) return;
  set({ takeId, running: true, failed: false, done: false, stages: fresh() });
  try {
    let vocal: Float32Array;
    let beat: Decoded | undefined;
    if (handoff?.takeId === takeId) {
      vocal = handoff.vocal;
      beat = handoff.beat;
    } else {
      const raw = await readFile(takeId, FILES.raw);
      if (!raw) throw new Error("recording missing");
      vocal = decodeWav(raw).channels[0];
      const beatBytes = take.beatName ? await readFile(takeId, FILES.beat) : null;
      if (beatBytes) beat = await engine.decode(beatBytes);
    }
    handoff = null;

    const targetLufs = getSettings().targetLufs;
    const result = await runPipeline(
      { vocal, sampleRate: SAMPLE_RATE, beat: beat?.channels, expectedLag: take.expectedLag, targetLufs },
      (stage, stageState, progress) => {
        const stages = { ...state.stages, [stage]: { state: stageState, progress } };
        set({ stages }, stageState !== "running");
      },
    );
    await writeFile(takeId, FILES.master, result.wav);
    updateTake(takeId, {
      status: "done",
      lag: result.lag,
      lufs: result.lufs,
      truePeakDb: result.truePeakDb,
      targetLufs,
      peaks: result.peaks,
      durationSec: result.durationSec,
      hasMp3: false,
    });
    set({ running: false, done: true });
  } catch {
    set({ running: false, failed: true });
  }
}
