import { requireOptionalNativeModule } from "expo";
import type * as KeepAwakeModule from "expo-keep-awake";
import { Platform } from "react-native";

const KeepAwake: typeof KeepAwakeModule | null =
  Platform.OS === "web" || requireOptionalNativeModule("ExpoKeepAwake") ? require("expo-keep-awake") : null;

const TAG = "salviavocalo";

/** Keeps the screen on while a take is recorded or processed. */
export function stayAwake(on: boolean) {
  if (!KeepAwake) return;
  if (on) KeepAwake.activateKeepAwakeAsync(TAG).catch(() => {});
  else KeepAwake.deactivateKeepAwake(TAG).catch(() => {});
}
