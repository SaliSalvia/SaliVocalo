package com.example.dsp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val OS_TAPS = 16
private const val OS_HALF = OS_TAPS / 2 - 1

private val osPhases: Array<DoubleArray> = Array(3) { idx ->
    val p = idx + 1
    val h = DoubleArray(OS_TAPS)
    var sum = 0.0
    for (k in 0 until OS_TAPS) {
        val t = p / 4.0 - (k - OS_HALF)
        val sinc = if (abs(t) < 1e-9) 1.0 else sin(PI * t) / (PI * t)
        val window = 0.5 + 0.5 * cos((PI * t) / (OS_TAPS / 2.0))
        h[k] = sinc * window
        sum += h[k]
    }
    for (k in 0 until OS_TAPS) h[k] /= sum
    h
}

private fun kWeighting(sampleRate: Int): Pair<Biquad, Biquad> {
    val f0 = 1681.974450955533
    val gain = 3.999843853973347
    val q = 0.7071752369554196
    val k = tan((PI * f0) / sampleRate)
    val vh = 10.0.pow(gain / 20.0)
    val vb = vh.pow(0.4996667741545416)
    val a0 = 1.0 + k / q + k * k
    val shelf = Biquad.custom(
        (vh + (vb * k) / q + k * k) / a0,
        (2.0 * (k * k - vh)) / a0,
        (vh - (vb * k) / q + k * k) / a0,
        (2.0 * (k * k - 1.0)) / a0,
        (1.0 - k / q + k * k) / a0,
    )
    val f1 = 38.13547087602444
    val q1 = 0.5003270373238773
    val k1 = tan((PI * f1) / sampleRate)
    val d = 1.0 + k1 / q1 + k1 * k1
    val high = Biquad.custom(1.0, -2.0, 1.0, (2.0 * (k1 * k1 - 1.0)) / d, (1.0 - k1 / q1 + k1 * k1) / d)
    return shelf to high
}

/** Integrated loudness in LUFS (ITU-R BS.1770 / EBU R128 gating). Returns Double.NEGATIVE_INFINITY for silence. */
fun integratedLufs(channels: Array<FloatArray>, sampleRate: Int): Double {
    if (channels.isEmpty()) return Double.NEGATIVE_INFINITY
    val step = (sampleRate * 0.1).roundToInt().coerceAtLeast(1)
    val length = channels[0].size
    val steps = length / step
    if (steps < 4) return Double.NEGATIVE_INFINITY

    val sums = DoubleArray(steps)
    for (channel in channels) {
        val (shelf, high) = kWeighting(sampleRate)
        for (s in 0 until steps) {
            var acc = 0.0
            val base = s * step
            for (i in 0 until step) {
                val y = high.step(shelf.step(channel[base + i].toDouble()))
                acc += y * y
            }
            sums[s] += acc
        }
    }

    val blocks = steps - 3
    val power = DoubleArray(blocks) { b ->
        (sums[b] + sums[b + 1] + sums[b + 2] + sums[b + 3]) / (4.0 * step)
    }
    val absolute = 10.0.pow((-70.0 + 0.691) / 10.0)
    var sum = 0.0
    var count = 0
    for (b in 0 until blocks) {
        if (power[b] > absolute) {
            sum += power[b]
            count++
        }
    }
    if (count == 0) return Double.NEGATIVE_INFINITY

    val relative = (sum / count) * 0.1
    sum = 0.0
    count = 0
    for (b in 0 until blocks) {
        if (power[b] > absolute && power[b] > relative) {
            sum += power[b]
            count++
        }
    }
    return if (count > 0) -0.691 + 10.0 * log10(sum / count) else Double.NEGATIVE_INFINITY
}

private fun interPeak(x: FloatArray, i: Int): Double {
    var peak = abs(x[i].toDouble())
    if (i < OS_HALF || i + OS_TAPS - OS_HALF > x.size) return peak
    val base = i - OS_HALF
    for (p in 0 until 3) {
        val h = osPhases[p]
        var v = 0.0
        for (k in 0 until OS_TAPS) v += x[base + k] * h[k]
        val av = abs(v)
        if (av > peak) peak = av
    }
    return peak
}

/** True peak in dBTP across all channels. */
fun truePeakDb(channels: Array<FloatArray>): Double {
    var samplePeak = 0.0
    for (c in channels) {
        for (i in c.indices) {
            val av = abs(c[i].toDouble())
            if (av > samplePeak) samplePeak = av
        }
    }
    var peak = samplePeak
    val near = samplePeak * 0.5
    for (c in channels) {
        for (i in c.indices) {
            if (abs(c[i].toDouble()) >= near || (i + 1 < c.size && abs(c[i + 1].toDouble()) >= near)) {
                val v = interPeak(c, i)
                if (v > peak) peak = v
            }
        }
    }
    return if (peak > 0.0) 20.0 * log10(peak) else Double.NEGATIVE_INFINITY
}

private suspend fun limit(channels: Array<FloatArray>, sampleRate: Int, ceilingDb: Double) {
    val length = channels[0].size
    val ceiling = 10.0.pow((ceilingDb - 0.2) / 20.0)
    val look = max(8, (sampleRate * 0.005).roundToInt())
    val need = FloatArray(length)
    val releaseCoef = exp(-1.0 / (0.08 * sampleRate))
    val watch = ceiling * 0.6
    var held = 1.0

    for (i in 0 until length) {
        var peak = 0.0
        for (c in channels) {
            val a = abs(c[i].toDouble())
            val b = if (i + 1 < length) abs(c[i + 1].toDouble()) else 0.0
            val v = if (a >= watch || b >= watch) interPeak(c, i) else a
            if (v > peak) peak = v
        }
        val g = if (peak > ceiling) ceiling / peak else 1.0
        held = min(g, 1.0 - (1.0 - held) * releaseCoef)
        need[i] = held.toFloat()
        if ((i and 0xffff) == 0) {
            currentCoroutineContext().ensureActive()
            yield()
        }
    }

    val minimum = FloatArray(length)
    val qSize = look + 1
    val queue = IntArray(qSize)
    var head = 0
    var tail = 0
    var next = 0
    for (i in 0 until length) {
        val end = min(length - 1, i + look - 1)
        while (next <= end) {
            while (tail > head && need[queue[(tail - 1) % qSize]] >= need[next]) tail--
            queue[tail % qSize] = next
            tail++
            next++
        }
        while (queue[head % qSize] < i) head++
        minimum[i] = need[queue[head % qSize]]
        if ((i and 0xffff) == 0) {
            currentCoroutineContext().ensureActive()
            yield()
        }
    }

    var acc = 0.0
    for (i in 0 until length) {
        acc += minimum[i]
        if (i >= look) acc -= minimum[i - look]
        val count = if (i < look) i + 1 else look
        need[i] = min(1.0, acc / count).toFloat()
    }
    for (i in 0 until min(look, length)) need[i] = min(need[i], minimum[i])
    for (c in channels) {
        for (i in 0 until length) c[i] *= need[i]
    }
}

/**
 * Mid/Side mastering polish: mono-centers sub bass (< 140 Hz) for punchy clarity
 * and gently widens upper stereo image (+14% side lift).
 */
private fun enhanceStereoWidth(channels: Array<FloatArray>, sampleRate: Int) {
    if (channels.size < 2) return
    val left = channels[0]
    val right = channels[1]
    val len = left.size
    val sideHp = Biquad.highpass(sampleRate, 140.0)
    val sideWidth = 1.14
    for (i in 0 until len) {
        val mid = 0.5 * (left[i] + right[i])
        val side = 0.5 * (left[i] - right[i])
        val sideHigh = sideHp.step(side) * sideWidth
        left[i] = (mid + sideHigh).toFloat()
        right[i] = (mid - sideHigh).toFloat()
    }
}

/** Gentle stereo-linked master bus glue compressor (1.8:1, 28 ms attack, 160 ms release). */
private fun masterGlueCompress(channels: Array<FloatArray>, sampleRate: Int) {
    val len = channels[0].size
    val left = channels[0]
    val right = if (channels.size > 1) channels[1] else left
    val attack = exp(-1.0 / (0.028 * sampleRate))
    val release = exp(-1.0 / (0.16 * sampleRate))
    val threshold = -13.0
    val knee = 6.0
    val slope = 1.0 - 1.0 / 1.8
    var env = 0.0
    for (i in 0 until len) {
        val peak = max(abs(left[i].toDouble()), abs(right[i].toDouble()))
        env = if (peak > env) attack * env + (1.0 - attack) * peak else release * env + (1.0 - release) * peak
        var red = 0.0
        if (env > 1e-4) {
            val over = 20.0 * log10(env) - threshold
            red = when {
                over > knee / 2.0 -> over * slope
                over > -knee / 2.0 -> (slope * (over + knee / 2.0) * (over + knee / 2.0)) / (2.0 * knee)
                else -> 0.0
            }
        }
        if (red > 0.0) {
            val g = 10.0.pow(-red / 20.0).toFloat()
            left[i] *= g
            if (right !== left) right[i] *= g
        }
    }
}

data class MasterMeasurement(val lufs: Double, val truePeakDb: Double)

/**
 * Masters in place:
 * Plus mode adds mono-safe M/S stereo widening, gentle tonal polish shelves, and bus glue compression
 * before iterative LUFS normalization and 4x oversampled look-ahead true-peak limiting.
 */
suspend fun master(
    channels: Array<FloatArray>,
    sampleRate: Int,
    targetLufs: Double,
    ceilingDb: Double = -1.0,
    plusMode: Boolean = false,
    onProgress: ((Float) -> Unit)? = null,
): MasterMeasurement {
    var lufs = integratedLufs(channels, sampleRate)
    if (!lufs.isFinite()) return MasterMeasurement(lufs, Double.NEGATIVE_INFINITY)

    if (plusMode) {
        for (c in channels) {
            Biquad.lowshelf(sampleRate, 75.0, 0.7).run(c)
            Biquad.highshelf(sampleRate, 11000.0, 0.8).run(c)
        }
        enhanceStereoWidth(channels, sampleRate)
        masterGlueCompress(channels, sampleRate)
        onProgress?.invoke(0.08f)
        yield()
        lufs = integratedLufs(channels, sampleRate)
        if (!lufs.isFinite()) return MasterMeasurement(lufs, Double.NEGATIVE_INFINITY)
    }

    for (round in 0 until 4) {
        val delta = targetLufs - lufs
        if (round > 0 && abs(delta) < 0.2) break
        val gain = 10.0.pow(min(delta, 40.0) / 20.0).toFloat()
        for (c in channels) {
            for (i in c.indices) c[i] *= gain
        }
        onProgress?.invoke(0.12f + round * 0.21f)
        yield()
        limit(channels, sampleRate, ceilingDb)
        lufs = integratedLufs(channels, sampleRate)
        onProgress?.invoke(0.32f + round * 0.21f)
        yield()
    }
    onProgress?.invoke(1f)
    return MasterMeasurement(lufs = lufs, truePeakDb = truePeakDb(channels))
}
