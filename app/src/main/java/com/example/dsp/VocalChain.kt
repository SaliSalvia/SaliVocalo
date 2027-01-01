package com.example.dsp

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
import kotlin.math.sqrt
import kotlin.math.tanh

/** One second-order filter section (RBJ cookbook designs), transposed direct form II. */
class Biquad(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun step(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun run(buf: FloatArray) {
        for (i in buf.indices) buf[i] = step(buf[i].toDouble()).toFloat()
    }

    companion object {
        private const val SQRT1_2 = 0.7071067811865476
        private const val SQRT2 = 1.4142135623730951

        fun highpass(sampleRate: Int, freq: Double, q: Double = SQRT1_2): Biquad {
            val w = (2.0 * PI * freq) / sampleRate
            val alpha = sin(w) / (2.0 * q)
            val c = cos(w)
            val a0 = 1.0 + alpha
            return Biquad(
                (1.0 + c) / 2.0 / a0,
                -(1.0 + c) / a0,
                (1.0 + c) / 2.0 / a0,
                (-2.0 * c) / a0,
                (1.0 - alpha) / a0,
            )
        }

        fun lowpass(sampleRate: Int, freq: Double, q: Double = SQRT1_2): Biquad {
            val w = (2.0 * PI * freq) / sampleRate
            val alpha = sin(w) / (2.0 * q)
            val c = cos(w)
            val a0 = 1.0 + alpha
            return Biquad(
                (1.0 - c) / 2.0 / a0,
                (1.0 - c) / a0,
                (1.0 - c) / 2.0 / a0,
                (-2.0 * c) / a0,
                (1.0 - alpha) / a0,
            )
        }

        fun peaking(sampleRate: Int, freq: Double, gainDb: Double, q: Double): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w = (2.0 * PI * freq) / sampleRate
            val alpha = sin(w) / (2.0 * q)
            val c = cos(w)
            val a0 = 1.0 + alpha / a
            return Biquad(
                (1.0 + alpha * a) / a0,
                (-2.0 * c) / a0,
                (1.0 - alpha * a) / a0,
                (-2.0 * c) / a0,
                (1.0 - alpha / a) / a0,
            )
        }

        fun highshelf(sampleRate: Int, freq: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w = (2.0 * PI * freq) / sampleRate
            val c = cos(w)
            val alpha = (sin(w) / 2.0) * SQRT2
            val r = 2.0 * sqrt(a) * alpha
            val a0 = a + 1.0 - (a - 1.0) * c + r
            return Biquad(
                (a * (a + 1.0 + (a - 1.0) * c + r)) / a0,
                (-2.0 * a * (a - 1.0 + (a + 1.0) * c)) / a0,
                (a * (a + 1.0 + (a - 1.0) * c - r)) / a0,
                (2.0 * (a - 1.0 - (a + 1.0) * c)) / a0,
                (a + 1.0 - (a - 1.0) * c - r) / a0,
            )
        }

        fun lowshelf(sampleRate: Int, freq: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w = (2.0 * PI * freq) / sampleRate
            val c = cos(w)
            val alpha = (sin(w) / 2.0) * SQRT2
            val r = 2.0 * sqrt(a) * alpha
            val a0 = a + 1.0 + (a - 1.0) * c + r
            return Biquad(
                (a * (a + 1.0 - (a - 1.0) * c + r)) / a0,
                (2.0 * a * (a - 1.0 - (a + 1.0) * c)) / a0,
                (a * (a + 1.0 - (a - 1.0) * c - r)) / a0,
                (-2.0 * (a - 1.0 + (a + 1.0) * c)) / a0,
                (a + 1.0 + (a - 1.0) * c - r) / a0,
            )
        }

        fun custom(b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): Biquad =
            Biquad(b0, b1, b2, a1, a2)
    }
}

/** Mean square of the parts where someone is actually singing or speaking. */
fun activeMeanSquare(x: FloatArray, sampleRate: Int): Double {
    val block = max(1, (sampleRate * 0.05).toInt())
    val count = x.size / block
    if (count == 0) return 0.0
    val ms = DoubleArray(count)
    var top = 0.0
    for (b in 0 until count) {
        var s = 0.0
        val start = b * block
        for (i in start until start + block) {
            val v = x[i].toDouble()
            s += v * v
        }
        ms[b] = s / block
        if (ms[b] > top) top = ms[b]
    }
    var sum = 0.0
    var used = 0
    for (b in 0 until count) {
        if (ms[b] > top * 0.003) {
            sum += ms[b]
            used++
        }
    }
    return if (used > 0) sum / used else 0.0
}

private const val TARGET_RMS_DB = -20.0

private fun compressInPlace(
    x: FloatArray,
    sampleRate: Int,
    thresholdDb: Double,
    ratio: Double,
    kneeDb: Double,
    attackSec: Double,
    releaseSec: Double,
    makeupDb: Double,
) {
    val attack = exp(-1.0 / (attackSec * sampleRate))
    val release = exp(-1.0 / (releaseSec * sampleRate))
    val slope = 1.0 - 1.0 / ratio
    val makeup = 10.0.pow(makeupDb / 20.0)
    var env = 0.0
    for (i in x.indices) {
        val mag = abs(x[i].toDouble())
        env = if (mag > env) attack * env + (1.0 - attack) * mag else release * env + (1.0 - release) * mag
        var reduction = 0.0
        if (env > 1e-4) {
            val over = 20.0 * log10(env) - thresholdDb
            reduction = when {
                over > kneeDb / 2.0 -> over * slope
                over > -kneeDb / 2.0 -> (slope * (over + kneeDb / 2.0) * (over + kneeDb / 2.0)) / (2.0 * kneeDb)
                else -> 0.0
            }
        }
        val gain = makeup * if (reduction > 0.0) 10.0.pow(-reduction / 20.0) else 1.0
        x[i] = (x[i] * gain).toFloat()
    }
}

/**
 * Studio vocal chain:
 * Standard: level, high-pass, mud cut, de-esser, compressor, presence and air.
 * Plus Mode: adds soft downward expander, surgical mud/boxiness EQ, dual-band de-esser,
 * serial 2-stage opto + fast peak compression, parallel analog tape warmth saturation,
 * and silky presence + air shelf.
 */
suspend fun vocalChain(
    input: FloatArray,
    sampleRate: Int,
    plusMode: Boolean = false,
    onProgress: ((Float) -> Unit)? = null,
): FloatArray {
    val x = input.copyOf()
    val ms = activeMeanSquare(x, sampleRate)
    if (ms < 1e-12) return x
    val level = min(31.6, 10.0.pow(TARGET_RMS_DB / 20.0) / sqrt(ms)).toFloat()
    for (i in x.indices) x[i] *= level
    onProgress?.invoke(0.1f)
    yield()

    // Plus Mode: soft downward expander silences room hiss between phrases smoothly.
    if (plusMode) {
        val expAtt = exp(-1.0 / (0.004 * sampleRate))
        val expRel = exp(-1.0 / (0.12 * sampleRate))
        val expThreshDb = -42.0
        var expEnv = 0.0
        for (i in x.indices) {
            val mag = abs(x[i].toDouble())
            expEnv = if (mag > expEnv) expAtt * expEnv + (1.0 - expAtt) * mag else expRel * expEnv + (1.0 - expRel) * mag
            val db = if (expEnv > 1e-5) 20.0 * log10(expEnv) else -100.0
            if (db < expThreshDb) {
                val under = expThreshDb - db
                val cutDb = min(14.0, under * 0.75)
                x[i] = (x[i] * 10.0.pow(-cutDb / 20.0)).toFloat()
            }
        }
    }

    // High-pass & tonal cleanup.
    val hpFreq = if (plusMode) 85.0 else 90.0
    Biquad.highpass(sampleRate, hpFreq).run(x)
    Biquad.highpass(sampleRate, hpFreq).run(x)
    Biquad.peaking(sampleRate, 260.0, if (plusMode) -2.0 else -1.5, 1.05).run(x)
    if (plusMode) {
        Biquad.peaking(sampleRate, 500.0, -1.2, 1.3).run(x)
    }
    onProgress?.invoke(0.28f)
    yield()

    // De-esser (dual-band in Plus mode for silkier sibilance control).
    run {
        val split = Biquad.highpass(sampleRate, if (plusMode) 5200.0 else 5500.0)
        val essAttack = exp(-1.0 / (0.001 * sampleRate))
        val essRelease = exp(-1.0 / (0.06 * sampleRate))
        val essThreshold = if (plusMode) -27.0 else -26.0
        var essEnv = 0.0
        for (i in x.indices) {
            val hi = split.step(x[i].toDouble())
            val mag = abs(hi)
            essEnv = if (mag > essEnv) essAttack * essEnv + (1.0 - essAttack) * mag else essRelease * essEnv + (1.0 - essRelease) * mag
            if (essEnv > 0.045) {
                val over = 20.0 * log10(essEnv) - essThreshold
                val cut = min(if (plusMode) 9.0 else 8.0, over * 0.78)
                x[i] = (x[i] - hi * (1.0 - 10.0.pow(-cut / 20.0))).toFloat()
            }
        }
    }
    if (plusMode) {
        val splitAir = Biquad.highpass(sampleRate, 8500.0)
        val att = exp(-1.0 / (0.0008 * sampleRate))
        val rel = exp(-1.0 / (0.045 * sampleRate))
        var envAir = 0.0
        for (i in x.indices) {
            val hi = splitAir.step(x[i].toDouble())
            val mag = abs(hi)
            envAir = if (mag > envAir) att * envAir + (1.0 - att) * mag else rel * envAir + (1.0 - rel) * mag
            if (envAir > 0.04) {
                val over = 20.0 * log10(envAir) - (-28.0)
                val cut = min(6.5, over * 0.65)
                x[i] = (x[i] - hi * (1.0 - 10.0.pow(-cut / 20.0))).toFloat()
            }
        }
    }
    onProgress?.invoke(0.52f)
    yield()

    if (plusMode) {
        // Two-stage serial compression: smooth opto leveling + fast peak control.
        compressInPlace(x, sampleRate, thresholdDb = -25.0, ratio = 2.5, kneeDb = 8.0, attackSec = 0.015, releaseSec = 0.14, makeupDb = 3.2)
        onProgress?.invoke(0.68f)
        yield()
        compressInPlace(x, sampleRate, thresholdDb = -16.0, ratio = 4.0, kneeDb = 4.0, attackSec = 0.004, releaseSec = 0.065, makeupDb = 2.0)

        // Parallel analog tape saturation for subtle harmonic warmth & vocal density.
        val drive = 1.65
        val norm = 1.0 / tanh(drive)
        val wetMix = 0.16
        for (i in x.indices) {
            val dry = x[i].toDouble()
            val sat = tanh((dry * drive) + 0.03 * dry * dry) * norm
            x[i] = (dry * (1.0 - wetMix) + sat * wetMix).toFloat()
        }
    } else {
        compressInPlace(x, sampleRate, thresholdDb = -24.0, ratio = 3.5, kneeDb = 6.0, attackSec = 0.005, releaseSec = 0.10, makeupDb = 5.0)
    }
    onProgress?.invoke(0.86f)
    yield()

    if (plusMode) {
        Biquad.peaking(sampleRate, 3600.0, 2.6, 0.85).run(x)
        Biquad.highshelf(sampleRate, 11000.0, 2.2).run(x)
    } else {
        Biquad.peaking(sampleRate, 3800.0, 2.5, 0.8).run(x)
        Biquad.highshelf(sampleRate, 10000.0, 1.5).run(x)
    }
    onProgress?.invoke(1f)
    return x
}

/**
 * Generates subtle stereo studio plate ambience so vocals blend inside the beat
 * instead of sounding dry and pasted on top. Returns stereo [L, R] wet+dry pair.
 */
fun applyStudioPlate(mono: FloatArray, sampleRate: Int, wetMix: Float = 0.085f): Array<FloatArray> {
    val len = mono.size
    val outL = mono.copyOf()
    val outR = mono.copyOf()
    if (len < 256 || wetMix <= 0f) return arrayOf(outL, outR)

    val scale = sampleRate / 44100.0
    val preDelay = (0.018 * sampleRate).roundToInt()

    // Decorrelated prime-length stereo comb filters for warm, metallic-free plate tail.
    val delaysL = intArrayOf(
        (1117 * scale).roundToInt(),
        (1327 * scale).roundToInt(),
        (1601 * scale).roundToInt(),
    )
    val delaysR = intArrayOf(
        (1163 * scale).roundToInt(),
        (1399 * scale).roundToInt(),
        (1657 * scale).roundToInt(),
    )
    val feedback = 0.56f
    val bufsL = Array(delaysL.size) { FloatArray(delaysL[it].coerceAtLeast(16)) }
    val bufsR = Array(delaysR.size) { FloatArray(delaysR[it].coerceAtLeast(16)) }
    val idxL = IntArray(delaysL.size)
    val idxR = IntArray(delaysR.size)

    val wetL = FloatArray(len)
    val wetR = FloatArray(len)
    val hpL = Biquad.highpass(sampleRate, 350.0)
    val hpR = Biquad.highpass(sampleRate, 350.0)
    val lpL = Biquad.lowpass(sampleRate, 6200.0)
    val lpR = Biquad.lowpass(sampleRate, 6200.0)

    for (i in 0 until len) {
        val src = if (i >= preDelay) mono[i - preDelay] else 0f
        var sumL = 0f
        var sumR = 0f
        for (c in delaysL.indices) {
            val bl = bufsL[c]
            val il = idxL[c]
            val yl = bl[il]
            bl[il] = src + yl * feedback
            idxL[c] = if (il + 1 >= bl.size) 0 else il + 1
            sumL += yl

            val br = bufsR[c]
            val ir = idxR[c]
            val yr = br[ir]
            br[ir] = src + yr * feedback
            idxR[c] = if (ir + 1 >= br.size) 0 else ir + 1
            sumR += yr
        }
        wetL[i] = lpL.step(hpL.step(sumL / delaysL.size.toDouble())).toFloat()
        wetR[i] = lpR.step(hpR.step(sumR / delaysR.size.toDouble())).toFloat()
    }

    val dryGain = 1f - wetMix * 0.25f
    for (i in 0 until len) {
        outL[i] = mono[i] * dryGain + wetL[i] * wetMix
        outR[i] = mono[i] * dryGain + wetR[i] * wetMix
    }
    return arrayOf(outL, outR)
}
