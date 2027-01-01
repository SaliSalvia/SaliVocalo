package com.example.dsp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val N = 1024
private const val HOP = 512
private const val BINS = N / 2 + 1
private const val MIN_TRUST = 0.06

/**
 * Removes the beat that leaked from the phone speaker into the microphone.
 * `ref` is the beat already lined up with `mic` (same length, same timeline).
 * Plus mode expands the multi-tap adaptive filter from 8 to 12 taps with deeper convergence
 * and tighter Wiener residual bleed suppression — ideal for loud smartphone stereo speakers.
 */
suspend fun cancelLeak(
    mic: FloatArray,
    ref: FloatArray,
    sampleRate: Int,
    plusMode: Boolean = false,
    onProgress: ((Float) -> Unit)? = null,
): FloatArray {
    val taps = if (plusMode) 12 else 8
    val warmSeconds = if (plusMode) 30 else 20
    val residualFloor = if (plusMode) 0.14 else 0.2
    val residualWeight = if (plusMode) 0.16 else 0.1

    val length = mic.size
    val out = FloatArray(length)
    val fft = Fft(N)
    val win = DoubleArray(N) { i -> sin((PI * i) / N) }

    val wRe = DoubleArray(taps * BINS)
    val wIm = DoubleArray(taps * BINS)
    val hRe = DoubleArray(taps * BINS)
    val hIm = DoubleArray(taps * BINS)
    val xRe = DoubleArray(N)
    val xIm = DoubleArray(N)
    val yRe = DoubleArray(N)
    val yIm = DoubleArray(N)
    val estRe = DoubleArray(BINS)
    val estIm = DoubleArray(BINS)
    val power = DoubleArray(BINS)
    val estPow = DoubleArray(BINS)
    val errPow = DoubleArray(BINS)
    val floor = DoubleArray(BINS)
    val trust = DoubleArray(BINS) { 1.0 }
    val offs = IntArray(taps)
    val frames = ceil(length.toDouble() / HOP).toInt() + 1

    suspend fun pass(frameCount: Int, mu: Double, write: Boolean, from: Float, to: Float) {
        hRe.fill(0.0)
        hIm.fill(0.0)
        var pos = 0
        for (t in 0 until frameCount) {
            val start = t * HOP - HOP
            for (i in 0 until N) {
                val s = start + i
                if (s in 0 until length) {
                    val w = win[i]
                    xRe[i] = ref[s] * w
                    yRe[i] = mic[s] * w
                } else {
                    xRe[i] = 0.0
                    yRe[i] = 0.0
                }
            }
            xIm.fill(0.0)
            yIm.fill(0.0)
            fft.transform(xRe, xIm)
            fft.transform(yRe, yIm)

            pos = (pos + 1) % taps
            val slot = pos * BINS
            System.arraycopy(xRe, 0, hRe, slot, BINS)
            System.arraycopy(xIm, 0, hIm, slot, BINS)
            for (l in 0 until taps) offs[l] = ((pos - l + taps) % taps) * BINS

            estRe.fill(0.0)
            estIm.fill(0.0)
            System.arraycopy(floor, 0, power, 0, BINS)
            for (l in 0 until taps) {
                val o = offs[l]
                val wo = l * BINS
                for (k in 0 until BINS) {
                    val xr = hRe[o + k]
                    val xi = hIm[o + k]
                    val wr = wRe[wo + k]
                    val wi = wIm[wo + k]
                    estRe[k] += wr * xr - wi * xi
                    estIm[k] += wr * xi + wi * xr
                    power[k] += xr * xr + xi * xi
                }
            }
            for (k in 0 until BINS) {
                yRe[k] -= estRe[k]
                yIm[k] -= estIm[k]
                val s2 = estRe[k] * estRe[k] + estIm[k] * estIm[k]
                val e2 = yRe[k] * yRe[k] + yIm[k] * yIm[k]
                estPow[k] = 0.9 * estPow[k] + 0.1 * s2
                errPow[k] = 0.9 * errPow[k] + 0.1 * e2
                trust[k] = max(MIN_TRUST, estPow[k] / (estPow[k] + errPow[k] + 1e-12))
            }
            for (l in 0 until taps) {
                val o = offs[l]
                val wo = l * BINS
                for (k in 0 until BINS) {
                    val g = (mu * trust[k]) / power[k]
                    val xr = hRe[o + k]
                    val xi = hIm[o + k]
                    val er = yRe[k]
                    val ei = yIm[k]
                    wRe[wo + k] += g * (er * xr + ei * xi)
                    wIm[wo + k] += g * (ei * xr - er * xi)
                }
            }

            if (write) {
                for (k in 0 until BINS) {
                    val e2 = yRe[k] * yRe[k] + yIm[k] * yIm[k]
                    val s2 = estRe[k] * estRe[k] + estIm[k] * estIm[k]
                    val gain = max(residualFloor, e2 / (e2 + residualWeight * s2 + 1e-12))
                    yRe[k] *= gain
                    yIm[k] *= gain
                }
                for (k in 1 until N / 2) {
                    yRe[N - k] = yRe[k]
                    yIm[N - k] = -yIm[k]
                }
                fft.transform(yRe, yIm, inverse = true)
                for (i in 0 until N) {
                    val s = start + i
                    if (s in 0 until length) out[s] += (yRe[i] * win[i]).toFloat()
                }
            }
            if ((t and 15) == 0) {
                currentCoroutineContext().ensureActive()
                if (frameCount > 0) onProgress?.invoke(from + ((to - from) * t) / frameCount)
                yield()
            }
        }
    }

    var totalPower = 0.0
    var t = 0
    while (t < frames) {
        val start = t * HOP - HOP
        for (i in 0 until N) {
            val s = start + i
            xRe[i] = if (s in 0 until length) ref[s] * win[i] else 0.0
        }
        xIm.fill(0.0)
        fft.transform(xRe, xIm)
        for (k in 0 until BINS) floor[k] += xRe[k] * xRe[k] + xIm[k] * xIm[k]
        if ((t and 62) == 0) {
            currentCoroutineContext().ensureActive()
            yield()
        }
        t += 2
    }
    val counted = ceil(frames / 2.0).coerceAtLeast(1.0)
    for (k in 0 until BINS) totalPower += floor[k] / counted
    for (k in 0 until BINS) floor[k] = (taps * floor[k]) / counted + (1e-4 * totalPower) / BINS + 1e-9

    val warm = min(frames, ceil((warmSeconds.toDouble() * sampleRate) / HOP).toInt())
    if (plusMode) {
        pass(warm, 0.55, write = false, from = 0f, to = 0.08f)
        pass(warm, 0.45, write = false, from = 0.08f, to = 0.16f)
        pass(warm, 0.30, write = false, from = 0.16f, to = 0.24f)
        pass(frames, 0.22, write = true, from = 0.24f, to = 1f)
    } else {
        pass(warm, 0.5, write = false, from = 0f, to = 0.1f)
        pass(warm, 0.5, write = false, from = 0.1f, to = 0.2f)
        pass(frames, 0.25, write = true, from = 0.2f, to = 1f)
    }
    onProgress?.invoke(1f)
    return out
}
