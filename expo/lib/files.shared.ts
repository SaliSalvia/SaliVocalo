export interface PickedAudio {
  name: string;
  bytes: Uint8Array;
}

export const AUDIO_TYPES = ["audio/mpeg", "audio/wav", "audio/x-wav", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/ogg"];

export const FILES = { raw: "raw.wav", beat: "beat.bin", master: "master.wav", mp3: "master.mp3" } as const;
