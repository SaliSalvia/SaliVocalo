package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppSettings
import com.example.data.LUFS_TARGETS
import com.example.data.MONITOR_GAINS
import com.example.data.PRE_ROLL_OPTIONS
import com.example.dsp.QualityMode
import com.example.ui.components.ScreenTopBar
import com.example.ui.components.SegmentedTrack
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import com.example.util.fa

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChangeQualityMode: (QualityMode) -> Unit,
    onChangeTargetLufs: (Int) -> Unit,
    onChangeMonitorGain: (Float) -> Unit,
    onChangePreRoll: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val gainLabels = listOf(
        stringResource(R.string.settings_gain_low),
        stringResource(R.string.settings_gain_mid),
        stringResource(R.string.settings_gain_high),
    )

    val lufsNoteRes = when (settings.targetLufs) {
        -16 -> R.string.settings_lufs_16
        -14 -> R.string.settings_lufs_14
        -12 -> R.string.settings_lufs_12
        else -> R.string.settings_lufs_9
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
                title = stringResource(R.string.settings_title),
                onBack = onBack,
            )

            // Built-in Offline Quality Mode (Plus vs Standard)
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.settings_quality_mode),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(12.dp))
            SegmentedTrack(
                options = listOf(
                    stringResource(R.string.settings_mode_plus) to QualityMode.PLUS,
                    stringResource(R.string.settings_mode_std) to QualityMode.STANDARD,
                ),
                selectedValue = settings.qualityMode,
                onSelect = onChangeQualityMode,
                tint = StudioColors.Clean,
                accessibilityLabel = stringResource(R.string.settings_quality_mode),
                modifier = Modifier.testTag("quality_mode_segmented"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    if (settings.qualityMode == QualityMode.PLUS) {
                        R.string.settings_mode_plus_note
                    } else {
                        R.string.settings_mode_std_note
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Target LUFS
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.settings_target_lufs),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(12.dp))
            SegmentedTrack(
                options = LUFS_TARGETS.map { value -> fa(value) to value },
                selectedValue = settings.targetLufs,
                onSelect = onChangeTargetLufs,
                tint = StudioColors.Mix,
                accessibilityLabel = stringResource(R.string.settings_target_lufs),
                modifier = Modifier.testTag("lufs_segmented"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(lufsNoteRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Monitor Gain
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.settings_monitor_gain),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(12.dp))
            SegmentedTrack(
                options = MONITOR_GAINS.mapIndexed { idx, value -> gainLabels[idx] to value },
                selectedValue = settings.monitorGain,
                onSelect = onChangeMonitorGain,
                tint = StudioColors.Clean,
                accessibilityLabel = stringResource(R.string.settings_monitor_gain),
                modifier = Modifier.testTag("gain_segmented"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_monitor_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Pre-Roll Duration for punch-in recording
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.settings_preroll),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(12.dp))
            SegmentedTrack(
                options = PRE_ROLL_OPTIONS.map { sec ->
                    stringResource(R.string.record_preroll_sec_format, fa(sec)) to sec
                },
                selectedValue = settings.preRollSec,
                onSelect = onChangePreRoll,
                tint = StudioColors.Mix,
                accessibilityLabel = stringResource(R.string.settings_preroll),
                modifier = Modifier.testTag("settings_preroll_segmented"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_preroll_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Redmi Note 14 Pro 4G optimization card
            Spacer(modifier = Modifier.height(32.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StudioRadius.Card))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = StudioColors.MixInk,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(22.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.settings_device_note_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_device_note_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Offline Privacy card
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = StudioColors.CleanInk,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_privacy_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.settings_privacy_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
