package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Process
import com.example.dsp.PcmAudio
import com.example.dsp.STUDIO_SAMPLE_RATE
import com.example.dsp.decodeWav
import com.example.dsp.resampleLinear
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class TakeCaptureResult(
    val vocal: FloatArray,
    val sampleRate: Int,
    val beatStart: Int,
    val startSample: Int = 0,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

interface TakeSession {
    suspend fun stop(): TakeCaptureResult
}

interface DualPlayer {
    fun play(trackIndex: Int, fromSec: Double)
    fun pause(): Double
    fun positionSec(): Double
    fun dispose()
}

/** Input level for the meter: RMS on a curve that makes speech fill most of the scale. */
fun levelOf(chunk: FloatArray): Float {
    if (chunk.isEmpty()) return 0f
    var sum = 0.0
    var count = 0
    var i = 0
    while (i < chunk.size) {
        val v = chunk[i].toDouble()
        sum += v * v
        count++
        i += 4
    }
    val rms = sqrt(sum / max(1, count))
    val db = 20.0 * log10(rms + 1e-6)
    return ((db + 54.0) / 48.0).coerceIn(0.0, 1.0).toFloat()
}

/**
 * On-device Android audio engine tuned for low-latency clean vocal capture on
 * Xiaomi Redmi Note 14 Pro 4G (HyperOS / MediaTek Helio G100-Ultra):
 * - Prefers UNPROCESSED / VOICE_RECOGNITION audio source to bypass MIUI/HyperOS AGC pumping.
 * - Uses URGENT_AUDIO thread priority & low-latency AudioTrack performance mode.
 * - Supports multi-segment punch-in recording with pre-roll playback of BOTH beat + previous vocal.
 */
class AudioEngine(private val context: Context) {

    /**
     * Selects the cleanest raw microphone path available on the device so OS voice-call
     * AGC / noise suppression does not pump or destroy singing dynamics.
     */
    private fun preferredAudioSources(): List<Int> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val supportsUnprocessed =
            audioManager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        return buildList {
            if (supportsUnprocessed) add(MediaRecorder.AudioSource.UNPROCESSED)
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
    }

    @SuppressLint("MissingPermission")
    private fun buildCleanAudioRecord(sampleRate: Int): AudioRecord {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        require(minBuf > 0) { "Microphone buffer unavailable" }
        val bufferBytes = max(minBuf * 2, 4096 * 2)
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        for (source in preferredAudioSources()) {
            try {
                val rec = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                rec.release()
            } catch (_: Exception) {
                // Fall back to next source.
            }
        }
        throw IllegalStateException("AudioRecord failed to initialize on all audio sources")
    }

    suspend fun decode(bytes: ByteArray): PcmAudio = withContext(Dispatchers.IO) {
        if (bytes.size >= 44 &&
            String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE"
        ) {
            val wav = runCatching { decodeWav(bytes) }.getOrNull()
            if (wav != null) {
                val resampled = Array(min(2, wav.channels.size)) { c ->
                    resampleLinear(wav.channels[c], wav.sampleRate, STUDIO_SAMPLE_RATE)
                }
                return@withContext PcmAudio(STUDIO_SAMPLE_RATE, resampled)
            }
            // Unusual / compressed WAV: fall through to the platform decoder.
        }

        val tempFile = File.createTempFile("decode_", ".audio", context.cacheDir)
        try {
            tempFile.writeBytes(bytes)
            withTimeout(300_000) { decodeWithMediaCodec(tempFile) }
        } finally {
            tempFile.delete()
        }
    }

    /** Growable float array used to collect decoded PCM without holding a second byte copy of the song. */
    private class FloatBuilder(capacity: Int = 1 shl 15) {
        private var data = FloatArray(capacity)
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private suspend fun decodeWithMediaCodec(file: File): PcmAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = trackFormat
                    break
                }
            }
            if (audioTrack < 0 || format == null) {
                throw IllegalArgumentException("No audio track found")
            }
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var isFloatPcm = false
            var builders: Array<FloatBuilder>? = null
            var outChannels = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            if (builders == null) {
                                outChannels = min(2, channelCount)
                                builders = Array(outChannels) { FloatBuilder() }
                            }
                            val bytesPerSample = if (isFloatPcm) 4 else 2
                            val frameBytes = bytesPerSample * channelCount
                            val frames = info.size / frameBytes
                            if (frames > 0) {
                                val bb = outBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                bb.position(info.offset)
                                bb.limit(info.offset + frames * frameBytes)
                                for (f in 0 until frames) {
                                    for (c in 0 until channelCount) {
                                        val sample = if (isFloatPcm) bb.float else bb.short.toFloat() / 32768f
                                        if (c < outChannels) builders!![c].add(sample)
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        isFloatPcm = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                }
            }

            val built = builders ?: throw IllegalArgumentException("No audio decoded")
            val resampled = Array(outChannels) { c ->
                resampleLinear(built[c].toArray(), sampleRate, STUDIO_SAMPLE_RATE)
            }
            return PcmAudio(STUDIO_SAMPLE_RATE, resampled)
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    /**
     * Starts a recording session with optional pre-roll playback of BOTH the beat AND
     * previously recorded vocals before seamlessly punching in to capture at [punchInSample].
     *
     * When [punchOutSample] is provided (selective chunk re-recording), [onAutoStop] fires
     * automatically at that exact timeline boundary so the singer lands cleanly in the slot.
     */
    @SuppressLint("MissingPermission")
    suspend fun startPunchInSession(
        beat: PcmAudio?,
        existingVocal: FloatArray?,
        punchInSample: Int,
        preRollSec: Double,
        punchOutSample: Int? = null,
        monitorGain: Float,
        onCountdown: (Double?) -> Unit,
        onLevel: (Float) -> Unit,
        onRecordingStarted: () -> Unit,
        onAutoStop: () -> Unit,
    ): TakeSession = withContext(Dispatchers.IO) {
        val sampleRate = STUDIO_SAMPLE_RATE
        val preRollSamples = (preRollSec * sampleRate).roundToInt().coerceAtLeast(0)
        val previewStartSample = max(0, punchInSample - preRollSamples)
        val actualPreRollSamples = max(0, punchInSample - previewStartSample)
        val hasPreRoll = actualPreRollSamples > sampleRate / 4 && (beat != null || existingVocal != null)

        val record = buildCleanAudioRecord(sampleRate)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val chunks = ArrayList<FloatArray>()
        val totalCapturedFrames = AtomicLong(0L)
        val isCapturing = AtomicBoolean(!hasPreRoll)
        val isActiveSession = AtomicBoolean(true)
        val autoStopFired = AtomicBoolean(false)

        val maxCaptureSamples = punchOutSample?.let { max(sampleRate / 2, it - punchInSample) }

        // Continuous low-latency streaming playback track for beat + pre-roll vocal monitoring.
        val monitorJob = if (beat != null || (hasPreRoll && existingVocal != null)) {
            scope.launch {
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                val sr = beat?.sampleRate ?: sampleRate
                val minBuf = AudioTrack.getMinBufferSize(
                    sr,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build(),
                    )
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(max(minBuf, 4096 * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                val beatL = beat?.channels?.getOrNull(0)
                val beatR = beat?.channels?.getOrNull(1) ?: beatL
                val vocalPrev = existingVocal
                val chunkFrames = 1024
                val pcm = ShortArray(chunkFrames * 2)
                var pos = previewStartSample
                val beatGain = monitorGain.coerceIn(0.05f, 0.9f)
                val vocalMonitorGain = 0.85f

                try {
                    track.play()
                    while (isActiveSession.get() && isActive) {
                        var hasAudio = false
                        for (i in 0 until chunkFrames) {
                            val timelineIdx = pos + i
                            val inPreRoll = hasPreRoll && timelineIdx < punchInSample
                            var l = 0f
                            var r = 0f
                            if (beatL != null && timelineIdx in beatL.indices) {
                                l += beatL[timelineIdx] * beatGain
                                r += (beatR?.getOrNull(timelineIdx) ?: beatL[timelineIdx]) * beatGain
                                hasAudio = true
                            }
                            if (inPreRoll && vocalPrev != null && timelineIdx in vocalPrev.indices) {
                                val v = vocalPrev[timelineIdx] * vocalMonitorGain
                                l += v
                                r += v
                                hasAudio = true
                            }
                            pcm[i * 2] = (l.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                            pcm[i * 2 + 1] = (r.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                        }
                        if (beatL != null && !hasAudio && pos >= beatL.size && !hasPreRoll) break
                        val written = track.write(pcm, 0, chunkFrames * 2)
                        if (written <= 0) break
                        pos += written / 2

                        if (hasPreRoll && !isCapturing.get()) {
                            // Use the playback head (frames actually played) instead of queued frames
                            // so the punch-in capture starts closer to what the singer hears.
                            val played = previewStartSample + (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                            val remainingSamples = punchInSample - played
                            if (remainingSamples > 0) {
                                onCountdown(remainingSamples.toDouble() / sampleRate)
                            } else {
                                onCountdown(null)
                                isCapturing.set(true)
                                withContext(Dispatchers.Main) { onRecordingStarted() }
                            }
                        }
                    }
                } catch (_: CancellationException) {
                } finally {
                    try {
                        track.pause()
                        track.flush()
                        track.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        track.release()
                    } catch (_: Exception) {
                    }
                }
            }
        } else {
            null
        }

        // Start microphone immediately so hardware buffers warm up smoothly during pre-roll.
        try {
            record.startRecording()
        } catch (t: Throwable) {
            // Never leave the monitor playback running or the microphone unreleased.
            isActiveSession.set(false)
            monitorJob?.cancel()
            scope.cancel()
            try {
                record.release()
            } catch (_: Exception) {
            }
            throw t
        }
        if (!hasPreRoll) {
            onCountdown(null)
            withContext(Dispatchers.Main) { onRecordingStarted() }
        }

        val readJob = scope.launch {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val shortBuf = ShortArray(1024)
            var lastMeterPush = 0L
            while (isActiveSession.get() && isActive) {
                val read = record.read(shortBuf, 0, shortBuf.size)
                if (read > 0) {
                    val floatChunk = FloatArray(read) { i -> shortBuf[i].toFloat() / 32768f }
                    if (isCapturing.get()) {
                        synchronized(chunks) {
                            chunks.add(floatChunk)
                        }
                        val captured = totalCapturedFrames.addAndGet(read.toLong())
                        if (maxCaptureSamples != null && captured >= maxCaptureSamples && autoStopFired.compareAndSet(false, true)) {
                            withContext(Dispatchers.Main) { onAutoStop() }
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastMeterPush >= 60L) {
                        lastMeterPush = now
                        onLevel(levelOf(floatChunk))
                    }
                } else {
                    delay(8)
                }
            }
        }

        object : TakeSession {
            override suspend fun stop(): TakeCaptureResult = withContext(Dispatchers.IO) {
                isActiveSession.set(false)
                isCapturing.set(false)
                monitorJob?.cancel()
                try {
                    record.stop()
                } catch (_: Exception) {
                }
                readJob.join()
                monitorJob?.join()
                record.release()
                scope.cancel()

                val vocal: FloatArray
                synchronized(chunks) {
                    var total = 0
                    for (c in chunks) total += c.size
                    val clampedTotal = if (maxCaptureSamples != null) min(total, maxCaptureSamples) else total
                    vocal = FloatArray(clampedTotal)
                    var pos = 0
                    for (c in chunks) {
                        if (pos >= clampedTotal) break
                        val copyLen = min(c.size, clampedTotal - pos)
                        System.arraycopy(c, 0, vocal, pos, copyLen)
                        pos += copyLen
                    }
                }
                TakeCaptureResult(
                    vocal = vocal,
                    sampleRate = sampleRate,
                    beatStart = 0,
                    startSample = punchInSample,
                )
            }
        }
    }

    /**
     * Creates a live stereo mix buffer combining beat + vocal for instant preview playback.
     * [vocal] always starts at timeline sample [startSample]; [lengthSamples] limits the preview
     * (used for single-segment previews), otherwise the mix runs to the end of the beat/vocal.
     */
    fun buildPreviewMix(
        beat: PcmAudio?,
        vocal: FloatArray,
        startSample: Int = 0,
        lengthSamples: Int? = null,
    ): PcmAudio {
        val beatL = beat?.channels?.getOrNull(0)
        val beatR = beat?.channels?.getOrNull(1) ?: beatL
        val start = max(0, startSample)
        val len = lengthSamples ?: (max(beatL?.size ?: 0, start + vocal.size) - start)
        val safeLen = max(0, len)
        val outL = FloatArray(safeLen)
        val outR = FloatArray(safeLen)
        for (i in 0 until safeLen) {
            val timeline = start + i
            val v = if (i < vocal.size) vocal[i] else 0f
            val bl = if (beatL != null && timeline < beatL.size) beatL[timeline] * 0.72f else 0f
            val br = if (beatR != null && timeline < beatR.size) beatR[timeline] * 0.72f else bl
            outL[i] = (v + bl).coerceIn(-1f, 1f)
            outR[i] = (v + br).coerceIn(-1f, 1f)
        }
        return PcmAudio(STUDIO_SAMPLE_RATE, arrayOf(outL, outR))
    }

    fun createPlayer(tracks: List<PcmAudio>, onEnded: () -> Unit): DualPlayer {
        return StreamingDualPlayer(tracks, onEnded)
    }
}

private class StreamingDualPlayer(
    private val tracks: List<PcmAudio>,
    private val onEnded: () -> Unit,
) : DualPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playJob: Job? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var currentSampleRate = STUDIO_SAMPLE_RATE

    @Volatile
    private var currentFrame = 0

    @Volatile
    private var currentTotalFrames = 0

    @Volatile
    private var playing = false

    @Volatile
    private var runToken = 0

    override fun play(trackIndex: Int, fromSec: Double) {
        val target = tracks.getOrNull(trackIndex) ?: return
        haltInternal()

        val sr = target.sampleRate
        currentSampleRate = sr
        val left = target.channels[0]
        val right = if (target.channels.size > 1) target.channels[1] else left
        val total = left.size
        currentTotalFrames = total
        if (total == 0) return

        val startFrame = ((fromSec * sr).roundToInt()).coerceIn(0, max(0, total - 1))
        currentFrame = startFrame
        playing = true
        val token = ++runToken

        playJob = scope.launch {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(max(minBuf, 8192 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            audioTrack = track
            track.play()

            val chunkFrames = 2048
            val pcm = ShortArray(chunkFrames * 2)
            var frame = startFrame
            try {
                while (frame < total && isActive && token == runToken) {
                    val count = min(chunkFrames, total - frame)
                    for (i in 0 until count) {
                        pcm[i * 2] = (left[frame + i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                        val rSample = if (frame + i < right.size) right[frame + i] else 0f
                        pcm[i * 2 + 1] = (rSample.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    }
                    val written = track.write(pcm, 0, count * 2)
                    if (written <= 0) break
                    frame += written / 2
                    currentFrame = frame
                }
                if (token == runToken && isActive && frame >= total) {
                    playing = false
                    currentFrame = 0
                    withContext(Dispatchers.Main) {
                        if (token == runToken) onEnded()
                    }
                }
            } catch (_: CancellationException) {
            } finally {
                try {
                    track.pause()
                    track.flush()
                    track.stop()
                } catch (_: Exception) {
                }
                try {
                    track.release()
                } catch (_: Exception) {
                }
                if (audioTrack === track) audioTrack = null
            }
        }
    }

    private fun haltInternal(): Double {
        val pos = positionSec()
        runToken++
        playing = false
        playJob?.cancel()
        playJob = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
        } catch (_: Exception) {
        }
        return pos
    }

    override fun pause(): Double = haltInternal()

    override fun positionSec(): Double {
        if (currentSampleRate <= 0) return 0.0
        val total = currentTotalFrames.toDouble() / currentSampleRate
        return (currentFrame.toDouble() / currentSampleRate).coerceIn(0.0, max(0.0, total))
    }

    override fun dispose() {
        haltInternal()
        scope.cancel()
    }
}
