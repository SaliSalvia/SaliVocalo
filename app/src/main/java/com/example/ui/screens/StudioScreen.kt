package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.StoreSnapshot
import com.example.data.Take
import com.example.data.TakeStatus
import com.example.dsp.QualityMode
import com.example.ui.components.ForwardChevron
import com.example.ui.components.StudioBigButton
import com.example.ui.components.StudioHairline
import com.example.ui.components.StudioIconButton
import com.example.ui.components.WaveformBars
import com.example.ui.theme.StudioColors
import com.example.util.clock
import com.example.util.fa
import com.example.util.formatWhen
import kotlin.math.roundToInt

// Resting levels of the seven channels, drawn as the strip of a studio console.
private val CHANNEL_STRIP = listOf(0.62f, 0.86f, 0.48f, 0.74f, 0.95f, 0.58f, 0.80f)

@Composable
fun StudioScreen(
    store: StoreSnapshot,
    onOpenSettings: () -> Unit,
    onNewTake: () -> Unit,
    onOpenTake: (Take) -> Unit,
    onDeleteTake: (Take) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(top = 8.dp, bottom = 140.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") {
                StudioHeader(
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.widthIn(max = 600.dp),
                )
            }

            if (store.ready && store.takes.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.studio_empty_takes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                    )
                }
            } else {
                itemsIndexed(
                    items = store.takes,
                    key = { _, take -> take.id },
                ) { index, take ->
                    Column(modifier = Modifier.widthIn(max = 600.dp)) {
                        if (index > 0) {
                            StudioHairline(modifier = Modifier.padding(horizontal = 20.dp))
                        }
                        TakeRow(
                            take = take,
                            onOpen = { onOpenTake(take) },
                            onDelete = { onDeleteTake(take) },
                        )
                    }
                }
            }
        }

        // Bottom floating gradient + primary record button with navigation bar inset clearance.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, StudioColors.Background),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioColors.Background)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                StudioBigButton(
                    label = stringResource(R.string.studio_new_take),
                    icon = Icons.Rounded.Mic,
                    tint = StudioColors.Clean,
                    onClick = onNewTake,
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .testTag("new_take_button"),
                )
            }
        }
    }
}

@Composable
private fun StudioHeader(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            StudioIconButton(
                icon = Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.studio_settings),
                onClick = onOpenSettings,
                modifier = Modifier.testTag("settings_button"),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.studio_title),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.studio_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(32.dp))
        ChannelStrip()

        Spacer(modifier = Modifier.height(32.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = StudioColors.CleanInk,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.studio_privacy_line),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(48.dp))
        Text(
            text = stringResource(R.string.studio_takes_heading),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun ChannelStrip() {
    val cd = stringResource(R.string.studio_strip_cd)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = cd },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CHANNEL_STRIP.forEachIndexed { index, level ->
                val tint = if (index < 3) StudioColors.Clean else StudioColors.Mix
                val litCount = (level * 12f).roundToInt()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(112.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    for (row in 0 until 12) {
                        val isLit = (12 - row) <= litCount
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (isLit) tint else StudioColors.Muted),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CHANNEL_STRIP.indices.forEach { i ->
                Text(
                    text = fa(i + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.studio_section_clean),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.CleanInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(3f),
            )
            Text(
                text = stringResource(R.string.studio_section_mix),
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.MixInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(4f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TakeRow(
    take: Take,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDone = take.status == TakeStatus.DONE
    val statusLabel = stringResource(
        if (isDone) R.string.studio_take_ready else R.string.studio_take_unprocessed,
    )
    val deleteHint = stringResource(R.string.studio_delete_hint)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onDelete,
                onLongClickLabel = deleteHint,
            )
            .semantics { contentDescription = "${take.title}، $statusLabel" }
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("take_item_${take.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = take.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${formatWhen(take.createdAt)} · ${clock(take.durationSec)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (take.qualityMode == QualityMode.PLUS) {
                    Text(
                        text = "· ${stringResource(R.string.studio_badge_plus)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = StudioColors.CleanInk,
                        maxLines = 1,
                    )
                }
                if (take.segments.size > 1) {
                    Text(
                        text = "· ${stringResource(R.string.studio_segments_count_format, fa(take.segments.size))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.MixInk,
                        maxLines = 1,
                    )
                }
            }
        }

        if (isDone && !take.peaks.isNullOrEmpty()) {
            val preview = take.peaks.filterIndexed { index, _ -> index % 2 == 0 }
            WaveformBars(
                peaks = preview,
                height = 32.dp,
                activeColor = StudioColors.MixInk,
                modifier = Modifier.width(104.dp),
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.studio_continue_processing),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.CleanInk,
                )
                ForwardChevron()
            }
        }
    }
}
