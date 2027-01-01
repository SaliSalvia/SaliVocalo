package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.dsp.StageId
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import kotlin.math.max
import kotlin.math.roundToInt

data class StageMeta(
    val id: StageId,
    val nameRes: Int,
    val detailRes: Int,
)

val CLEAN_STAGE_META = listOf(
    StageMeta(StageId.ALIGN, R.string.stage_align_name, R.string.stage_align_detail),
    StageMeta(StageId.LEAK, R.string.stage_leak_name, R.string.stage_leak_detail),
    StageMeta(StageId.DENOISE, R.string.stage_denoise_name, R.string.stage_denoise_detail),
)

val MIX_STAGE_META = listOf(
    StageMeta(StageId.CHAIN, R.string.stage_chain_name, R.string.stage_chain_detail),
    StageMeta(StageId.MIX, R.string.stage_mix_name, R.string.stage_mix_detail),
    StageMeta(StageId.MASTER, R.string.stage_master_name, R.string.stage_master_detail),
    StageMeta(StageId.EXPORT, R.string.stage_export_name, R.string.stage_export_detail),
)

@Composable
fun StudioHairline(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
fun StudioIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onBackground,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Top header row of secondary screens: back button sits at start (right side in RTL). */
@Composable
fun ScreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StudioIconButton(
            icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.studio_back),
            onClick = onBack,
            modifier = Modifier.testTag("back_button"),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** Helper chevron pointing toward the forward direction in RTL layouts. */
@Composable
fun ForwardChevron(tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(18.dp),
    )
}

/** Exclusive segmented choice pill track matching SalviaVocalo's design. */
@Composable
fun <V> SegmentedTrack(
    options: List<Pair<String, V>>,
    selectedValue: V,
    onSelect: (V) -> Unit,
    tint: Color,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StudioRadius.Control))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp)
            .semantics { contentDescription = accessibilityLabel },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selectedValue
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(StudioRadius.Control - 3.dp))
                    .background(if (isSelected) tint else Color.Transparent)
                    .semantics {
                        role = Role.Tab
                        selected = isSelected
                    }
                    .clickable {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (isSelected) StudioColors.PrimaryForeground else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Tall pill primary CTA button matching SalviaVocalo's signature console buttons. */
@Composable
fun StudioBigButton(
    label: String,
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val bgColor = if (enabled) tint else MaterialTheme.colorScheme.secondary
    val fgColor = if (enabled) StudioColors.PrimaryForeground else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(StudioRadius.Pill))
            .background(bgColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Console waveform/level meter bar display. Time always runs left-to-right regardless of RTL locale.
 * Supports tap and drag scrubbing when [onSeek] is provided.
 */
@Composable
fun WaveformBars(
    peaks: List<Float>,
    height: Dp,
    activeColor: Color,
    modifier: Modifier = Modifier,
    restColor: Color? = null,
    progress: Float = 1f,
    gap: Dp = 2.dp,
    onSeek: ((Float) -> Unit)? = null,
    accessibilityLabel: String? = null,
) {
    val touchModifier = if (onSeek != null) {
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pointerInput(peaks.size, onSeek) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeek((offset.x / size.width).coerceIn(0f, 1f))
                    }
                }
            }
            .pointerInput(peaks.size, onSeek) {
                detectHorizontalDragGestures { change, _ ->
                    if (size.width > 0) {
                        change.consume()
                        onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                }
            }
    } else {
        modifier.fillMaxWidth()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = touchModifier.then(
                if (accessibilityLabel != null) {
                    Modifier.semantics { contentDescription = accessibilityLabel }
                } else {
                    Modifier
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height),
            ) {
                if (peaks.isEmpty()) return@Canvas
                val count = peaks.size
                val gapPx = gap.toPx()
                val totalGap = gapPx * (count - 1)
                val barWidth = max(1f, (size.width - totalGap) / count)
                val playedCount = (progress.coerceIn(0f, 1f) * count).roundToInt()
                val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                val minBarHeight = 3.dp.toPx()

                for (i in 0 until count) {
                    val p = peaks[i].coerceIn(0f, 1f)
                    val barHeight = max(minBarHeight, p * size.height)
                    val x = i * (barWidth + gapPx)
                    val y = (size.height - barHeight) / 2f
                    val color = if (restColor != null && i >= playedCount) restColor else activeColor
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}
