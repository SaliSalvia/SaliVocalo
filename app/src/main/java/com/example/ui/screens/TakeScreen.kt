package com.example.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.DualPlayer
import com.example.data.StoreSnapshot
import com.example.dsp.PcmAudio
import com.example.dsp.QualityMode
import com.example.dsp.WAVE_BARS
import com.example.dsp.computePeaks
import com.example.ui.components.ScreenTopBar
import com.example.ui.components.SegmentedTrack
import com.example.ui.components.StudioIconButton
import com.example.ui.components.WaveformBars
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import com.example.util.clock
import com.example.util.fa
import com.example.util.faOneDecimal
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class TakeTrack(val index: Int) {
    AFTER(0),
    BEFORE(1),
}

private enum class LoadState {
    LOADING,
    READY,
    MISSING,
}

private val EMPTY_PEAKS = List(WAVE_BARS) { 0.08f }

@Composable
fun TakeScreen(
    takeId: String,
    store: StoreSnapshot,
    viewModel: StudioViewModel,
    onBack: () -> Unit,
    onDelete: (String) -> Unit,
    onReprocess: (String) -> Unit,
    onEditSegments: (String) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val take = store.takes.firstOrNull { it.id == takeId }

    var loadState by remember { mutableStateOf(LoadState.LOADING) }
    var track by remember { mutableStateOf(TakeTrack.AFTER) }
    var playing by remember { mutableStateOf(false) }
    var positionSec by remember { mutableDoubleStateOf(0.0) }
    var beforePeaks by remember { mutableStateOf(EMPTY_PEAKS) }
    var mp3Progress by remember { mutableStateOf<Float?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<DualPlayer?>(null) }
    var masterAudio by remember { mutableStateOf<PcmAudio?>(null) }

    val lag = take?.lag ?: 0

    LaunchedEffect(takeId, lag) {
        loadState = LoadState.LOADING
        try {
            val loaded = viewModel.loadTakeAudio(takeId, lag)
            if (loaded == null) {
                loadState = LoadState.MISSING
                return@LaunchedEffect
            }
            val (after, before) = loaded
            masterAudio = after
            beforePeaks = computePeaks(before.channels, WAVE_BARS)
            player?.dispose()
            player = viewModel.createDualPlayer(listOf(after, before)) {
                playing = false
                positionSec = 0.0
            }
            loadState = LoadState.READY
        } catch (_: Exception) {
            loadState = LoadState.MISSING
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            player?.dispose()
            player = null
        }
    }

    LaunchedEffect(playing, player) {
        if (!playing) return@LaunchedEffect
        while (playing) {
            positionSec = player?.positionSec() ?: 0.0
            delay(100)
        }
    }

    if (take == null) {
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
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp),
            ) {
                ScreenTopBar(
                    title = stringResource(R.string.take_fallback_title),
                    onBack = onBack,
                )
                if (store.ready) {
                    if (take.qualityMode == QualityMode.PLUS || take.segments.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (take.qualityMode == QualityMode.PLUS) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(StudioRadius.Control))
                                .background(StudioColors.Clean.copy(alpha = 0.2f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.studio_badge_plus),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = StudioColors.CleanInk,
                            )
                        }
                    }
                    if (take.segments.size > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(StudioRadius.Control))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.studio_segments_count_format, fa(take.segments.size)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.take_missing_record),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    val duration = take.durationSec
    val isAfter = track == TakeTrack.AFTER
    val tint = if (isAfter) StudioColors.Mix else StudioColors.Clean
    val ink = if (isAfter) StudioColors.MixInk else StudioColors.CleanInk
    val peaks = if (isAfter) take.peaks ?: EMPTY_PEAKS else beforePeaks
    val exporting = mp3Progress != null
    val exportEnabled = loadState == LoadState.READY && !exporting
    val exportErrorMsg = stringResource(R.string.take_export_error)

    fun togglePlay() {
        val p = player ?: return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (playing) {
            positionSec = p.pause()
            playing = false
        } else {
            val startAt = if (positionSec >= duration - 0.1) 0.0 else positionSec
            p.play(track.index, startAt)
            playing = true
        }
    }

    fun switchTrack(next: TakeTrack) {
        track = next
        val p = player
        if (p != null && playing) {
            p.play(next.index, p.positionSec())
        }
    }

    fun seek(fraction: Float) {
        val at = fraction * duration
        positionSec = at
        if (playing) player?.play(track.index, at)
    }

    fun share(kind: String) {
        note = null
        scope.launch {
            try {
                if (kind == "mp3" && !take.hasMp3) mp3Progress = 0f
                viewModel.exportAndShare(
                    takeId = take.id,
                    title = take.title,
                    kind = kind,
                    master = masterAudio,
                    hasMp3 = take.hasMp3,
                    onMp3Progress = { p -> mp3Progress = p },
                )
                mp3Progress = null
            } catch (_: Exception) {
                mp3Progress = null
                note = exportErrorMsg
            }
        }
    }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 32.dp),
        ) {
            ScreenTopBar(
                title = take.title,
                onBack = onBack,
                trailing = {
                    StudioIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.studio_delete_take),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = {
                            player?.pause()
                            onDelete(take.id)
                        },
                        modifier = Modifier.testTag("delete_take_button"),
                    )
                },
            )

            Spacer(modifier = Modifier.height(32.dp))
            SegmentedTrack(
                options = listOf(
                    stringResource(R.string.take_after) to TakeTrack.AFTER,
                    stringResource(R.string.take_before) to TakeTrack.BEFORE,
                ),
                selectedValue = track,
                onSelect = ::switchTrack,
                tint = tint,
                accessibilityLabel = stringResource(R.string.take_version_cd),
                modifier = Modifier.testTag("ab_segmented"),
            )

            Spacer(modifier = Modifier.height(32.dp))
            WaveformBars(
                peaks = if (loadState == LoadState.LOADING && !isAfter) EMPTY_PEAKS else peaks,
                height = 132.dp,
                gap = 2.dp,
                activeColor = ink,
                restColor = ink.copy(alpha = 0.30f),
                progress = if (duration > 0) (positionSec / duration).toFloat().coerceIn(0f, 1f) else 0f,
                onSeek = if (loadState == LoadState.READY) ::seek else null,
                accessibilityLabel = stringResource(R.string.take_wave_cd),
                modifier = Modifier.testTag("take_waveform"),
            )

            Spacer(modifier = Modifier.height(8.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = clock(positionSec),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = clock(duration),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val playCd = stringResource(if (playing) R.string.take_pause else R.string.take_play)
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(if (loadState == LoadState.READY) tint else MaterialTheme.colorScheme.secondary)
                        .semantics { contentDescription = playCd }
                        .clickable(
                            enabled = loadState == LoadState.READY,
                            role = Role.Button,
                            onClick = ::togglePlay,
                        )
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = playCd,
                        tint = StudioColors.PrimaryForeground,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        when {
                            loadState == LoadState.MISSING -> R.string.take_missing_files
                            isAfter && take.beatName != null -> R.string.take_caption_after_beat
                            isAfter -> R.string.take_caption_after_solo
                            else -> R.string.take_caption_before
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StudioRadius.Card))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MeterReading(
                    label = stringResource(R.string.take_loudness),
                    value = take.lufs?.takeIf { it.isFinite() }?.let(::faOneDecimal) ?: "—",
                    unit = "LUFS",
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(44.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                MeterReading(
                    label = stringResource(R.string.take_true_peak),
                    value = take.truePeakDb?.takeIf { it.isFinite() }?.let(::faOneDecimal) ?: "—",
                    unit = "dBTP",
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = stringResource(R.string.take_export),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExportCard(
                    title = "WAV",
                    detail = stringResource(R.string.take_wav_detail),
                    enabled = exportEnabled,
                    onClick = { share("wav") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_wav_button"),
                )
                ExportCard(
                    title = "MP3",
                    detail = if (exporting) {
                        stringResource(R.string.take_mp3_building_format, fa(((mp3Progress ?: 0f) * 100f).roundToInt()))
                    } else {
                        stringResource(R.string.take_mp3_detail)
                    },
                    enabled = exportEnabled,
                    onClick = { share("mp3") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_mp3_button"),
                )
            }

            if (note != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = note!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(modifier = Modifier.height(28.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(StudioRadius.Control))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button) {
                        player?.pause()
                        onEditSegments(take.id)
                    }
                    .testTag("edit_segments_button"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = null,
                    tint = StudioColors.MixInk,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.take_edit_segments),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.MixInk,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(StudioRadius.Control))
                    .clickable(role = Role.Button) {
                        player?.pause()
                        onReprocess(take.id)
                    }
                    .testTag("reprocess_button"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.take_reprocess),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.CleanInk,
                )
            }
        }
    }
}

@Composable
private fun MeterReading(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExportCard(
    title: String,
    detail: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shareCd = stringResource(R.string.take_share_cd_format, title)
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.6f)
            .heightIn(min = 96.dp)
            .clip(RoundedCornerShape(StudioRadius.Card))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = shareCd }
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
                imageVector = Icons.Rounded.Share,
                contentDescription = null,
                tint = StudioColors.MixInk,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
