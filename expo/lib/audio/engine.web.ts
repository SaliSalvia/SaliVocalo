import {
  concat,
  type Decoded,
  type Engine,
  levelOf,
  type MicPermission,
  type Player,
  SAMPLE_RATE,
  type TakeOptions,
  type TakeSession,
} from "./engine.shared";

function toBuffer(context: BaseAudioContext, track: Decoded): AudioBuffer {
  const buffer = context.createBuffer(track.channels.length, track.channels[0].length, track.sampleRate);
  track.channels.forEach((channel, c) => buffer.getChannelData(c).set(channel));
  return buffer;
}

async function micPermission(): Promise<MicPermission> {
  try {
    const status = await navigator.permissions.query({ name: "microphone" as PermissionName });
    return status.state === "granted" ? "granted" : status.state === "denied" ? "denied" : "undetermined";
  } catch {
    return "undetermined";
  }
}

const micConstraints = {
  audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false, channelCount: 1 },
};

async function requestMic(): Promise<boolean> {
  try {
    const stream = await navigator.mediaDevices.getUserMedia(micConstraints);
    stream.getTracks().forEach((track) => track.stop());
    return true;
  } catch {
    return false;
  }
}

async function decode(bytes: Uint8Array): Promise<Decoded> {
  const context = new OfflineAudioContext(2, 1, SAMPLE_RATE);
  const buffer = await context.decodeAudioData(new Uint8Array(bytes).buffer);
  const channels: Float32Array[] = [];
  for (let c = 0; c < Math.min(2, buffer.numberOfChannels); c++) channels.push(new Float32Array(buffer.getChannelData(c)));
  return { sampleRate: buffer.sampleRate, channels };
}

async function startTake({ beat, monitorGain, onLevel }: TakeOptions): Promise<TakeSession> {
  const stream = await navigator.mediaDevices.getUserMedia(micConstraints);
  const context = new AudioContext({ sampleRate: SAMPLE_RATE });
  await context.resume();
  const chunks: Float32Array[] = [];
  let frames = 0;
  const input = context.createMediaStreamSource(stream);
  const tap = context.createScriptProcessor(4096, 1, 1);
  tap.onaudioprocess = (event) => {
    const chunk = new Float32Array(event.inputBuffer.getChannelData(0));
    chunks.push(chunk);
    frames += chunk.length;
    onLevel(levelOf(chunk));
  };
  const silent = context.createGain();
  silent.gain.value = 0;
  input.connect(tap);
  tap.connect(silent);
  silent.connect(context.destination);

  let source: AudioBufferSourceNode | null = null;
  let beatStart = 0;
  if (beat) {
    const gain = context.createGain();
    gain.gain.value = monitorGain;
    source = context.createBufferSource();
    source.buffer = toBuffer(context, beat);
    source.connect(gain);
    gain.connect(context.destination);
    for (let i = 0; i < 40 && frames === 0; i++) await new Promise((resolve) => setTimeout(resolve, 25));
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
      tap.onaudioprocess = null;
      input.disconnect();
      stream.getTracks().forEach((track) => track.stop());
      await context.close();
      return { vocal: concat(chunks, frames), sampleRate: SAMPLE_RATE, beatStart };
    },
  };
}

function createPlayer(tracks: Decoded[], onEnded: () => void): Player {
  const context = new AudioContext({ sampleRate: SAMPLE_RATE });
  const buffers = tracks.map((track) => toBuffer(context, track));
  let source: AudioBufferSourceNode | null = null;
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
      context.resume().catch(() => {});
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

export const engine: Engine = { available: true, micPermission, requestMic, decode, startTake, createPlayer };
