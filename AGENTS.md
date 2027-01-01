# SalviaVocalo — working notes

- Native Android app (Kotlin + Jetpack Compose) under `app/`. No backend and no INTERNET permission: takes, beats, drafts and exports stay on the device.
- UI text is Persian, right-to-left. `MainActivity` forces `LayoutDirection.Rtl`; time/waveform blocks switch to LTR locally. All UI strings live in `app/src/main/res/values/strings.xml` (use `R.string.record_seg_label_format` etc. instead of hard-coded Persian in code).
- Font: Vazirmatn static weights in `res/font/vazirmatn_{regular,medium,bold}.ttf`, wired in `ui/theme/Theme.kt`. Keep all three weights.
- DSP is pure Kotlin under `app/src/main/java/com/example/dsp/` (no Android imports, testable on the JVM) and is covered by `:app:testDebugUnitTest` (`DspTest`). Long loops call `yield()` / `ensureActive()` so processing stays cancellable.
- Pipeline stages (`Pipeline.kt`): align → leak cancel → denoise → vocal chain → mix → master → export peaks. The master WAV is streamed straight to disk with `writeWav24(OutputStream, ...)` from `ViewModel`/`TakeRepository`; do not build the full WAV in memory.
- Audio platform layer: `audio/AudioEngine.kt` (AudioRecord / AudioTrack / MediaCodec / jump3r MP3). `buildPreviewMix(beat, vocal, startSample, lengthSamples)`: `vocal` always starts at timeline sample `startSample`.
- Persistence: `data/TakeRepository.kt` keeps `salviavocalo_v1.json` (+ `.bak`) written on a single background thread, per-take folders under `filesDir/takes/<id>/`, and the unsaved workspace in `filesDir/draft/` (`draft.json` + `beat.bin` + `seg_*.wav`). Never delete take folders when the index could not be read.
- Recording multi-segment timelines: segment `startSample` is a position on the beat timeline. `timelineAligned(segments)` in `StudioViewModel` decides whether beat correlation alignment is skipped; the live hand-off and re-processing from disk must both use it.
- Signing: `debug.keystore.base64` (PKCS12, alias `salviavocalo`, store/key password `salviavocalo`) is decoded by `app/build.gradle.kts` into `app/build/keystore/fallback.p12` for both debug and CI fallback releases. Repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` override it in CI. Never add a new random key per build; installs must update over each other.
- CI: `.github/workflows/build-release.yml` runs on push to `main`/`master`, tags `v*` and manual dispatch: unit tests, signed release APK, artifact upload, GitHub Release `latest`.
- Version bumps go in `app/build.gradle.kts` (`versionCode` must increase for every published release).
