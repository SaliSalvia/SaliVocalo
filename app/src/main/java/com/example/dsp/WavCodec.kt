package com.example.dsp

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class PcmAudio(val sampleRate: Int, val channels: Array<FloatArray>) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PcmAudio) return false
        return sampleRate == other.sampleRate && channels.contentDeepEquals(other.channels)
    }

    override fun hashCode(): Int = 31 * sampleRate + channels.contentDeepHashCode()
}

private fun writeAscii(out: ByteArray, at: Int, text: String) {
    for (i in text.indices) out[at + i] = text[i].code.toByte()
}

private fun readTag(bytes: ByteArray, at: Int): String =
    String(bytes, at, 4, Charsets.US_ASCII)

private fun wavHeader(count: Int, sampleRate: Int, dataBytes: Long): ByteArray {
    val header = ByteArray(44)
    val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    writeAscii(header, 0, "RIFF")
    buf.putInt(4, (36 + dataBytes).toInt())
    writeAscii(header, 8, "WAVE")
    writeAscii(header, 12, "fmt ")
    buf.putInt(16, 16)
    buf.putShort(20, 1.toShort())
    buf.putShort(22, count.toShort())
    buf.putInt(24, sampleRate)
    buf.putInt(28, sampleRate * count * 3)
    buf.putShort(32, (count * 3).toShort())
    buf.putShort(34, 24.toShort())
    writeAscii(header, 36, "data")
    buf.putInt(40, dataBytes.toInt())
    return header
}

/** Writes float channels (-1..1) as a 24-bit PCM WAV directly to [out], chunk by chunk, to keep memory low. */
fun writeWav24(out: OutputStream, channels: Array<FloatArray>, sampleRate: Int) {
    require(channels.isNotEmpty()) { "No audio channels" }
    val count = channels.size
    val frames = channels[0].size
    val dataBytes = frames.toLong() * count * 3L
    require(dataBytes <= 0xFFFFFFFFL - 44) { "Audio too long for a WAV file" }
    out.write(wavHeader(count, sampleRate, dataBytes))

    val chunkFrames = 2048
    val buf = ByteArray(chunkFrames * count * 3)
    var i = 0
    while (i < frames) {
        val n = min(chunkFrames, frames - i)
        var p = 0
        for (k in 0 until n) {
            for (c in 0 until count) {
                val s = channels[c][i + k].coerceIn(-1f, 1f)
                val v = (s * 8388607f).roundToInt()
                buf[p] = (v and 0xFF).toByte()
                buf[p + 1] = ((v shr 8) and 0xFF).toByte()
                buf[p + 2] = ((v shr 16) and 0xFF).toByte()
                p += 3
            }
        }
        out.write(buf, 0, p)
        i += n
    }
    out.flush()
}

/** Encodes float channels (-1..1) as 24-bit PCM WAV bytes. */
fun encodeWav24(channels: Array<FloatArray>, sampleRate: Int): ByteArray {
    val bytes = ByteArrayOutputStream(channels.sumOf { it.size } * 3 + 44)
    writeWav24(bytes, channels, sampleRate)
    return bytes.toByteArray()
}

/** Decodes 8-bit, 16-bit, 24-bit, or 32-bit PCM / 32-bit float WAV bytes (plain or EXTENSIBLE headers). */
fun decodeWav(bytes: ByteArray): PcmAudio {
    require(bytes.size >= 44 && readTag(bytes, 0) == "RIFF" && readTag(bytes, 8) == "WAVE") {
        "Not a WAV file"
    }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12
    var format = 1
    var count = 1
    var sampleRate = 44100
    var bits = 16

    while (at + 8 <= bytes.size) {
        val id = readTag(bytes, at)
        val size = buf.getInt(at + 4).toLong() and 0xFFFFFFFFL
        val body = at + 8
        if (id == "fmt " && body + 16 <= bytes.size) {
            format = buf.getShort(body).toInt() and 0xFFFF
            count = buf.getShort(body + 2).toInt() and 0xFFFF
            sampleRate = buf.getInt(body + 4)
            bits = buf.getShort(body + 14).toInt() and 0xFFFF
            if (format == 0xFFFE && body + 28 <= bytes.size) {
                // WAVE_FORMAT_EXTENSIBLE: the real format tag is the first field of the SubFormat GUID.
                format = buf.getInt(body + 24) and 0xFFFF
            }
        } else if (id == "data") {
            val width = bits / 8
            require(width > 0 && count > 0 && sampleRate > 0) { "Invalid WAV format" }
            val frameBytes = width * count
            val available = min(size, (bytes.size - body).toLong()).toInt()
            val frames = available / frameBytes
            val channels = Array(count) { FloatArray(frames) }
            var p = body
            for (i in 0 until frames) {
                for (c in 0 until count) {
                    val v = when {
                        format == 3 && bits == 32 -> buf.getFloat(p)
                        format == 3 && bits == 64 -> buf.getDouble(p).toFloat()
                        format == 1 && bits == 8 -> ((bytes[p].toInt() and 0xFF) - 128) / 128f
                        format == 1 && bits == 16 -> buf.getShort(p).toFloat() / 32768f
                        format == 1 && bits == 24 -> {
                            val b0 = bytes[p].toInt() and 0xFF
                            val b1 = bytes[p + 1].toInt() and 0xFF
                            val b2 = bytes[p + 2].toInt() and 0xFF
                            val signed = (b0 or (b1 shl 8) or (b2 shl 16)) shl 8
                            signed.toFloat() / 2147483648f
                        }
                        format == 1 && bits == 32 -> buf.getInt(p).toFloat() / 2147483648f
                        else -> throw IllegalArgumentException("Unsupported WAV sample format: $format / $bits-bit")
                    }
                    channels[c][i] = v
                    p += width
                }
            }
            return PcmAudio(sampleRate = sampleRate, channels = channels)
        }
        val advance = size + (size and 1L)
        val next = body.toLong() + advance
        if (next <= at.toLong() || next > bytes.size.toLong()) break
        at = next.toInt()
    }
    throw IllegalArgumentException("WAV file has no audio data")
}

/** Normalized RMS bar heights (0..1) for waveform rendering. */
fun computePeaks(channels: Array<FloatArray>, bars: Int, from: Int = 0): List<Float> {
    if (channels.isEmpty() || bars <= 0) return List(max(0, bars)) { 0f }
    val length = max(0, channels[0].size - from)
    if (length == 0) return List(bars) { 0f }

    val out = FloatArray(bars)
    val size = length.toDouble() / bars
    var top = 0f
    for (b in 0 until bars) {
        val start = from + floor(b * size).toInt()
        val end = from + floor((b + 1) * size).toInt()
        val stride = max(1, (end - start) / 400)
        var acc = 0.0
        var n = 0
        for (c in channels) {
            var i = start
            while (i < end && i < c.size) {
                val v = c[i].toDouble()
                acc += v * v
                n++
                i += stride
            }
        }
        val rms = if (n > 0) sqrt(acc / n).toFloat() else 0f
        out[b] = rms
        if (rms > top) top = rms
    }
    return out.map { v ->
        if (top > 0f) ((v / top) * 1000f).roundToInt() / 1000f else 0f
    }
}

/**
 * Band-limited resampling when an audio source does not match the studio sample rate.
 * Uses a windowed-sinc kernel (24 taps) so downsampling does not fold high frequencies back
 * into the audible band like linear interpolation does.
 */
fun resampleLinear(x: FloatArray, from: Int, to: Int): FloatArray {
    if (from == to || x.isEmpty()) return x
    val length = ((x.size.toLong() * to) / from).toInt()
    if (length <= 0) return FloatArray(0)
    val out = FloatArray(length)
    val step = from.toDouble() / to
    val cutoff = min(1.0, to.toDouble() / from)
    val half = 12
    for (i in 0 until length) {
        val center = i * step
        val base = floor(center).toInt()
        var acc = 0.0
        var wsum = 0.0
        val lo = max(0, base - half + 1)
        val hi = min(x.size - 1, base + half)
        for (idx in lo..hi) {
            val d = center - idx
            if (d <= -half || d >= half) continue
            val t = PI * cutoff * d
            val sinc = if (abs(t) < 1e-9) 1.0 else sin(t) / t
            val win = 0.5 + 0.5 * cos(PI * d / half)
            val w = sinc * win
            acc += x[idx] * w
            wsum += w
        }
        out[i] = if (wsum != 0.0) (acc / wsum).toFloat() else 0f
    }
    return out
}
