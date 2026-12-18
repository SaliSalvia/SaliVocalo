import { requireOptionalNativeModule } from "expo";
import type * as PickerModule from "expo-document-picker";
import { Directory, File, Paths } from "expo-file-system";
import type * as SharingModule from "expo-sharing";

import { AUDIO_TYPES, type PickedAudio } from "./files.shared";

// Both are null in an installed app built before they were added; the screens then name what is unavailable.
const Picker: typeof PickerModule | null = requireOptionalNativeModule("ExpoDocumentPicker") ? require("expo-document-picker") : null;
const Sharing: typeof SharingModule | null = requireOptionalNativeModule("ExpoSharing") ? require("expo-sharing") : null;

export const canPick = !!Picker;
export const canShare = !!Sharing;

const root = () => new Directory(Paths.document, "takes");

function folder(takeId: string): Directory {
  const dir = new Directory(root(), takeId);
  if (!dir.exists) dir.create({ intermediates: true, idempotent: true });
  return dir;
}

export async function writeFile(takeId: string, name: string, bytes: Uint8Array): Promise<void> {
  const file = new File(folder(takeId), name);
  if (file.exists) file.delete();
  file.create();
  file.write(bytes);
}

export async function readFile(takeId: string, name: string): Promise<Uint8Array | null> {
  const file = new File(new Directory(root(), takeId), name);
  if (!file.exists) return null;
  return await file.bytes();
}

export async function removeTake(takeId: string): Promise<void> {
  const dir = new Directory(root(), takeId);
  if (dir.exists) dir.delete();
}

export async function listTakeIds(): Promise<string[]> {
  const dir = root();
  if (!dir.exists) return [];
  return dir.list().map((entry) => entry.name);
}

export async function pickAudio(): Promise<PickedAudio | null> {
  if (!Picker) throw new Error("picker missing");
  const result = await Picker.getDocumentAsync({ type: AUDIO_TYPES, copyToCacheDirectory: true, multiple: false });
  if (result.canceled || !result.assets.length) return null;
  const asset = result.assets[0];
  return { name: asset.name, bytes: await new File(asset.uri).bytes() };
}

/** Opens the system share sheet for one of a take's files, under the name the person will see. */
export async function shareFile(takeId: string, name: string, shownName: string, mimeType: string): Promise<void> {
  if (!Sharing) throw new Error("sharing missing");
  const source = new File(folder(takeId), name);
  const out = new Directory(Paths.cache, "share");
  if (!out.exists) out.create({ intermediates: true, idempotent: true });
  const copy = new File(out, shownName);
  if (copy.exists) copy.delete();
  source.copy(copy);
  await Sharing.shareAsync(copy.uri, { mimeType, dialogTitle: shownName });
}
