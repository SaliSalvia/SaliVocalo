package com.example.dsp

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val DECIMATE = 4

data class AlignmentResult(val lag: Int, val confidence: Double)

private fun prepare(x: FloatArray, count: Int): DoubleArray {
    val out = DoubleArray(count)
    var prev = 0.0
    for (i in 0 until count) {
        var sum = 0.0
        val base = i * DECIMATE
        for (j in 0 until DECIMATE) sum += x[base + j]
        val v = sum / DECIMATE
        // First difference whitens the signal so the correlation peak is sharp.
        out[i] = v - prev
        prev = v
    }
    return out
}

/**
 * Finds where the beat (`ref`) starts inside the recording (`mic`), in samples.
 * A positive lag means the beat is heard `lag` samples after the recording began.
 * Plus mode expands the search window and fine sample refinement range.
 */
fun findLag(
    ref: FloatArray,
    mic: FloatArray,
    sampleRate: Int,
    plusMode: Boolean = false,
): AlignmentResult {
    val searchSeconds = if (plusMode) 30 else 20
    val limit = sampleRate * searchSeconds
    val m = min(mic.size, limit) / DECIMATE
    val r = min(ref.size, limit) / DECIMATE
    if (m < 64 || r < 64) return AlignmentResult(lag = 0, confidence = 0.0)

    val n = nextPow2(m + r)
    val fft = Fft(n)
    val aRe = DoubleArray(n)
    val aIm = DoubleArray(n)
    val bRe = DoubleArray(n)
    val bIm = DoubleArray(n)

    val micPrep = prepare(mic, m)
    val refPrep = prepare(ref, r)
    System.arraycopy(micPrep, 0, aRe, 0, m)
    System.arraycopy(refPrep, 0, bRe, 0, r)

    fft.transform(aRe, aIm)
    fft.transform(bRe, bIm)
    for (i in 0 until n) {
        val re = aRe[i] * bRe[i] + aIm[i] * bIm[i]
        val im = aIm[i] * bRe[i] - aRe[i] * bIm[i]
        aRe[i] = re
        aIm[i] = im
    }
    fft.transform(aRe, aIm, inverse = true)

    val rate = sampleRate.toDouble() / DECIMATE
    val minLag = -floor(0.15 * rate).toInt()
    val maxLag = min(floor(3.5 * rate).toInt(), m - 1)
    var best = 0
    var bestAbs = -1.0
    var total = 0.0
    var count = 0
    for (l in minLag..maxLag) {
        val idx = if (l < 0) n + l else l
        val v = abs(aRe[idx])
        total += v
        count++
        if (v > bestAbs) {
            bestAbs = v
            best = l
        }
    }
    val confidence = if (count > 0) bestAbs / (total / count + 1e-12) else 0.0

    // Refine to the exact sample around the coarse estimate.
    val span = min(ref.size, sampleRate * if (plusMode) 14 else 10)
    val radius = if (plusMode) DECIMATE * 2 else DECIMATE
    var fine = best * DECIMATE
    var fineAbs = -1.0
    for (l in (best * DECIMATE - radius)..(best * DECIMATE + radius)) {
        var sum = 0.0
        val start = max(0, -l)
        val end = min(span, mic.size - l)
        for (i in start until end) sum += mic[i + l].toDouble() * ref[i].toDouble()
        val v = abs(sum)
        if (v > fineAbs) {
            fineAbs = v
            fine = l
        }
    }
    return AlignmentResult(lag = fine, confidence = confidence)
}
