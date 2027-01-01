package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.DualPlayer
import com.example.audio.TakeSession
import com.example.data.PRE_ROLL_OPTIONS
import com.example.data.PickedAudioFile
import com.example.data.StoreSnapshot
import com.example.data.TakeFiles
import com.example.data.VocalSegment
import com.example.dsp.PcmAudio
import com.example.dsp.STUDIO_SAMPLE_RATE
import com.example.dsp.stitchVocalSegments
import com.example.ui.components.LyricsTeleprompterCard
import com.example.ui.components.ScreenTopBar
import com.example.ui.components.SegmentedTrack
import com.example.ui.components.StudioBigButton
import com.example.ui.components.StudioHairline
import com.example.ui.components.WaveformBars
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import com.example.util.clock
import com.example.util.fa
import com.example.util.faOneDecimal
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private enum class RecordPhase {
    IDLE,
    PRIMER,
    STARTING,
    PREROLL,
    RECORDING,
    SAVING,
    DENIED,
}

private const val METER_BARS = 40
private const val MIN_RECORD_SECONDS = 0.8

private data class SelectedBeat(
    val file: PickedAudioFile,
    val decoded: PcmAudio,
)

/** Outlives the composition so stopping the microphone still runs when the screen is disposed. */
private val CleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Composable
fun RecordScreen(
    store: StoreSnapshot,
    viewModel: StudioViewModel,
    editTakeId: String? = null,
    onBack: () -> Unit,
    onRecorded: (String) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var phase by remember { mutableStateOf(RecordPhase.IDLE) }
    var beat by remember { mutableStateOf<SelectedBeat?>(null) }
    var beatBusy by remember { mutableStateOf(false) }
    var loadingExisting by remember { mutableStateOf(editTakeId != null) }
    var errorNote by remember { mutableStateOf<String?>(null) }
    var levels by remember { mutableStateOf(List(METER_BARS) { 0f }) }
    var elapsedSec by remember { mutableDoubleStateOf(0.0) }
    var preRollLeftSec by remember { mutableDoubleStateOf(0.0) }
    var session by remember { mutableStateOf<TakeSession?>(null) }

    // Lyrics teleprompter state — always visible and scrollable before & during recording.
    var lyrics by remember { mutableStateOf("") }

    // Multi-segment punch-in state.
    var segments by remember { mutableStateOf<List<VocalSegment>>(emptyList()) }
    val segmentAudio = remember { mutableStateMapOf<String, FloatArray>() }
    var reRecordTarget by remember { mutableStateOf<VocalSegment?>(null) }
    var activePunchInSample by remember { mutableStateOf(0) }
    var activeStopHandled by remember { mutableStateOf(false) }

    // Preview playback state (full stitched song or single segment).
    var previewPlayer by remember { mutableStateOf<DualPlayer?>(null) }
    var previewKey by remember { mutableStateOf<String?>(null) } // "full" or seg.id

    val openErrorMsg = stringResource(R.string.record_beat_open_error)
    val startErrorMsg = stringResource(R.string.record_start_error)
    val shortErrorMsg = stringResource(R.string.record_too_short)
    val saveErrorMsg = stringResource(R.string.record_save_error)
    val loadErrorMsg = stringResource(R.string.record_load_error)
    val segLabel: (Int) -> String = { n -> context.getString(R.string.record_seg_label_format, fa(n)) }
    val committedRef = remember { booleanArrayOf(false) }

    val preRollSec = store.settings.preRollSec

    fun stopPreview() {
        previewPlayer?.dispose()
        previewPlayer = null
        previewKey = null
    }

    fun persistDraft() {
        // Only brand-new takes use the draft slot; editing an existing take never overwrites it.
        if (editTakeId != null) return
        val draftBeat = beat
        val draftLyrics = lyrics
        val draftSegments = segments
        scope.launch {
            try {
                viewModel.saveDraft(draftLyrics, draftBeat?.file, draftSegments)
            } catch (_: Exception) {
            }
        }
    }

    // Load an existing take for editing, or restore an interrupted unsaved session.
    LaunchedEffect(editTakeId) {
        loadingExisting = true
        try {
            val loaded = if (editTakeId != null) {
                viewModel.loadTakeForSegmentEditing(editTakeId)
            } else {
                viewModel.loadDraftForEditing()
            }
            if (loaded != null) {
                if (loaded.beatFile != null && loaded.beatDecoded != null) {
                    beat = SelectedBeat(loaded.beatFile, loaded.beatDecoded)
                }
                lyrics = loaded.lyrics
                segments = loaded.segments
                segmentAudio.clear()
                segmentAudio.putAll(loaded.segmentAudio)
            }
        } catch (_: Exception) {
            if (editTakeId != null) errorNote = loadErrorMsg
        } finally {
            loadingExisting = false
        }
    }

    val keepAwake = phase == RecordPhase.STARTING ||
        phase == RecordPhase.PREROLL ||
        phase == RecordPhase.RECORDING ||
        phase == RecordPhase.SAVING ||
        previewKey != null
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    DisposableEffect(Unit) {
        onDispose {
            // rememberCoroutineScope is already cancelled here, so cleanup runs on its own scope.
            stopPreview()
            val active = session
            session = null
            val draftBeat = beat
            val draftLyrics = lyrics
            val draftSegments = segments
            val wasCommitted = committedRef[0]
            CleanupScope.launch {
                if (active != null) {
                    try {
                        active.stop()
                    } catch (_: Exception) {
                    }
                }
                if (!wasCommitted && editTakeId == null) {
                    try {
                        viewModel.saveDraft(draftLyrics, draftBeat?.file, draftSegments)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    val beatPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        stopPreview()
        errorNote = null
        beatBusy = true
        scope.launch {
            try {
                val result = viewModel.readPickedBeat(uri)
                if (result != null) {
                    beat = SelectedBeat(file = result.first, decoded = result.second)
                    persistDraft()
                }
            } catch (_: Exception) {
                errorNote = openErrorMsg
            } finally {
                beatBusy = false
            }
        }
    }

    fun buildCurrentStitched(excludeSegId: String? = null): FloatArray {
        val pairs = segments
            .filter { it.id != excludeSegId }
            .mapNotNull { seg -> segmentAudio[seg.id]?.let { seg.startSample to it } }
        return if (pairs.isEmpty()) FloatArray(0) else stitchVocalSegments(pairs, STUDIO_SAMPLE_RATE)
    }

    fun nextAppendSample(): Int {
        if (segments.isEmpty()) return 0
        return segments.maxOf { it.startSample + it.durationSamples }
    }

    fun finishActiveRecording() {
        if (activeStopHandled) return
        val active = session ?: return
        activeStopHandled = true
        session = null
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        phase = RecordPhase.SAVING
        val target = reRecordTarget
        val punchIn = activePunchInSample
        scope.launch {
            try {
                val result = active.stop()
                if (result.vocal.size < STUDIO_SAMPLE_RATE * MIN_RECORD_SECONDS) {
                    phase = RecordPhase.IDLE
                    reRecordTarget = null
                    errorNote = shortErrorMsg
                    return@launch
                }
                if (target != null) {
                    // Selective re-record: replace ONLY this chunk, keeping its slot intact.
                    val newSegId = viewModel.newSegmentId()
                    val fileName = TakeFiles.segmentFile(newSegId)
                    viewModel.saveDraftSegment(fileName, result.vocal)
                    val updated = target.copy(
                        id = newSegId,
                        durationSamples = result.vocal.size,
                        fileName = fileName,
                        rawBeatStart = result.beatStart,
                    )
                    segmentAudio.remove(target.id)
                    segmentAudio[newSegId] = result.vocal
                    segments = segments.map { if (it.id == target.id) updated else it }
                        .sortedBy { it.startSample }
                    reRecordTarget = null
                } else {
                    val segId = viewModel.newSegmentId()
                    val fileName = TakeFiles.segmentFile(segId)
                    viewModel.saveDraftSegment(fileName, result.vocal)
                    val nextNum = segments.size + 1
                    val newSeg = VocalSegment(
                        id = segId,
                        label = segLabel(nextNum),
                        startSample = punchIn,
                        durationSamples = result.vocal.size,
                        fileName = fileName,
                        rawBeatStart = result.beatStart,
                    )
                    segmentAudio[segId] = result.vocal
                    segments = (segments + newSeg).sortedBy { it.startSample }
                }
                elapsedSec = 0.0
                preRollLeftSec = 0.0
                levels = List(METER_BARS) { 0f }
                phase = RecordPhase.IDLE
                persistDraft()
            } catch (_: Exception) {
                phase = RecordPhase.IDLE
                reRecordTarget = null
                errorNote = saveErrorMsg
            }
        }
    }

    fun beginSession(target: VocalSegment?) {
        stopPreview()
        persistDraft()
        errorNote = null
        activeStopHandled = false
        reRecordTarget = target
        val isContinuing = target == null && segments.isNotEmpty()
        val punchIn = target?.startSample ?: nextAppendSample()
        activePunchInSample = punchIn
        val punchOut = target?.let { it.startSample + it.durationSamples }
        val neededPreRoll = if (target != null || isContinuing) preRollSec.toDouble() else 0.0
        val existingVocal = if (target != null) {
            buildCurrentStitched(excludeSegId = target.id)
        } else if (isContinuing) {
            buildCurrentStitched()
        } else {
            null
        }

        phase = RecordPhase.STARTING
        levels = List(METER_BARS) { 0f }
        elapsedSec = 0.0
        preRollLeftSec = neededPreRoll
        scope.launch {
            var capturedStartMs = 0L
            try {
                val active = viewModel.startPunchInSession(
                    beat = beat?.decoded,
                    existingVocal = existingVocal,
                    punchInSample = punchIn,
                    preRollSec = neededPreRoll,
                    punchOutSample = punchOut,
                    onCountdown = { remaining ->
                        if (remaining != null) {
                            preRollLeftSec = remaining
                            phase = RecordPhase.PREROLL
                        } else {
                            preRollLeftSec = 0.0
                        }
                    },
                    onLevel = { level ->
                        levels = levels.drop(1) + level
                        if (capturedStartMs > 0L) {
                            elapsedSec = (System.currentTimeMillis() - capturedStartMs) / 1000.0
                        }
                    },
                    onRecordingStarted = {
                        capturedStartMs = System.currentTimeMillis()
                        preRollLeftSec = 0.0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        phase = RecordPhase.RECORDING
                    },
                    onAutoStop = {
                        finishActiveRecording()
                    },
                )
                session = active
                if (neededPreRoll <= 0.0 && phase == RecordPhase.STARTING) {
                    capturedStartMs = System.currentTimeMillis()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    phase = RecordPhase.RECORDING
                }
            } catch (_: Exception) {
                phase = RecordPhase.IDLE
                reRecordTarget = null
                errorNote = startErrorMsg
            }
        }
    }

    var pendingReRecordTarget by remember { mutableStateOf<VocalSegment?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            val target = pendingReRecordTarget
            pendingReRecordTarget = null
            beginSession(target)
        } else {
            phase = RecordPhase.DENIED
        }
    }

    fun requestStart(target: VocalSegment? = null) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            beginSession(target)
        } else {
            pendingReRecordTarget = target
            phase = RecordPhase.PRIMER
        }
    }

    fun toggleFullPreview() {
        if (previewKey == "full") {
            stopPreview()
            return
        }
        val stitched = buildCurrentStitched()
        if (stitched.isEmpty()) return
        stopPreview()
        val mix = viewModel.buildPreviewMix(beat?.decoded, stitched, startSample = 0)
        val p = viewModel.createDualPlayer(listOf(mix)) {
            previewKey = null
        }
        previewPlayer = p
        previewKey = "full"
        p.play(0, 0.0)
    }

    fun toggleSegmentPreview(seg: VocalSegment) {
        if (previewKey == seg.id) {
            stopPreview()
            return
        }
        val audio = segmentAudio[seg.id] ?: return
        stopPreview()
        val mix = viewModel.buildPreviewMix(beat?.decoded, audio, startSample = seg.startSample, lengthSamples = audio.size)
        val p = viewModel.createDualPlayer(listOf(mix)) {
            previewKey = null
        }
        previewPlayer = p
        previewKey = seg.id
        p.play(0, 0.0)
    }

    fun deleteSegment(seg: VocalSegment) {
        if (previewKey == seg.id) stopPreview()
        segmentAudio.remove(seg.id)
        val kept = segments.filter { it.id != seg.id }
            .sortedBy { it.startSample }
            .mapIndexed { idx, s -> s.copy(label = segLabel(idx + 1)) }
        segments = kept
        persistDraft()
    }

    fun finishAndProcessAll() {
        if (segments.isEmpty()) return
        stopPreview()
        errorNote = null
        phase = RecordPhase.SAVING
        committedRef[0] = true
        scope.launch {
            try {
                val id = viewModel.commitMultiSegmentTake(
                    existingTakeId = editTakeId,
                    beatFile = beat?.file,
                    beatDecoded = beat?.decoded,
                    lyrics = lyrics,
                    segments = segments,
                    segmentAudio = segmentAudio.toMap(),
                )
                onRecorded(id)
            } catch (_: Exception) {
                committedRef[0] = false
                phase = RecordPhase.IDLE
                errorNote = saveErrorMsg
            }
        }
    }

    fun leaveScreen() {
        stopPreview()
        val active = session
        session = null
        activeStopHandled = true
        if (active != null) {
            CleanupScope.launch {
                try {
                    active.stop()
                } catch (_: Exception) {
                }
            }
        }
        onBack()
    }

    BackHandler { leaveScreen() }

    val isPreRoll = phase == RecordPhase.PREROLL
    val isRecording = phase == RecordPhase.RECORDING
    val isActiveCapture = isPreRoll || isRecording
    val isBusy = phase == RecordPhase.STARTING || phase == RecordPhase.SAVING || loadingExisting
    val locked = isActiveCapture || isBusy

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 14.dp),
        ) {
            ScreenTopBar(
                title = stringResource(R.string.record_title),
                onBack = { leaveScreen() },
            )

            // Main scrollable workspace: beat picker, always-available Lyrics Teleprompter, pre-roll selector, segments list.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Beat selection card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (locked) 0.65f else 1f)
                        .clip(RoundedCornerShape(StudioRadius.Card))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = StudioColors.MixInk,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = beat?.file?.name ?: stringResource(R.string.record_no_beat),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val detail = if (beat != null) {
                                val sec = beat!!.decoded.channels[0].size.toDouble() / beat!!.decoded.sampleRate
                                stringResource(R.string.record_beat_ready_format, clock(sec))
                            } else {
                                stringResource(R.string.record_no_beat_detail)
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (beatBusy || loadingExisting) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onSurface,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(StudioRadius.Control))
                                .background(MaterialTheme.colorScheme.secondary)
                                .clickable(
                                    enabled = !locked && !beatBusy,
                                    role = Role.Button,
                                ) {
                                    beatPicker.launch(
                                        arrayOf(
                                            "audio/mpeg",
                                            "audio/wav",
                                            "audio/x-wav",
                                            "audio/mp4",
                                            "audio/x-m4a",
                                            "audio/aac",
                                            "audio/ogg",
                                            "audio/*",
                                        ),
                                    )
                                }
                                .testTag("pick_beat_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(if (beat != null) R.string.record_change_beat else R.string.record_pick_beat),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        if (beat != null) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(StudioRadius.Control))
                                    .background(MaterialTheme.colorScheme.secondary)
                                    .clickable(
                                        enabled = !locked,
                                        role = Role.Button,
                                    ) {
                                        stopPreview()
                                        beat = null
                                        persistDraft()
                                    }
                                    .padding(horizontal = 16.dp)
                                    .testTag("remove_beat_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.record_remove_beat),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.record_beat_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Always-visible scrollable Lyrics Teleprompter panel (editable before, readable & scrollable during recording)
                LyricsTeleprompterCard(
                    lyrics = lyrics,
                    onLyricsChange = { lyrics = it },
                    isRecording = isActiveCapture,
                    fontScaleIndex = store.settings.lyricsFontScale,
                    onFontScaleChange = { idx ->
                        viewModel.updateSettings { it.copy(lyricsFontScale = idx) }
                    },
                )

                // Pre-roll selector (used when continuing or re-recording a segment)
                if (!isActiveCapture && segments.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(StudioRadius.Card))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.record_preroll_label),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SegmentedTrack(
                            options = PRE_ROLL_OPTIONS.map { sec ->
                                stringResource(R.string.record_preroll_sec_format, fa(sec)) to sec
                            },
                            selectedValue = preRollSec,
                            onSelect = { sec ->
                                viewModel.updateSettings { it.copy(preRollSec = sec) }
                            },
                            tint = StudioColors.Mix,
                            accessibilityLabel = stringResource(R.string.record_preroll_label),
                            modifier = Modifier.testTag("record_preroll_segmented"),
                        )
                    }
                }

                // Recorded Segments Timeline Card (supports full song preview, chunk preview, selective re-record & delete)
                if (segments.isNotEmpty() && !isActiveCapture) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(StudioRadius.Card))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.record_segments_heading),
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val fullPlaying = previewKey == "full"
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(StudioRadius.Control))
                                    .background(if (fullPlaying) StudioColors.Mix else MaterialTheme.colorScheme.secondary)
                                    .clickable(enabled = !isBusy, role = Role.Button) { toggleFullPreview() }
                                    .padding(horizontal = 12.dp)
                                    .testTag("play_full_preview_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (fullPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (fullPlaying) StudioColors.PrimaryForeground else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(if (fullPlaying) R.string.record_stop_preview else R.string.record_play_full),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (fullPlaying) StudioColors.PrimaryForeground else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.record_seg_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        segments.forEachIndexed { idx, seg ->
                            if (idx > 0) StudioHairline()
                            SegmentRow(
                                segment = seg,
                                playing = previewKey == seg.id,
                                enabled = !isBusy,
                                onPreview = { toggleSegmentPreview(seg) },
                                onReRecord = { requestStart(target = seg) },
                                onDelete = { deleteSegment(seg) },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Compact live meter & clock dock (always reachable while lyrics remain scrollable above)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StudioRadius.Card))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (reRecordTarget != null && (isActiveCapture || phase == RecordPhase.STARTING || phase == RecordPhase.SAVING)) {
                    Text(
                        text = stringResource(R.string.record_rerecording_badge, reRecordTarget!!.label),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = StudioColors.MixInk,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (isPreRoll) {
                            faOneDecimal(preRollLeftSec)
                        } else {
                            clock(elapsedSec)
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = when {
                            isRecording -> StudioColors.CleanInk
                            isPreRoll -> StudioColors.MixInk
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        WaveformBars(
                            peaks = levels,
                            height = 38.dp,
                            gap = 2.dp,
                            activeColor = when {
                                isRecording -> StudioColors.CleanInk
                                isPreRoll -> StudioColors.MixInk
                                else -> MaterialTheme.colorScheme.secondary
                            },
                            accessibilityLabel = stringResource(R.string.record_level_cd),
                        )
                    }
                }

                Text(
                    text = when {
                        isPreRoll -> stringResource(R.string.record_status_preroll_format, faOneDecimal(preRollLeftSec))
                        isRecording -> stringResource(R.string.record_status_recording)
                        phase == RecordPhase.SAVING -> stringResource(R.string.record_status_saving)
                        phase == RecordPhase.STARTING -> stringResource(R.string.record_status_starting)
                        else -> stringResource(R.string.record_status_idle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isPreRoll) StudioColors.MixInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            if (errorNote != null) {
                Text(
                    text = errorNote!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Primary bottom action bar
            when (phase) {
                RecordPhase.PRIMER -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(StudioRadius.Card))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = StudioColors.CleanInk,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = stringResource(R.string.record_primer_title),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = stringResource(R.string.record_primer_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StudioBigButton(
                            label = stringResource(R.string.record_continue),
                            tint = StudioColors.Clean,
                            onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            modifier = Modifier.testTag("mic_primer_continue_button"),
                        )
                    }
                }
                RecordPhase.DENIED -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(StudioRadius.Card))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.record_denied_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.record_denied_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StudioBigButton(
                            label = stringResource(R.string.record_open_settings),
                            tint = StudioColors.Clean,
                            onClick = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            },
                            modifier = Modifier.testTag("open_settings_button"),
                        )
                    }
                }
                RecordPhase.PREROLL -> {
                    StudioBigButton(
                        label = stringResource(R.string.record_cancel_rerecord),
                        icon = Icons.Rounded.Stop,
                        tint = StudioColors.Mix,
                        onClick = {
                            val active = session
                            session = null
                            activeStopHandled = true
                            reRecordTarget = null
                            phase = RecordPhase.IDLE
                            preRollLeftSec = 0.0
                            levels = List(METER_BARS) { 0f }
                            if (active != null) {
                                scope.launch {
                                    try {
                                        active.stop()
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("record_cancel_rerecord"),
                    )
                }
                RecordPhase.RECORDING -> {
                    val stopLabel = if (reRecordTarget != null) {
                        stringResource(R.string.record_stop_replace_btn, reRecordTarget!!.label)
                    } else {
                        stringResource(R.string.record_stop_save_seg_btn)
                    }
                    StudioBigButton(
                        label = stopLabel,
                        icon = Icons.Rounded.Check,
                        tint = StudioColors.Mix,
                        onClick = { finishActiveRecording() },
                        modifier = Modifier.testTag("stop_record_button"),
                    )
                }
                else -> {
                    if (segments.isEmpty()) {
                        StudioBigButton(
                            label = stringResource(R.string.record_start_btn),
                            icon = Icons.Rounded.Mic,
                            tint = StudioColors.Clean,
                            enabled = !isBusy && !beatBusy,
                            onClick = { requestStart(target = null) },
                            modifier = Modifier.testTag("start_record_button"),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudioBigButton(
                                label = stringResource(R.string.record_start_continue_btn, fa(preRollSec)),
                                icon = Icons.Rounded.Mic,
                                tint = StudioColors.Clean,
                                enabled = !isBusy && !beatBusy,
                                onClick = { requestStart(target = null) },
                                modifier = Modifier.testTag("continue_record_button"),
                            )
                            StudioBigButton(
                                label = stringResource(R.string.record_finish_process_btn),
                                icon = Icons.Rounded.AutoAwesome,
                                tint = StudioColors.Mix,
                                enabled = !isBusy && !beatBusy,
                                onClick = { finishAndProcessAll() },
                                modifier = Modifier.testTag("finish_process_button"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentRow(
    segment: VocalSegment,
    playing: Boolean,
    enabled: Boolean,
    onPreview: () -> Unit,
    onReRecord: () -> Unit,
    onDelete: () -> Unit,
) {
    val startSec = segment.startSample.toDouble() / STUDIO_SAMPLE_RATE
    val endSec = (segment.startSample + segment.durationSamples).toDouble() / STUDIO_SAMPLE_RATE

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = segment.label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.record_seg_range_format, clock(startSec), clock(endSec)),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        IconButton(
            onClick = onPreview,
            enabled = enabled,
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("seg_preview_${segment.id}"),
        ) {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.record_seg_preview),
                tint = if (playing) StudioColors.MixInk else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp),
            )
        }

        IconButton(
            onClick = onReRecord,
            enabled = enabled,
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("seg_rerecord_${segment.id}"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = stringResource(R.string.record_seg_rerecord),
                tint = StudioColors.CleanInk,
                modifier = Modifier.size(22.dp),
            )
        }

        IconButton(
            onClick = onDelete,
            enabled = enabled,
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("seg_delete_${segment.id}"),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.record_seg_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
