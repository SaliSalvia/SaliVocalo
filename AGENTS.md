
## Architecture

- The app is an Expo phone app under `expo/`; there is no backend. Audio and takes stay on the device (why: the product promises offline, private processing).
- Sound processing is pure TypeScript under `expo/lib/dsp/`, importing no `react-native`, and is covered by `bun test lib/dsp` (why: it must be testable off-device and identical on every platform).
- Long DSP loops yield with `breathe()` instead of using a worker (why: React Native has no Web Worker; yielding keeps the interface responsive).
- Platform audio and file access sit behind `lib/audio/engine(.web).ts` and `lib/files(.web).ts` with shared types in `*.shared.ts`; screens import only those (why: the phone uses `react-native-audio-api` and the file system, the preview uses Web Audio and IndexedDB).
- Newly added native modules load through an optional-module check (`lib/sound.ts`, `lib/files.ts`, `lib/awake.ts`) and screens show an unavailable state when one is missing (why: an installed app built earlier would otherwise crash at launch).
- Rows use `rowRtl` / `rowLtr` from `lib/fa.ts`, never `flex-row` for directional layout (why: a phone set to Persian mirrors rows itself, so hard-coded reversal would flip twice).
