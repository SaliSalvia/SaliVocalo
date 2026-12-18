import AsyncStorage from "@react-native-async-storage/async-storage";
import { useSyncExternalStore } from "react";

import { DEFAULT_TARGET_LUFS } from "./dsp/pipeline";
import { fa } from "./fa";
import { listTakeIds, removeTake } from "./files";

export interface Take {
  id: string;
  title: string;
  createdAt: number;
  /** `recorded` waits for processing; `done` has a mastered file. */
  status: "recorded" | "done";
  durationSec: number;
  beatName?: string;
  /** Where the beat was expected in the recording, in samples. */
  expectedLag: number;
  lag?: number;
  lufs?: number;
  truePeakDb?: number;
  targetLufs?: number;
  peaks?: number[];
  hasMp3?: boolean;
}

export interface Settings {
  targetLufs: number;
  monitorGain: number;
}

export const TARGETS = [-16, -14, -12, -9] as const;
export const MONITOR_GAINS = [0.15, 0.2, 0.25] as const;

interface State {
  ready: boolean;
  takes: Take[];
  settings: Settings;
  counter: number;
}

const KEY = "salviavocalo.v1";
let state: State = {
  ready: false,
  takes: [],
  settings: { targetLufs: DEFAULT_TARGET_LUFS, monitorGain: 0.2 },
  counter: 0,
};
const listeners = new Set<() => void>();
// Takes removed with Undo still on screen: their files are deleted once the app next starts.
const kept = new Set<string>();

function set(next: Partial<State>, save = true) {
  state = { ...state, ...next };
  for (const notify of listeners) notify();
  if (save) {
    const { takes, settings, counter } = state;
    AsyncStorage.setItem(KEY, JSON.stringify({ takes, settings, counter })).catch(() => {});
  }
}

AsyncStorage.getItem(KEY)
  .then((raw) => {
    const saved = raw ? (JSON.parse(raw) as Partial<State>) : {};
    set({ ready: true, takes: saved.takes ?? [], settings: { ...state.settings, ...saved.settings }, counter: saved.counter ?? 0 }, false);
    return listTakeIds();
  })
  .then((ids) => {
    const known = new Set(state.takes.map((take) => take.id));
    for (const id of ids) if (!known.has(id) && !kept.has(id)) removeTake(id).catch(() => {});
  })
  .catch(() => set({ ready: true }, false));

const subscribe = (notify: () => void) => {
  listeners.add(notify);
  return () => {
    listeners.delete(notify);
  };
};
const read = () => state;

export function useStore(): State {
  return useSyncExternalStore(subscribe, read, read);
}

export function getTake(id: string): Take | undefined {
  return state.takes.find((take) => take.id === id);
}

export function getSettings(): Settings {
  return state.settings;
}

export function newTakeId(): string {
  const id = `${Date.now().toString(36)}${Math.floor(Math.random() * 1e6).toString(36)}`;
  kept.add(id);
  return id;
}

export function addTake(take: Omit<Take, "title">): Take {
  const counter = state.counter + 1;
  const full: Take = { ...take, title: `برداشت ${fa(counter)}` };
  set({ takes: [full, ...state.takes], counter });
  return full;
}

export function updateTake(id: string, patch: Partial<Take>) {
  set({ takes: state.takes.map((take) => (take.id === id ? { ...take, ...patch } : take)) });
}

/** Takes the take off the list at once; returns a function that puts it back. */
export function deleteTake(id: string): () => void {
  const index = state.takes.findIndex((take) => take.id === id);
  if (index < 0) return () => {};
  const take = state.takes[index];
  kept.add(id);
  set({ takes: state.takes.filter((item) => item.id !== id) });
  return () => {
    if (getTake(id)) return;
    const takes = [...state.takes];
    takes.splice(Math.min(index, takes.length), 0, take);
    set({ takes });
  };
}

export function setSettings(patch: Partial<Settings>) {
  set({ settings: { ...state.settings, ...patch } });
}
