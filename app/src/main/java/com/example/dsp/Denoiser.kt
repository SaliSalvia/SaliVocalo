package com.example.dsp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val DENOISE_N = 1024
private const val DENOISE_HOP = 256
private const val DENOISE_BINS = DENOISE_N / 2 + 1
private const val REVERB_DELAY = 9

/**
 * Spectral noise gate plus late-reverb subtraction.
 * In Plus mode, applies Ephraim-Malah decision-directed Wiener SNR smoothing to prevent
 * musical-noise artifacts while achieving noticeably cleaner room & hiss suppression.
 */
suspend fun denoise(
    x: FloatArray,
    plusMode: Boolean = false,
    onProgress: ((Float) -> Unit)? = null,
): FloatArray {
    val overSubtract = if (plusMode) 2.5 else 2.0
    val floor = if (plusMode) 0.06 else 0.1
    val reverbAmount = if (plusMode) 0.24 else 0.18
    val dryMin = if (plusMode) 0.28 else 0.35

    val length = x.size
    val out = FloatArray(length)
    val fft = Fft(DENOISE_N)
    val win = DoubleArray(DENOISE_N) { i -> 0.5 - 0.5 * cos((2.0 * PI * i) / DENOISE_N) }
    val re = DoubleArray(DENOISE_N)
    val im = DoubleArray(DENOISE_N)

    val coarse = if (length >= DENOISE_N) (length - DENOISE_N) / (DENOISE_N / 2) + 1 else 0
    val noise = DoubleArray(DENOISE_BINS)
    if (coarse > 0) {
        val energies = ArrayList<Pair<Double, Int>>(coarse)
        for (t in 0 until coarse) {
            val at = t * (DENOISE_N / 2)
            var e = 0.0
            for (i in 0 until DENOISE_N) {
                val v = x[at + i].toDouble()
                e += v * v
            }
            if (e > 1e-9) energies.add(e to at)
        }
        energies.sortBy { it.first }
        val take = min(energies.size, max(8, min(450, (energies.size * 0.1).toInt())))
        for (q in 0 until take) {
            val at = energies[q].second
            for (i in 0 until DENOISE_N) re[i] = x[at + i] * win[i]
            im.fill(0.0)
            fft.transform(re, im)
            for (k in 0 until DENOISE_BINS) noise[k] += (re[k] * re[k] + im[k] * im[k]) / take
        }
        onProgress?.invoke(0.05f)
        yield()
    }

    val smooth = DoubleArray(DENOISE_BINS)
    val history = DoubleArray(REVERB_DELAY * DENOISE_BINS)
    val gain = DoubleArray(DENOISE_BINS)
    val prevGain = DoubleArray(DENOISE_BINS) { 1.0 }
    val prevCleanPow = DoubleArray(DENOISE_BINS)
    val frames = ceil(length.toDouble() / DENOISE_HOP).toInt() + 3
    val norm = 1.0 / 1.5

    for (t in 0 until frames) {
        val start = t * DENOISE_HOP - (DENOISE_N - DENOISE_HOP)
        for (i in 0 until DENOISE_N) {
            val s = start + i
            re[i] = if (s in 0 until length) x[s] * win[i] else 0.0
        }
        im.fill(0.0)
        fft.transform(re, im)

        val slot = (t % REVERB_DELAY) * DENOISE_BINS
        for (k in 0 until DENOISE_BINS) {
            val p = re[k] * re[k] + im[k] * im[k]
            val ps = if (t == 0) p else 0.5 * smooth[k] + 0.5 * p
            smooth[k] = ps
            val late = reverbAmount * history[slot + k]
            history[slot + k] = ps

            val gate = if (plusMode) {
                val nPow = noise[k] + 1e-12
                val postSnr = ps / nPow
                val xi = 0.88 * (prevCleanPow[k] / nPow) + 0.12 * max(0.0, postSnr - 1.0)
                val wiener = xi / (xi + overSubtract * 0.55)
                val specSub = sqrt(max(0.0, 1.0 - (overSubtract * noise[k]) / (ps + 1e-12)))
                val blended = 0.65 * wiener + 0.35 * specSub
                val gNoise = max(floor, blended)
                prevCleanPow[k] = gNoise * gNoise * ps
                gNoise
            } else {
                max(floor, sqrt(max(0.0, 1.0 - (overSubtract * noise[k]) / (ps + 1e-12))))
            }

            val dry = max(dryMin, 1.0 - (0.85 * late) / (ps + 1e-12))
            gain[k] = gate * dry
        }
        for (k in 0 until DENOISE_BINS) {
            val lo = gain[if (k > 0) k - 1 else k]
            val hi = gain[if (k < DENOISE_BINS - 1) k + 1 else k]
            val decay = if (plusMode) 0.82 else 0.85
            val g = max(0.25 * lo + 0.5 * gain[k] + 0.25 * hi, prevGain[k] * decay)
            prevGain[k] = g
            re[k] *= g
            im[k] *= g
        }
        for (k in 1 until DENOISE_N / 2) {
            re[DENOISE_N - k] = re[k]
            im[DENOISE_N - k] = -im[k]
        }
        fft.transform(re, im, inverse = true)
        for (i in 0 until DENOISE_N) {
            val s = start + i
            if (s in 0 until length) out[s] += (re[i] * win[i] * norm).toFloat()
        }
        if ((t and 31) == 0) {
            currentCoroutineContext().ensureActive()
            onProgress?.invoke(0.05f + (0.95f * t) / frames)
            yield()
        }
    }
    onProgress?.invoke(1f)
    return out
}
