package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioEngine
import com.example.audio.DualPlayer
import com.example.audio.TakeSession
import com.example.data.AppSettings
import com.example.data.PickedAudioFile
import com.example.data.StoreSnapshot
import com.example.data.TakeFiles
import com.example.data.TakeRepository
import com.example.data.TakeStatus
import com.example.data.VocalSegment
import com.example.dsp.PcmAudio
import com.example.dsp.PipelineInput
import com.example.dsp.STUDIO_SAMPLE_RATE
import com.example.dsp.StageId
import com.example.dsp.StageState
import com.example.dsp.decodeWav
import com.example.dsp.encodeMp3
import com.example.dsp.encodeWav24
import com.example.dsp.runPipeline
import com.example.dsp.stitchVocalSegments
import com.example.util.fa
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StageView(
    val state: StageState = StageState.WAITING,
    val progress: Float = 0f,
)

data class ProcessUiState(
    val takeId: String? = null,
    val running: Boolean = false,
    val failed: Boolean = false,
    val done: Boolean = false,
    val stages: Map<StageId, StageView> = StageId.entries.associateWith { StageView() },
)

private data class AudioHandoff(
    val takeId: String,
    val vocal: FloatArray,
    val beat: PcmAudio?,
    val skipAlignment: Boolean,
)

/** Loaded multi-segment recording workspace (for editing or re-recording an existing take). */
data class LoadedSession(
    val takeId: String?,
    val beatFile: PickedAudioFile?,
    val beatDecoded: PcmAudio?,
    val lyrics: String,
    val segments: List<VocalSegment>,
    val segmentAudio: Map<String, FloatArray>,
)

/** Shared ViewModel coordinating offline repository, multi-segment punch-in recording, lyrics, and 7-stage Plus/Standard DSP. */
class StudioViewModel(application: Application) : AndroidViewModel(application) {
    val repository = TakeRepository(application.applicationContext)
    val audioEngine = AudioEngine(application.applicationContext)

    val storeState: StateFlow<StoreSnapshot> = repository.state

    private val _processState = MutableStateFlow(ProcessUiState())
    val processState: StateFlow<ProcessUiState> = _processState.asStateFlow()

    private var handoff: AudioHandoff? = null
    private var lastNotifyMs = 0L

    init {
        viewModelScope.launch {
            repository.load()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
    }

    fun deleteTake(id: String): () -> Unit = repository.deleteTake(id)

    suspend fun readPickedBeat(uri: Uri): Pair<PickedAudioFile, PcmAudio>? {
        val picked = repository.readPickedAudio(uri) ?: return null
        val decoded = audioEngine.decode(picked.bytes)
        return picked to decoded
    }

    /** Loads an existing take's beat, lyrics, and individual vocal chunks back into the Record Studio. */
    suspend fun loadTakeForSegmentEditing(takeId: String): LoadedSession? = withContext(Dispatchers.IO) {
        val take = repository.getTake(takeId) ?: return@withContext null
        val beatBytes = if (take.beatName != null) repository.readFile(takeId, TakeFiles.BEAT) else null
        val beatFile = if (beatBytes != null && take.beatName != null) PickedAudioFile(take.beatName, beatBytes) else null
        val beatDecoded = if (beatBytes != null) audioEngine.decode(beatBytes) else null

        val audioMap = mutableMapOf<String, FloatArray>()
        val validSegments = mutableListOf<VocalSegment>()
        if (take.segments.isNotEmpty()) {
            for (seg in take.segments) {
                val bytes = repository.readFile(takeId, seg.fileName)
                if (bytes != null) {
                    audioMap[seg.id] = decodeWav(bytes).channels[0]
                    validSegments.add(seg)
                }
            }
        } else {
            // Backward compatibility: older single-chunk take opens as segment 1.
            val rawBytes = repository.readFile(takeId, TakeFiles.RAW)
            if (rawBytes != null) {
                val pcm = decodeWav(rawBytes).channels[0]
                val segId = repository.newSegmentId()
                val seg = VocalSegment(
                    id = segId,
                    label = "تکه ${fa(1)}",
                    startSample = 0,
                    durationSamples = pcm.size,
                    fileName = TakeFiles.segmentFile(segId),
                    rawBeatStart = take.expectedLag,
                )
                audioMap[segId] = pcm
                validSegments.add(seg)
            }
        }

        LoadedSession(
            takeId = takeId,
            beatFile = beatFile,
            beatDecoded = beatDecoded,
            lyrics = take.lyrics,
            segments = validSegments,
            segmentAudio = audioMap,
        )
    }

    fun newSegmentId(): String = repository.newSegmentId()

    suspend fun saveDraftSegment(fileName: String, audio: FloatArray) = withContext(Dispatchers.IO) {
        repository.writeDraftFile(fileName, encodeWav24(arrayOf(audio), STUDIO_SAMPLE_RATE))
    }

    suspend fun startPunchInSession(
        beat: PcmAudio?,
        existingVocal: FloatArray?,
        punchInSample: Int,
        preRollSec: Double,
        punchOutSample: Int? = null,
        onCountdown: (Double?) -> Unit,
        onLevel: (Float) -> Unit,
        onRecordingStarted: () -> Unit,
        onAutoStop: () -> Unit,
    ): TakeSession {
        return audioEngine.startPunchInSession(
            beat = beat,
            existingVocal = existingVocal,
            punchInSample = punchInSample,
            preRollSec = preRollSec,
            punchOutSample = punchOutSample,
            monitorGain = repository.getSettings().monitorGain,
            onCountdown = onCountdown,
            onLevel = onLevel,
            onRecordingStarted = onRecordingStarted,
            onAutoStop = onAutoStop,
        )
    }

    fun buildPreviewMix(beat: PcmAudio?, vocal: FloatArray, startSample: Int = 0): PcmAudio =
        audioEngine.buildPreviewMix(beat, vocal, startSample)

    /**
     * Stitches all recorded vocal segments using equal-power crossfades, saves every segment
     * individually (so any chunk can be re-recorded later), persists lyrics, and hands off
     * straight into the 7-stage Plus/Standard DSP pipeline.
     */
    suspend fun commitMultiSegmentTake(
        existingTakeId: String?,
        beatFile: PickedAudioFile?,
        beatDecoded: PcmAudio?,
        lyrics: String,
        segments: List<VocalSegment>,
        segmentAudio: Map<String, FloatArray>,
    ): String = withContext(Dispatchers.IO) {
        val stitched = stitchVocalSegments(
            segments = segments.mapNotNull { seg -> segmentAudio[seg.id]?.let { seg.startSample to it } },
            sampleRate = STUDIO_SAMPLE_RATE,
        )
        val takeId = existingTakeId ?: repository.newTakeId()
        val quality = repository.getSettings().qualityMode

        // Save every chunk separately so selective re-recording stays available after mastering.
        for (seg in segments) {
            val pcm = segmentAudio[seg.id] ?: continue
            repository.copySegmentToTake(takeId, seg.fileName, encodeWav24(arrayOf(pcm), STUDIO_SAMPLE_RATE))
        }
        repository.writeFile(takeId, TakeFiles.RAW, encodeWav24(arrayOf(stitched), STUDIO_SAMPLE_RATE))
        if (beatFile != null) {
            repository.writeFile(takeId, TakeFiles.BEAT, beatFile.bytes)
        }

        val durationSec = stitched.size.toDouble() / STUDIO_SAMPLE_RATE
        val multiSegmentAligned = segments.size > 1 || segments.firstOrNull()?.startSample != 0
        if (existingTakeId != null && repository.getTake(existingTakeId) != null) {
            repository.updateTake(existingTakeId) { old ->
                old.copy(
                    status = TakeStatus.RECORDED,
                    durationSec = durationSec,
                    beatName = beatFile?.name,
                    expectedLag = 0,
                    lyrics = lyrics,
                    segments = segments,
                    qualityMode = quality,
                    hasMp3 = false,
                )
            }
        } else {
            repository.addTake(
                id = takeId,
                createdAt = System.currentTimeMillis(),
                durationSec = durationSec,
                beatName = beatFile?.name,
                expectedLag = 0,
                lyrics = lyrics,
                segments = segments,
                qualityMode = quality,
            )
        }
        repository.clearDraft()
        handoff = AudioHandoff(
            takeId = takeId,
            vocal = stitched,
            beat = beatDecoded,
            skipAlignment = multiSegmentAligned,
        )
        takeId
    }

    fun clearCompletedProcessFlag(takeId: String) {
        if (_processState.value.takeId == takeId && _processState.value.done) {
            _processState.update { it.copy(done = false) }
        }
    }

    fun processTake(takeId: String) {
        if (_processState.value.running) return
        val take = repository.getTake(takeId) ?: return

        _processState.value = ProcessUiState(
            takeId = takeId,
            running = true,
            failed = false,
            done = false,
            stages = StageId.entries.associateWith { StageView() },
        )
        lastNotifyMs = 0L

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val localHandoff = handoff
                val vocal: FloatArray
                val beat: PcmAudio?
                val skipAlign: Boolean
                if (localHandoff?.takeId == takeId) {
                    vocal = localHandoff.vocal
                    beat = localHandoff.beat
                    skipAlign = localHandoff.skipAlignment
                } else {
                    val rawBytes = repository.readFile(takeId, TakeFiles.RAW)
                        ?: throw IllegalStateException("Recording missing")
                    vocal = decodeWav(rawBytes).channels[0]
                    val beatBytes = if (take.beatName != null) repository.readFile(takeId, TakeFiles.BEAT) else null
                    beat = if (beatBytes != null) audioEngine.decode(beatBytes) else null
                    skipAlign = take.segments.size > 1
                }
                handoff = null

                val settings = repository.getSettings()
                val targetLufs = settings.targetLufs
                val qualityMode = settings.qualityMode
                val result = runPipeline(
                    PipelineInput(
                        vocal = vocal,
                        sampleRate = STUDIO_SAMPLE_RATE,
                        beat = beat?.channels,
                        expectedLag = take.expectedLag,
                        targetLufs = targetLufs,
                        qualityMode = qualityMode,
                        skipAlignment = skipAlign,
                    ),
                ) { stage, state, progress ->
                    val now = System.currentTimeMillis()
                    if (state != StageState.RUNNING || now - lastNotifyMs >= 80L) {
                        lastNotifyMs = now
                        _processState.update { current ->
                            val updatedStages = current.stages.toMutableMap()
                            updatedStages[stage] = StageView(state = state, progress = progress)
                            current.copy(stages = updatedStages)
                        }
                    }
                }

                repository.writeFile(takeId, TakeFiles.MASTER, result.wav)
                repository.updateTake(takeId) { old ->
                    old.copy(
                        status = TakeStatus.DONE,
                        lag = result.lag,
                        lufs = result.lufs,
                        truePeakDb = result.truePeakDb,
                        targetLufs = targetLufs,
                        peaks = result.peaks,
                        durationSec = result.durationSec,
                        qualityMode = qualityMode,
                        hasMp3 = false,
                    )
                }
                _processState.update { it.copy(running = false, done = true, failed = false) }
            } catch (_: Exception) {
                _processState.update { it.copy(running = false, failed = true, done = false) }
            }
        }
    }

    suspend fun loadTakeAudio(takeId: String, lag: Int): Pair<PcmAudio, PcmAudio>? = withContext(Dispatchers.IO) {
        val masterBytes = repository.readFile(takeId, TakeFiles.MASTER) ?: return@withContext null
        val rawBytes = repository.readFile(takeId, TakeFiles.RAW) ?: return@withContext null
        val after = decodeWav(masterBytes)
        val raw = decodeWav(rawBytes).channels[0]
        val start = lag.coerceIn(0, raw.size)
        val before = PcmAudio(after.sampleRate, arrayOf(raw.copyOfRange(start, raw.size)))
        after to before
    }

    fun createDualPlayer(tracks: List<PcmAudio>, onEnded: () -> Unit): DualPlayer =
        audioEngine.createPlayer(tracks, onEnded)

    suspend fun exportAndShare(
        takeId: String,
        title: String,
        kind: String,
        master: PcmAudio?,
        hasMp3: Boolean,
        onMp3Progress: (Float) -> Unit,
    ) {
        if (kind == "mp3" && !hasMp3) {
            val audio = master ?: throw IllegalStateException("Master missing")
            val mp3Bytes = withContext(Dispatchers.Default) {
                encodeMp3(audio.channels, audio.sampleRate, 320, onMp3Progress)
            }
            repository.writeFile(takeId, TakeFiles.MP3, mp3Bytes)
            repository.updateTake(takeId) { it.copy(hasMp3 = true) }
        }
        if (kind == "wav") {
            repository.shareTakeFile(takeId, TakeFiles.MASTER, "$title.wav", "audio/wav")
        } else {
            repository.shareTakeFile(takeId, TakeFiles.MP3, "$title.mp3", "audio/mpeg")
        }
    }
}
