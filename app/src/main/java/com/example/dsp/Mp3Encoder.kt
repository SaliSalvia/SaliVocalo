package com.example.dsp

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import de.sciss.jump3r.mp3.PsyModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

private const val MP3_FRAME = 1152
private const val MP3_CHUNK = MP3_FRAME * 16

/**
 * Pure-JVM constant-bitrate stereo MP3 encoder backed by jump3r (LAME port),
 * wired directly through jump3r's core modules without relying on javax.sound.sampled.
 */
suspend fun encodeMp3(
    channels: Array<FloatArray>,
    sampleRate: Int,
    kbps: Int = 320,
    onProgress: ((Float) -> Unit)? = null,
): ByteArray {
    require(channels.isNotEmpty()) { "Audio channels must not be empty" }
    val left = channels[0]
    val right = if (channels.size > 1) channels[1] else left
    val totalSamples = left.size
    if (totalSamples == 0) {
        onProgress?.invoke(1f)
        return ByteArray(0)
    }

    // Wire jump3r's internal LAME modules (mirrors LameEncoder without javax.sound.sampled).
    val lame = Lame()
    val ga = GainAnalysis()
    val bs = BitStream()
    val p = Presets()
    val qupvt = QuantizePVT()
    val qu = Quantize()
    val vbr = VBRTag()
    val ver = Version()
    val id3 = ID3Tag()
    val rv = Reservoir()
    val tak = Takehiro()
    val psy = PsyModel()
    val mpg = MPGLib()
    val intf = Interface()
    val common = Common()

    lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
    bs.setModules(ga, mpg, ver, vbr)
    id3.setModules(bs, ver)
    p.setModules(lame)
    qu.setModules(bs, rv, qupvt, tak)
    qupvt.setModules(tak, rv, psy)
    rv.setModules(bs)
    tak.setModules(qupvt)
    vbr.setModules(lame, bs, ver)
    mpg.setModules(intf, common)
    intf.setModules(vbr, common)

    val gfp = lame.lame_init()
    gfp.num_channels = 2
    gfp.in_samplerate = sampleRate
    gfp.out_samplerate = sampleRate
    gfp.brate = kbps
    gfp.VBR = VbrMode.vbr_off
    gfp.mode = MPEGMode.JOINT_STEREO
    gfp.quality = 2
    gfp.bWriteVbrTag = false
    gfp.write_id3tag_automatic = false

    val rc = lame.lame_init_params(gfp)
    if (rc < 0) {
        lame.lame_close(gfp)
        throw IllegalStateException("LAME initialization failed: $rc")
    }

    val mp3Out = ByteArrayOutputStream(totalSamples / 4 + 8192)
    val mp3Buf = ByteArray((1.25 * MP3_CHUNK + 7200).toInt())
    val lInt = IntArray(MP3_CHUNK)
    val rInt = IntArray(MP3_CHUNK)

    try {
        var at = 0
        while (at < totalSamples) {
            val n = min(MP3_CHUNK, totalSamples - at)
            for (i in 0 until n) {
                val lv = left[at + i].coerceIn(-1f, 1f)
                val rvSample = (if (at + i < right.size) right[at + i] else lv).coerceIn(-1f, 1f)
                // jump3r's lame_encode_buffer_int expects signed 32-bit full-scale integer PCM.
                lInt[i] = (lv * 2147483647.0).roundToInt()
                rInt[i] = (rvSample * 2147483647.0).roundToInt()
            }
            val written = lame.lame_encode_buffer_int(gfp, lInt, rInt, n, mp3Buf, 0, mp3Buf.size)
            if (written > 0) {
                mp3Out.write(mp3Buf, 0, written)
            } else if (written < 0) {
                throw IllegalStateException("MP3 encode error: $written")
            }
            at += n
            currentCoroutineContext().ensureActive()
            onProgress?.invoke(at.toFloat() / totalSamples)
            yield()
        }

        val flushed = lame.lame_encode_flush(gfp, mp3Buf, 0, mp3Buf.size)
        if (flushed > 0) {
            mp3Out.write(mp3Buf, 0, flushed)
        }
    } finally {
        lame.lame_close(gfp)
    }

    onProgress?.invoke(1f)
    return mp3Out.toByteArray()
}
