import { Audio } from "@/lib/sound";

import {
  concat,
  type Decoded,
  type Engine,
  levelOf,
  type MicPermission,
  type Player,
  resample,
  SAMPLE_RATE,
  type TakeOptions,
  type TakeSession,
} from "./engine.shared";

const wait = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function need() {
  if (!Audio) throw new Error("audio engine missing");
  return Audio;
}

async function micPermission(): Promise<MicPermission> {
  if (!Audio) return "denied";
  const status = await Audio.AudioManager.checkRecordingPermissions();
  return status === "Granted" ? "granted" : status === "Denied" ? "denied" : "undetermined";
}

async function requestMic(): Promise<boolean> {
  if (!Audio) return false;
  return (await Audio.AudioManager.requestRecordingPermissions()) === "Granted";
}

async function decode(bytes: Uint8Array): Promise<Decoded> {
  const A = need();
  const copy = new Uint8Array(bytes).buffer;
  const buffer = await A.decodeAudioData(copy, SAMPLE_RATE);
  const channels: Float32Array[] = [];
  for (let c = 0; c < Math.min(2, buffer.numberOfChannels); c++) channels.push(new Float32Array(buffer.getChannelData(c)));
  return { sampleRate: buffer.sampleRate, channels };
}

async function startTake({ beat, monitorGain, onLevel }: TakeOptions): Promise<TakeSession> {
  const A = need();
  A.AudioManager.setSystemOptions({
    ios: { category: "playAndRecord", mode: "default", options: ["defaultToSpeaker", "allowBluetoothA2DP"] },
  });
  await A.AudioManager.setAudioSessionActivity(true);

  const recorder = new A.AudioRecorder();
  const chunks: Float32Array[] = [];
  let frames = 0;
  let rate = SAMPLE_RATE;
  recorder.onAudioReady({ sampleRate: SAMPLE_RATE, bufferLength: 4096, channelCount: 1 }, (event) => {
    const data = event.buffer.getChannelData(0);
    const chunk = new Float32Array(data.subarray(0, Math.min(data.length, event.numFrames)));
    rate = event.buffer.sampleRate;
    chunks.push(chunk);
    frames += chunk.length;
    onLevel(levelOf(chunk));
  });
  const started = await recorder.start();
  if (started.status === "error") {
    recorder.clearOnAudioReady();
    throw new Error(started.message);
  }

  let context: InstanceType<typeof A.AudioContext> | null = null;
  let source: ReturnType<InstanceType<typeof A.AudioContext>["createBufferSource"]> | null = null;
  let beatStart = 0;
  if (beat) {
    context = new A.AudioContext({ sampleRate: SAMPLE_RATE });
    const buffer = context.createBuffer(beat.channels.length, beat.channels[0].length, beat.sampleRate);
    beat.channels.forEach((channel, c) => buffer.copyToChannel(new Float32Array(channel), c));
    const gain = context.createGain();
    gain.gain.value = monitorGain;
    source = context.createBufferSource();
    source.buffer = buffer;
    source.connect(gain);
    gain.connect(context.destination);
    // The beat starts once the microphone is really delivering sound, so it always begins inside the recording.
    for (let i = 0; i < 40 && frames === 0; i++) await wait(25);
    beatStart = frames;
    source.start();
  }

  return {
    async stop() {
      try {
        source?.stop();
      } catch {
        // The beat had already ended.
      }
      await recorder.stop();
      recorder.clearOnAudioReady();
      await context?.close();
      await A.AudioManager.setAudioSessionActivity(false).catch(() => {});
      const raw = concat(chunks, frames);
      return {
        vocal: resample(raw, rate, SAMPLE_RATE),
        sampleRate: SAMPLE_RATE,
        beatStart: Math.round((beatStart * SAMPLE_RATE) / rate),
      };
    },
  };
}

function createPlayer(tracks: Decoded[], onEnded: () => void): Player {
  const A = need();
  const context = new A.AudioContext({ sampleRate: SAMPLE_RATE });
  const buffers = tracks.map((track) => {
    const buffer = context.createBuffer(track.channels.length, track.channels[0].length, track.sampleRate);
    track.channels.forEach((channel, c) => buffer.copyToChannel(new Float32Array(channel), c));
    return buffer;
  });
  let source: ReturnType<typeof context.createBufferSource> | null = null;
  let startedAt = 0;
  let duration = 0;
  let resting = 0;
  let run = 0;

  const position = () => (source ? Math.min(duration, context.currentTime - startedAt) : resting);
  const halt = () => {
    const at = position();
    run++;
    if (source) {
      try {
        source.stop();
      } catch {
        // Already ended.
      }
      source = null;
    }
    resting = at;
    return at;
  };

  return {
    play(track, fromSec) {
      halt();
      const buffer = buffers[track];
      duration = buffer.duration;
      const from = Math.max(0, Math.min(fromSec, duration - 0.05));
      const mine = ++run;
      const node = context.createBufferSource();
      node.buffer = buffer;
      node.connect(context.destination);
      node.onended = () => {
        if (mine !== run) return;
        source = null;
        resting = 0;
        onEnded();
      };
      node.start(0, from);
      startedAt = context.currentTime - from;
      source = node;
    },
    pause: halt,
    position,
    dispose() {
      halt();
      context.close().catch(() => {});
    },
  };
}

export const engine: Engine = { available: !!Audio, micPermission, requestMic, decode, startTake, createPlayer };
