import { Platform, TurboModuleRegistry } from "react-native";
import type * as AudioModule from "react-native-audio-api";

// Null in an installed app that was built before the audio engine was added; screens then say recording is unavailable.
export const Audio: typeof AudioModule | null = Platform.OS === "web" || TurboModuleRegistry?.get("AudioAPIModule") ? require("react-native-audio-api") : null;
