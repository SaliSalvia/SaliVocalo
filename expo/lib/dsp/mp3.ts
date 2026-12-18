import { Mp3Encoder } from "@breezystack/lamejs";

import { breathe } from "./fft";

const FRAME = 1152;
const CHUNK = FRAME * 16;

/** Constant-bitrate stereo MP3. */
export async function encodeMp3(
  channels: Float32Array[],
  sampleRate: number,
  kbps = 320,
  onProgress?: (fraction: number) => void,
): Promise<Uint8Array> {
  const left = channels[0];
  const right = channels[1] ?? channels[0];
  const encoder = new Mp3Encoder(2, sampleRate, kbps);
  const parts: Uint8Array[] = [];
  let total = 0;
  const l = new Int16Array(CHUNK);
  const r = new Int16Array(CHUNK);
  for (let at = 0; at < left.length; at += CHUNK) {
    const n = Math.min(CHUNK, left.length - at);
    for (let i = 0; i < n; i++) {
      l[i] = Math.max(-32768, Math.min(32767, Math.round(left[at + i] * 32767)));
      r[i] = Math.max(-32768, Math.min(32767, Math.round(right[at + i] * 32767)));
    }
    const out = encoder.encodeBuffer(n === CHUNK ? l : l.subarray(0, n), n === CHUNK ? r : r.subarray(0, n));
    if (out.length) {
      parts.push(new Uint8Array(out));
      total += out.length;
    }
    onProgress?.(at / left.length);
    await breathe();
  }
  const tail = encoder.flush();
  if (tail.length) {
    parts.push(new Uint8Array(tail));
    total += tail.length;
  }
  const bytes = new Uint8Array(total);
  let p = 0;
  for (const part of parts) {
    bytes.set(part, p);
    p += part.length;
  }
  onProgress?.(1);
  return bytes;
}
