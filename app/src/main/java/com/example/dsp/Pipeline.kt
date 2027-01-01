package com.example.dsp

import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class StageId(val wire: String) {
    ALIGN("align"),
    LEAK("leak"),
    DENOISE("denoise"),
    CHAIN("chain"),
    MIX("mix"),
    MASTER("master"),
    EXPORT("export");

    companion object {
        val CLEAN_STAGES = listOf(ALIGN, LEAK, DENOISE)
        val MIX_STAGES = listOf(CHAIN, MIX, MASTER, EXPORT)
    }
}

enum class StageState {
    WAITING,
    RUNNING,
    DONE,
    SKIPPED,
}

enum class QualityMode {
    STANDARD,
    PLUS,
}

const val STUDIO_SAMPLE_RATE = 44100
const val DEFAULT_TARGET_LUFS = -14
const val CEILING_DBTP = -1.0
private const val BEAT_UNDER_VOCAL_LU = 3.0
private const val MIN_CONFIDENCE = 4.0
const val WAVE_BARS = 64

data class PipelineInput(
    val vocal: FloatArray,
    val sampleRate: Int,
    val beat: Array<FloatArray>? = null,
    val expectedLag: Int,
    val targetLufs: Int,
    val qualityMode: QualityMode = QualityMode.PLUS,
    val skipAlignment: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

data class PipelineResult(
    val wav: ByteArray,
    val channels: Array<FloatArray>,
    val lag: Int,
    val lufs: Double,
    val truePeakDb: Double,
    val peaks: List<Float>,
    val durationSec: Double,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

/**
 * Stitches multi-segment punch-in vocal chunks onto a single continuous timeline
 * using 25 ms equal-power cosine crossfades so transitions are click-free and seamless.
 */
fun stitchVocalSegments(
    segments: List<Pair<Int, FloatArray>>,
    sampleRate: Int,
    minLength: Int = 0,
): FloatArray {
    if (segments.isEmpty()) return FloatArray(minLength)
    var totalLen = minLength
    for ((start, data) in segments) {
        totalLen = max(totalLen, start + data.size)
    }
    val out = FloatArray(totalLen)
    val overlapFade = min((sampleRate * 0.025).roundToInt(), 2048)
    val microFade = min((sampleRate * 0.002).roundToInt(), 128)

    for ((rawStart, data) in segments.sortedBy { it.first }) {
        val start = max(0, rawStart)
        val n = data.size
        if (n == 0) continue

        // Detect whether this segment overlaps existing audio at its head or tail.
        val headCheckLen = min(overlapFade, n / 4)
        var headOverlaps = false
        for (i in 0 until headCheckLen) {
            val pos = start + i
            if (pos < out.size && out[pos] != 0f) {
                headOverlaps = true
                break
            }
        }
        val tailCheckLen = min(overlapFade, n / 4)
        var tailOverlaps = false
        for (i in (n - tailCheckLen) until n) {
            val pos = start + i
            if (pos in out.indices && out[pos] != 0f) {
                tailOverlaps = true
                break
            }
        }

        val headFade = min(if (headOverlaps) overlapFade else microFade, n / 4)
        val tailFade = min(if (tailOverlaps) overlapFade else microFade, n / 4)

        for (i in 0 until n) {
            val pos = start + i
            if (pos >= out.size) break
            var env = 1f
            var fadeOutExisting = 0f
            if (headFade > 0 && i < headFade) {
                val theta = ((i + 0.5) / headFade) * (PI / 2.0)
                env = sin(theta).toFloat()
                fadeOutExisting = cos(theta).toFloat()
            } else if (tailFade > 0 && i >= n - tailFade) {
                val rem = n - 1 - i
                val theta = ((rem + 0.5) / tailFade) * (PI / 2.0)
                env = sin(theta).toFloat()
                fadeOutExisting = cos(theta).toFloat()
            }
            out[pos] = out[pos] * fadeOutExisting + data[i] * env
        }
    }
    return out
}

/** Runs the seven audio processing stages completely offline on the device. */
suspend fun runPipeline(
    input: PipelineInput,
    report: (StageId, StageState, Float) -> Unit,
): PipelineResult {
    val vocal = input.vocal
    val sampleRate = input.sampleRate
    val beat = input.beat
    val targetLufs = input.targetLufs.toDouble()
    val hasBeat = beat != null && beat.isNotEmpty() && beat[0].isNotEmpty()
    val plus = input.qualityMode == QualityMode.PLUS

    var lag = 0
    var clean = vocal

    // 1. Align beat with recording & 2. Cancel speaker bleed.
    if (hasBeat) {
        report(StageId.ALIGN, StageState.RUNNING, 0f)
        yield()
        val monoLen = beat!![0].size
        val mono = FloatArray(monoLen)
        val invCount = 1f / beat.size
        for (c in beat) {
            for (i in 0 until min(monoLen, c.size)) mono[i] += c[i] * invCount
        }
        if (input.skipAlignment) {
            lag = input.expectedLag
            report(StageId.ALIGN, StageState.DONE, 1f)
        } else {
            val found = findLag(mono, vocal, sampleRate, plusMode = plus)
            lag = if (found.confidence >= MIN_CONFIDENCE) found.lag else input.expectedLag
            report(StageId.ALIGN, StageState.DONE, 1f)
        }

        report(StageId.LEAK, StageState.RUNNING, 0f)
        val ref = FloatArray(vocal.size)
        val start = max(0, lag)
        for (i in start until vocal.size) {
            val j = i - lag
            if (j >= mono.size) break
            ref[i] = mono[j]
        }
        clean = cancelLeak(vocal, ref, sampleRate, plusMode = plus) { f ->
            report(StageId.LEAK, StageState.RUNNING, f)
        }
        report(StageId.LEAK, StageState.DONE, 1f)
    } else {
        report(StageId.ALIGN, StageState.SKIPPED, 1f)
        report(StageId.LEAK, StageState.SKIPPED, 1f)
    }

    // 3. Noise & late-reverb suppression.
    report(StageId.DENOISE, StageState.RUNNING, 0f)
    clean = denoise(clean, plusMode = plus) { f -> report(StageId.DENOISE, StageState.RUNNING, f) }
    report(StageId.DENOISE, StageState.DONE, 1f)

    // 4. Studio vocal chain (+ subtle plate ambience in Plus mode).
    report(StageId.CHAIN, StageState.RUNNING, 0f)
    val voice = vocalChain(clean, sampleRate, plusMode = plus) { f ->
        report(StageId.CHAIN, StageState.RUNNING, f)
    }
    report(StageId.CHAIN, StageState.DONE, 1f)

    // 5. Mix with full-quality original beat (+ Vocal-Pocket Dynamic Sidechain Ducking in Plus mode).
    val channels: Array<FloatArray>
    if (hasBeat) {
        report(StageId.MIX, StageState.RUNNING, 0f)
        yield()
        val start = max(0, lag)
        val length = max(0, voice.size - start)
        val vocalMono = voice.copyOfRange(start, start + length)
        val vocalStereo = if (plus) {
            applyStudioPlate(vocalMono, sampleRate, wetMix = 0.085f)
        } else {
            arrayOf(vocalMono, vocalMono)
        }

        val left = FloatArray(length)
        val right = FloatArray(length)
        val beatL = beat!![0]
        val beatR = if (beat.size > 1) beat[1] else beatL
        val shift = if (lag < 0) -lag else 0
        val used = min(length, max(0, beatL.size - shift))
        val vocalLufs = integratedLufs(arrayOf(vocalMono), sampleRate)
        val beatSliceL = if (used > 0) beatL.copyOfRange(shift, shift + used) else FloatArray(0)
        val beatSliceR = if (used > 0) beatR.copyOfRange(shift, shift + used) else FloatArray(0)
        val beatLufs = integratedLufs(arrayOf(beatSliceL, beatSliceR), sampleRate)
        val beatGain = if (vocalLufs.isFinite() && beatLufs.isFinite()) {
            10.0.pow((vocalLufs - BEAT_UNDER_VOCAL_LU - beatLufs) / 20.0).toFloat()
        } else {
            1f
        }

        // Dynamic vocal-pocket envelope so the beat ducks slightly (-2 dB max) when vocalist sings.
        val duckAtt = exp(-1.0 / (0.015 * sampleRate))
        val duckRel = exp(-1.0 / (0.24 * sampleRate))
        var duckEnv = 0.0

        for (i in 0 until length) {
            val vMag = abs(vocalMono[i].toDouble())
            duckEnv = if (vMag > duckEnv) duckAtt * duckEnv + (1.0 - duckAtt) * vMag else duckRel * duckEnv + (1.0 - duckRel) * vMag
            val pocketGain = if (plus && duckEnv > 0.04) {
                val amount = min(1.0, (duckEnv - 0.04) / 0.14)
                (1.0 - 0.21 * amount).toFloat() // up to ~ -2.0 dB pocket ducking
            } else {
                1f
            }

            val b = if (i < used) i + shift else -1
            val bl = if (b >= 0) beatL[b] * beatGain * pocketGain else 0f
            val br = if (b >= 0 && b < beatR.size) beatR[b] * beatGain * pocketGain else 0f
            left[i] = vocalStereo[0][i] + bl
            right[i] = vocalStereo[1][i] + br
            if ((i and 0xffff) == 0 && length > 0) {
                report(StageId.MIX, StageState.RUNNING, i.toFloat() / length)
                yield()
            }
        }
        channels = arrayOf(left, right)
        report(StageId.MIX, StageState.DONE, 1f)
    } else {
        channels = if (plus) {
            applyStudioPlate(voice, sampleRate, wetMix = 0.075f)
        } else {
            arrayOf(voice, voice.copyOf())
        }
        report(StageId.MIX, StageState.SKIPPED, 1f)
    }

    // Short fade-out prevents clicks at the tail.
    val fade = min(channels[0].size, (sampleRate * 0.03).roundToInt())
    for (c in channels) {
        for (i in 0 until fade) c[c.size - 1 - i] *= i.toFloat() / fade
    }

    // 6. Loudness & true-peak mastering.
    report(StageId.MASTER, StageState.RUNNING, 0f)
    val measured = master(
        channels,
        sampleRate,
        targetLufs,
        CEILING_DBTP,
        plusMode = plus,
    ) { f ->
        report(StageId.MASTER, StageState.RUNNING, f)
    }
    report(StageId.MASTER, StageState.DONE, 1f)

    // 7. Export 24-bit WAV & waveform peaks.
    report(StageId.EXPORT, StageState.RUNNING, 0f)
    yield()
    val wav = encodeWav24(channels, sampleRate)
    report(StageId.EXPORT, StageState.RUNNING, 0.8f)
    yield()
    val peaks = computePeaks(channels, WAVE_BARS)
    report(StageId.EXPORT, StageState.DONE, 1f)

    return PipelineResult(
        wav = wav,
        channels = channels,
        lag = lag,
        lufs = measured.lufs,
        truePeakDb = measured.truePeakDb,
        peaks = peaks,
        durationSec = channels[0].size.toDouble() / sampleRate,
    )
}
