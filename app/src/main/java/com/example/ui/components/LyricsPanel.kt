package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import kotlinx.coroutines.delay

private val FONT_SIZES_SP = listOf(16, 20, 25, 30)
private val LINE_HEIGHTS_SP = listOf(28, 34, 42, 50)

/**
 * Scrollable Lyrics Teleprompter panel for singers:
 * - One-tap clipboard paste & edit before recording.
 * - Stays visible and freely scrollable during live recording & pre-roll countdown.
 * - Adjustable font size, expand/collapse height, and smooth optional auto-scroll.
 */
@Composable
fun LyricsTeleprompterCard(
    lyrics: String,
    onLyricsChange: (String) -> Unit,
    isRecording: Boolean,
    fontScaleIndex: Int,
    onFontScaleChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var editing by remember { mutableStateOf(lyrics.isBlank()) }
    var expanded by remember { mutableStateOf(false) }
    var autoScroll by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    // Automatically switch to clean read-only teleprompter while recording starts.
    LaunchedEffect(isRecording) {
        if (isRecording && lyrics.isNotBlank()) {
            editing = false
        }
    }

    // Gentle auto-scroll during recording when toggled on.
    LaunchedEffect(autoScroll, isRecording, editing) {
        if (!autoScroll || editing || !isRecording) return@LaunchedEffect
        while (autoScroll && isRecording && !editing) {
            if (scrollState.value < scrollState.maxValue) {
                scrollState.scrollTo(scrollState.value + 1)
            }
            delay(55L)
        }
    }

    val safeScale = fontScaleIndex.coerceIn(0, FONT_SIZES_SP.lastIndex)
    val textSp = FONT_SIZES_SP[safeScale].sp
    val lineSp = LINE_HEIGHTS_SP[safeScale].sp
    val viewerHeight = if (expanded) 340.dp else 196.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(StudioRadius.Card))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = if (isRecording) StudioColors.CleanInk.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(StudioRadius.Card),
            )
            .padding(14.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lyrics,
                contentDescription = null,
                tint = StudioColors.CleanInk,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.lyrics_heading),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )

            // Expand / collapse height
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("lyrics_expand_button"),
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                    contentDescription = stringResource(if (expanded) R.string.lyrics_collapse else R.string.lyrics_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Toggle Edit / View
            if (!isRecording) {
                IconButton(
                    onClick = { editing = !editing },
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("lyrics_toggle_edit_button"),
                ) {
                    Icon(
                        imageVector = if (editing) Icons.Rounded.Visibility else Icons.Rounded.Edit,
                        contentDescription = stringResource(if (editing) R.string.lyrics_done_edit else R.string.lyrics_edit),
                        tint = StudioColors.MixInk,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Quick controls toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (editing && !isRecording) {
                SmallChipButton(
                    label = stringResource(R.string.lyrics_paste),
                    icon = Icons.Rounded.ContentPaste,
                    active = false,
                    onClick = {
                        val pasted = clipboard.getText()?.text
                        if (!pasted.isNullOrBlank()) {
                            onLyricsChange(pasted)
                            editing = false
                        }
                    },
                    modifier = Modifier.testTag("lyrics_paste_button"),
                )
                if (lyrics.isNotBlank()) {
                    SmallChipButton(
                        label = stringResource(R.string.lyrics_clear),
                        icon = Icons.Rounded.DeleteOutline,
                        active = false,
                        onClick = { onLyricsChange("") },
                        modifier = Modifier.testTag("lyrics_clear_button"),
                    )
                }
            } else {
                SmallChipButton(
                    label = stringResource(R.string.lyrics_autoscroll),
                    icon = if (autoScroll) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    active = autoScroll,
                    onClick = { autoScroll = !autoScroll },
                    modifier = Modifier.testTag("lyrics_autoscroll_button"),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Font size stepper
            IconButton(
                onClick = { onFontScaleChange((safeScale - 1).coerceAtLeast(0)) },
                enabled = safeScale > 0,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("lyrics_font_dec_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.lyrics_font_smaller),
                    tint = if (safeScale > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { onFontScaleChange((safeScale + 1).coerceAtMost(FONT_SIZES_SP.lastIndex)) },
                enabled = safeScale < FONT_SIZES_SP.lastIndex,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("lyrics_font_inc_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.lyrics_font_larger),
                    tint = if (safeScale < FONT_SIZES_SP.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (editing && !isRecording) {
            OutlinedTextField(
                value = lyrics,
                onValueChange = onLyricsChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.lyrics_placeholder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = textSp,
                    lineHeight = lineSp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = StudioColors.CleanInk,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedContainerColor = StudioColors.Muted,
                    unfocusedContainerColor = StudioColors.Muted,
                    cursorColor = StudioColors.CleanInk,
                ),
                shape = RoundedCornerShape(StudioRadius.Control),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(viewerHeight)
                    .testTag("lyrics_input"),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(viewerHeight)
                    .clip(RoundedCornerShape(StudioRadius.Control))
                    .background(StudioColors.Muted)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("lyrics_viewer"),
            ) {
                if (lyrics.isBlank()) {
                    Text(
                        text = stringResource(R.string.lyrics_empty_view),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = lyrics,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = textSp,
                            lineHeight = lineSp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallChipButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (active) StudioColors.Clean else MaterialTheme.colorScheme.secondary
    val fg = if (active) StudioColors.PrimaryForeground else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(StudioRadius.Control))
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}
