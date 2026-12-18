import * as Picker from "expo-document-picker";

import { AUDIO_TYPES, type PickedAudio } from "./files.shared";

export const canPick = true;
export const canShare = true;

const STORE = "files";
let opening: Promise<IDBDatabase> | null = null;

function database(): Promise<IDBDatabase> {
  opening ??= new Promise((resolve, reject) => {
    const request = indexedDB.open("salviavocalo", 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
  return opening;
}

async function run<T>(mode: IDBTransactionMode, work: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await database();
  return new Promise((resolve, reject) => {
    const request = work(db.transaction(STORE, mode).objectStore(STORE));
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

const key = (takeId: string, name: string) => `${takeId}/${name}`;

export async function writeFile(takeId: string, name: string, bytes: Uint8Array): Promise<void> {
  await run("readwrite", (store) => store.put(bytes, key(takeId, name)));
}

export async function readFile(takeId: string, name: string): Promise<Uint8Array | null> {
  const value = await run<unknown>("readonly", (store) => store.get(key(takeId, name)));
  return value instanceof Uint8Array ? value : null;
}

export async function removeTake(takeId: string): Promise<void> {
  await run("readwrite", (store) => store.delete(IDBKeyRange.bound(`${takeId}/`, `${takeId}/\uffff`)));
}

export async function listTakeIds(): Promise<string[]> {
  const keys = await run("readonly", (store) => store.getAllKeys());
  return [...new Set(keys.map((k) => String(k).split("/")[0]))];
}

export async function pickAudio(): Promise<PickedAudio | null> {
  const result = await Picker.getDocumentAsync({ type: AUDIO_TYPES, multiple: false });
  if (result.canceled || !result.assets.length) return null;
  const asset = result.assets[0];
  const buffer = asset.file ? await asset.file.arrayBuffer() : await (await fetch(asset.uri)).arrayBuffer();
  return { name: asset.name, bytes: new Uint8Array(buffer) };
}

export async function shareFile(takeId: string, name: string, shownName: string, mimeType: string): Promise<void> {
  const bytes = await readFile(takeId, name);
  if (!bytes) throw new Error("file missing");
  const url = URL.createObjectURL(new Blob([new Uint8Array(bytes)], { type: mimeType }));
  const link = document.createElement("a");
  link.href = url;
  link.download = shownName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}
