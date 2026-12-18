export interface Pcm {
  sampleRate: number;
  channels: Float32Array[];
}

function ascii(out: Uint8Array, at: number, text: string) {
  for (let i = 0; i < text.length; i++) out[at + i] = text.charCodeAt(i);
}

/** 24-bit PCM WAV. */
export function encodeWav24(channels: Float32Array[], sampleRate: number): Uint8Array {
  const count = channels.length;
  const frames = channels[0].length;
  const dataBytes = frames * count * 3;
  const out = new Uint8Array(44 + dataBytes);
  const view = new DataView(out.buffer);
  ascii(out, 0, "RIFF");
  view.setUint32(4, 36 + dataBytes, true);
  ascii(out, 8, "WAVE");
  ascii(out, 12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, count, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * count * 3, true);
  view.setUint16(32, count * 3, true);
  view.setUint16(34, 24, true);
  ascii(out, 36, "data");
  view.setUint32(40, dataBytes, true);
  let p = 44;
  for (let i = 0; i < frames; i++) {
    for (let c = 0; c < count; c++) {
      let s = channels[c][i];
      if (s > 1) s = 1;
      else if (s < -1) s = -1;
      const v = Math.round(s * 8388607);
      out[p] = v & 255;
      out[p + 1] = (v >> 8) & 255;
      out[p + 2] = (v >> 16) & 255;
      p += 3;
    }
  }
  return out;
}

/** Reads 16-bit, 24-bit and 32-bit float PCM WAV files. */
export function decodeWav(bytes: Uint8Array): Pcm {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const tag = (at: number) => String.fromCharCode(bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]);
  if (tag(0) !== "RIFF" || tag(8) !== "WAVE") throw new Error("Not a WAV file");
  let at = 12;
  let format = 1;
  let count = 1;
  let sampleRate = 44100;
  let bits = 16;
  while (at + 8 <= bytes.length) {
    const id = tag(at);
    const size = view.getUint32(at + 4, true);
    const body = at + 8;
    if (id === "fmt ") {
      format = view.getUint16(body, true);
      count = view.getUint16(body + 2, true);
      sampleRate = view.getUint32(body + 4, true);
      bits = view.getUint16(body + 14, true);
    } else if (id === "data") {
      const width = bits / 8;
      const frames = Math.floor(Math.min(size, bytes.length - body) / (width * count));
      const channels = Array.from({ length: count }, () => new Float32Array(frames));
      let p = body;
      for (let i = 0; i < frames; i++) {
        for (let c = 0; c < count; c++) {
          let v: number;
          if (format === 3) v = view.getFloat32(p, true);
          else if (bits === 16) v = view.getInt16(p, true) / 32768;
          else if (bits === 24) v = ((bytes[p] | (bytes[p + 1] << 8) | (bytes[p + 2] << 16)) << 8) / 2147483648;
          else throw new Error("Unsupported WAV sample size");
          channels[c][i] = v;
          p += width;
        }
      }
      return { sampleRate, channels };
    }
    at = body + size + (size & 1);
  }
  throw new Error("WAV file has no audio data");
}

/** Bar heights (0..1) for a waveform drawing. */
export function computePeaks(channels: Float32Array[], bars: number, from = 0): number[] {
  const length = Math.max(0, channels[0].length - from);
  const out = new Array<number>(bars).fill(0);
  if (!length) return out;
  const size = length / bars;
  let top = 0;
  for (let b = 0; b < bars; b++) {
    const start = from + Math.floor(b * size);
    const end = from + Math.floor((b + 1) * size);
    const stride = Math.max(1, Math.floor((end - start) / 400));
    let acc = 0;
    let n = 0;
    for (const c of channels) {
      for (let i = start; i < end; i += stride) {
        acc += c[i] * c[i];
        n++;
      }
    }
    out[b] = n ? Math.sqrt(acc / n) : 0;
    if (out[b] > top) top = out[b];
  }
  return out.map((v) => (top > 0 ? Math.round((v / top) * 1000) / 1000 : 0));
}
