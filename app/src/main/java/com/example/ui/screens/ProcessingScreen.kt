package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.StoreSnapshot
import com.example.dsp.QualityMode
import com.example.dsp.StageState
import com.example.ui.components.CLEAN_STAGE_META
import com.example.ui.components.MIX_STAGE_META
import com.example.ui.components.ScreenTopBar
import com.example.ui.components.StageMeta
import com.example.ui.components.StudioBigButton
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import com.example.util.fa
import com.example.viewmodel.ProcessUiState
import com.example.viewmodel.StageView
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ProcessingScreen(
    takeId: String,
    store: StoreSnapshot,
    processState: ProcessUiState,
    onStart: (String) -> Unit,
    onDone: (String) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val take = store.takes.firstOrNull { it.id == takeId }
    val isMine = processState.takeId == takeId

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(takeId) {
        onStart(takeId)
    }

    LaunchedEffect(isMine, processState.done) {
        if (isMine && processState.done) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onDone(takeId)
        }
    }

    val failed = isMine && processState.failed
    fun viewFor(meta: StageMeta): StageView =
        if (isMine) processState.stages[meta.id] ?: StageView() else StageView()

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
                .padding(top = 8.dp, bottom = 24.dp),
        ) {
            ScreenTopBar(
                title = take?.title ?: stringResource(R.string.processing_title_fallback),
                onBack = onBack,
            )

            Spacer(modifier = Modifier.height(8.dp))
            if (store.ready && take == null) {
                Text(
                    text = stringResource(R.string.take_missing_record),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(if (failed) R.string.processing_failed else R.string.processing_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            val isPlus = store.settings.qualityMode == QualityMode.PLUS
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(StudioRadius.Control))
                    .background(if (isPlus) StudioColors.Clean.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(if (isPlus) R.string.processing_mode_plus else R.string.processing_mode_std),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isPlus) StudioColors.CleanInk else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = stringResource(R.string.studio_section_clean),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = StudioColors.CleanInk,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StudioRadius.Card))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp),
            ) {
                CLEAN_STAGE_META.forEachIndexed { idx, meta ->
                    StageProgressRow(
                        index = idx + 1,
                        meta = meta,
                        stageView = viewFor(meta),
                        tint = StudioColors.Clean,
                        ink = StudioColors.CleanInk,
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = stringResource(R.string.studio_section_mix),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = StudioColors.MixInk,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StudioRadius.Card))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp),
            ) {
                MIX_STAGE_META.forEachIndexed { idx, meta ->
                    StageProgressRow(
                        index = idx + 4,
                        meta = meta,
                        stageView = viewFor(meta),
                        tint = StudioColors.Mix,
                        ink = StudioColors.MixInk,
                    )
                }
            }

            if (failed) {
                Spacer(modifier = Modifier.height(32.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StudioBigButton(
                        label = stringResource(R.string.processing_retry),
                        icon = Icons.Rounded.Refresh,
                        tint = StudioColors.Clean,
                        onClick = { onStart(takeId) },
                        modifier = Modifier.testTag("retry_processing_button"),
                    )
                    StudioBigButton(
                        label = stringResource(R.string.studio_delete_take),
                        tint = Color.Transparent,
                        onClick = { onDelete(takeId) },
                        modifier = Modifier.testTag("delete_failed_take_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun StageProgressRow(
    index: Int,
    meta: StageMeta,
    stageView: StageView,
    tint: Color,
    ink: Color,
) {
    val isRunning = stageView.state == StageState.RUNNING
    val isDone = stageView.state == StageState.DONE
    val isSkipped = stageView.state == StageState.SKIPPED
    val fill = when {
        isDone -> 1f
        isRunning -> max(0.03f, stageView.progress.coerceIn(0f, 1f))
        else -> 0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (stageView.state == StageState.WAITING || isSkipped) 0.55f else 1f)
            .padding(vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (isDone || isRunning) tint else MaterialTheme.colorScheme.secondary),
                contentAlignment = Alignment.Center,
            ) {
                if (isDone) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = StudioColors.PrimaryForeground,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = fa(index),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = StudioColors.PrimaryForeground,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(meta.nameRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(if (isSkipped) R.string.processing_skipped_beat else meta.detailRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isRunning) {
                Text(
                    text = "${fa((stageView.progress * 100f).roundToInt())}٪",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = ink,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(StudioColors.Muted)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(fill, 0f..1f)
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fill)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isDone) tint else ink),
            )
        }
    }
}
