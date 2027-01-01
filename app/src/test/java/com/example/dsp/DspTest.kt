package com.example.dsp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin

class DspTest {
    private val sr = 44100

    private fun seeded(seed: Int): () -> Double {
        var s = seed.toUInt()
        return {
            s = s * 1664525u + 1013904223u
            s.toDouble() / 4294967296.0 - 0.5
        }
    }

    private fun beat(seconds: Int): FloatArray {
        val rnd = seeded(7)
        val out = FloatArray(seconds * sr)
        for (i in out.indices) {
            val t = i.toDouble() / sr
            val hit = exp(-((t * 4.0) % 1.0) * 9.0)
            out[i] = (
                0.25 * sin(2.0 * PI * 82.0 * t) +
                    0.5 * hit * rnd() +
                    0.15 * sin(2.0 * PI * (440.0 + 200.0 * sin(t * 1.7)) * t)
                ).toFloat()
        }
        return out
    }

    private fun voice(seconds: Int): FloatArray {
        val out = FloatArray(seconds * sr)
        var phase = 0.0
        for (i in out.indices) {
            val t = i.toDouble() / sr
            phase += (2.0 * PI * (180.0 + 40.0 * sin(t * 2.3))) / sr
            val speaking = if (t > 0.8 && (t * 0.7) % 1.0 < 0.75) 1.0 else 0.0
            out[i] = (
                speaking * 0.3 * (
                    sin(phase) +
                        0.5 * sin(2.0 * phase) +
                        0.3 * sin(3.0 * phase) +
                        0.2 * sin(5.0 * phase)
                    )
                ).toFloat()
        }
        return out
    }

    private fun leaked(ref: FloatArray, lag: Int, length: Int, gain: Double = 0.3): FloatArray {
        val out = FloatArray(length)
        for (i in lag until length) {
            val j = i - lag
            if (j >= ref.size) break
            val r0 = ref[j].toDouble()
            val r1 = if (j >= 37) ref[j - 37].toDouble() else 0.0
            val r2 = if (j >= 190) ref[j - 190].toDouble() else 0.0
            out[i] = (gain * (r0 + 0.4 * r1 - 0.2 * r2)).toFloat()
        }
        return out
    }

    private fun energy(x: FloatArray, from: Int = 0): Double {
        var e = 0.0
        for (i in from until x.size) e += x[i].toDouble() * x[i].toDouble()
        return e
    }

    @Test
    fun alignmentFindsBeatStartToSample() {
        val ref = beat(6)
        val lag = 23817
        val mic = leaked(ref, lag, sr * 7)
        val v = voice(7)
        for (i in mic.indices) mic[i] += v[i]
        val found = findLag(ref, mic, sr)
        assertTrue("Expected lag ~$lag, got ${found.lag}", abs(found.lag - lag) <= 1)
        assertTrue("Expected confidence > 4, got ${found.confidence}", found.confidence > 4.0)
    }

    @Test
    fun leakRemovalReducesLeakedBeat() = runBlocking {
        val ref = beat(8)
        val mic = leaked(ref, 0, ref.size)
        val out = cancelLeak(mic, ref, sr)
        val reduction = 10.0 * log10(energy(mic, sr) / energy(out, sr))
        assertTrue("Expected > 15 dB reduction, got $reduction", reduction > 15.0)
    }

    @Test
    fun loudnessFullScaleSineIsMinusThreeLufs() {
        val x = FloatArray(sr * 5) { i -> sin((2.0 * PI * 997.0 * i) / sr).toFloat() }
        val lufs = integratedLufs(arrayOf(x), sr)
        assertEquals(-3.01, lufs, 0.1)
    }

    @Test
    fun wav24RoundTripPreservesAudio() {
        val a = voice(1)
        val b = beat(1)
        val bytes = encodeWav24(arrayOf(a, b), sr)
        assertEquals(44 + a.size * 2 * 3, bytes.size)
        val back = decodeWav(bytes)
        assertEquals(sr, back.sampleRate)
        assertEquals(2, back.channels.size)
        var worst = 0f
        for (i in a.indices) {
            worst = maxOf(worst, abs(back.channels[0][i] - a[i]), abs(back.channels[1][i] - b[i]))
        }
        assertTrue("Worst sample error too high: $worst", worst < 1f / 8388607f)
    }

    @Test
    fun mp3EncodesAt320Kbps() = runBlocking {
        val a = voice(4)
        val bytes = encodeMp3(arrayOf(a, a), sr, 320)
        val kbps = (bytes.size * 8.0) / 4.0 / 1000.0
        assertTrue("Expected kbps in 300..335, got $kbps", kbps in 300.0..335.0)
    }

    @Test
    fun pipelineRunsAllStagesWithBeat() = runBlocking {
        val ref = beat(8)
        val lag = 22050
        val mic = leaked(ref, lag, sr * 8, 0.2)
        val v = voice(8)
        for (i in mic.indices) mic[i] += v[i]
        val seen = mutableSetOf<String>()
        val result = runPipeline(
            PipelineInput(vocal = mic, sampleRate = sr, beat = arrayOf(ref, ref), expectedLag = lag, targetLufs = -14),
        ) { stage, state, _ -> seen.add("${stage.wire}:${state.name}") }
        assertTrue(abs(result.lag - lag) <= 1)
        assertEquals(mic.size - lag, result.channels[0].size)
        assertTrue(abs(result.lufs - -14.0) < 0.5)
        assertTrue(result.truePeakDb <= -1.0)
        for (stage in StageId.entries) {
            assertTrue("Missing done for $stage", seen.contains("${stage.wire}:DONE"))
        }
    }

    @Test
    fun pipelinePlusModeRunsAllStagesAndHitsTarget() = runBlocking {
        val ref = beat(8)
        val lag = 18000
        val mic = leaked(ref, lag, sr * 8, 0.22)
        val v = voice(8)
        for (i in mic.indices) mic[i] += v[i]
        val seen = mutableSetOf<String>()
        val result = runPipeline(
            PipelineInput(
                vocal = mic,
                sampleRate = sr,
                beat = arrayOf(ref, ref),
                expectedLag = lag,
                targetLufs = -14,
                qualityMode = QualityMode.PLUS,
            ),
        ) { stage, state, _ -> seen.add("${stage.wire}:${state.name}") }
        assertTrue("Expected lag ~$lag, got ${result.lag}", abs(result.lag - lag) <= 2)
        assertEquals(mic.size - lag, result.channels[0].size)
        assertTrue("Expected LUFS near -14, got ${result.lufs}", abs(result.lufs - -14.0) < 0.6)
        assertTrue("Expected truePeak <= -1.0, got ${result.truePeakDb}", result.truePeakDb <= -1.0)
        for (stage in StageId.entries) {
            assertTrue("Missing done for $stage in PLUS mode", seen.contains("${stage.wire}:DONE"))
        }
    }

    @Test
    fun stitchVocalSegmentsCrossfadesAndPreservesTimeline() {
        val seg1 = FloatArray(sr * 2) { 0.4f }
        val seg2 = FloatArray(sr * 2) { 0.4f }
        val overlapSamples = (sr * 0.025).toInt()
        val stitched = stitchVocalSegments(
            segments = listOf(
                0 to seg1,
                (sr * 2 - overlapSamples) to seg2,
            ),
            sampleRate = sr,
        )
        assertEquals(sr * 4 - overlapSamples, stitched.size)
        // Verify smooth equal-power continuity across the overlapping seam.
        val mid = stitched[sr * 2 - overlapSamples / 2]
        assertTrue("Expected continuous crossfaded sample near 0.56, got $mid", mid in 0.35f..0.7f)
        // Verify abutting non-overlapping segments keep interior amplitude intact.
        val abutting = stitchVocalSegments(
            segments = listOf(
                0 to seg1,
                (sr * 2) to seg2,
            ),
            sampleRate = sr,
        )
        assertEquals(sr * 4, abutting.size)
        assertEquals(0.4f, abutting[sr * 2 - 500], 0.001f)
        assertEquals(0.4f, abutting[sr * 2 + 500], 0.001f)
        // Replace only second segment with silence and ensure first segment stays intact.
        val replaced = stitchVocalSegments(
            segments = listOf(
                0 to seg1,
                (sr * 2) to FloatArray(sr * 2),
            ),
            sampleRate = sr,
        )
        assertEquals(sr * 4, replaced.size)
        assertEquals(0.4f, replaced[sr], 0.001f)
        assertEquals(0f, replaced[sr * 3], 0.001f)
    }
}
