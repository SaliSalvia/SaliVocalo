package com.example.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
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

/** Encodes float channels (-1..1) as 24-bit PCM WAV bytes. */
fun encodeWav24(channels: Array<FloatArray>, sampleRate: Int): ByteArray {
    val count = channels.size
    val frames = channels[0].size
    val dataBytes = frames * count * 3
    val out = ByteArray(44 + dataBytes)
    val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

    writeAscii(out, 0, "RIFF")
    buf.putInt(4, 36 + dataBytes)
    writeAscii(out, 8, "WAVE")
    writeAscii(out, 12, "fmt ")
    buf.putInt(16, 16)
    buf.putShort(20, 1.toShort())
    buf.putShort(22, count.toShort())
    buf.putInt(24, sampleRate)
    buf.putInt(28, sampleRate * count * 3)
    buf.putShort(32, (count * 3).toShort())
    buf.putShort(34, 24.toShort())
    writeAscii(out, 36, "data")
    buf.putInt(40, dataBytes)

    var p = 44
    for (i in 0 until frames) {
        for (c in 0 until count) {
            val s = channels[c][i].coerceIn(-1f, 1f)
            val v = (s * 8388607f).roundToInt()
            out[p] = (v and 0xFF).toByte()
            out[p + 1] = ((v shr 8) and 0xFF).toByte()
            out[p + 2] = ((v shr 16) and 0xFF).toByte()
            p += 3
        }
    }
    return out
}

/** Decodes 16-bit, 24-bit, or 32-bit float PCM WAV bytes. */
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
        if (id == "fmt ") {
            format = buf.getShort(body).toInt() and 0xFFFF
            count = buf.getShort(body + 2).toInt() and 0xFFFF
            sampleRate = buf.getInt(body + 4)
            bits = buf.getShort(body + 14).toInt() and 0xFFFF
        } else if (id == "data") {
            val width = bits / 8
            require(width > 0 && count > 0) { "Invalid WAV format" }
            val available = min(size, (bytes.size - body).toLong()).toInt()
            val frames = available / (width * count)
            val channels = Array(count) { FloatArray(frames) }
            var p = body
            for (i in 0 until frames) {
                for (c in 0 until count) {
                    val v = when {
                        format == 3 && bits == 32 -> buf.getFloat(p)
                        bits == 16 -> buf.getShort(p).toFloat() / 32768f
                        bits == 24 -> {
                            val b0 = bytes[p].toInt() and 0xFF
                            val b1 = bytes[p + 1].toInt() and 0xFF
                            val b2 = bytes[p + 2].toInt() and 0xFF
                            val signed = (b0 or (b1 shl 8) or (b2 shl 16)) shl 8
                            signed.toFloat() / 2147483648f
                        }
                        else -> throw IllegalArgumentException("Unsupported WAV sample size: $bits")
                    }
                    channels[c][i] = v
                    p += width
                }
            }
            return PcmAudio(sampleRate = sampleRate, channels = channels)
        }
        at = (body + size + (size and 1L)).toInt()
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

/** Linear resampling when an audio source does not match the studio sample rate. */
fun resampleLinear(x: FloatArray, from: Int, to: Int): FloatArray {
    if (from == to || x.isEmpty()) return x
    val length = ((x.size.toLong() * to) / from).toInt()
    val out = FloatArray(length)
    val step = from.toDouble() / to
    for (i in 0 until length) {
        val p = i * step
        val a = floor(p).toInt()
        val b = min(x.size - 1, a + 1)
        val frac = (p - a).toFloat()
        out[i] = x[a] + (x[b] - x[a]) * frac
    }
    return out
}
