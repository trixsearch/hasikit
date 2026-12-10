package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trixsearch.hasikit.player.EqualizerController
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.player.TrackInfo
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.Haptics

/**
 * v1.1.8 (issue #17 — VLC parity). VLC merged its separate Subtitle and Audio
 * buttons into ONE; Hasikit follows: a single top-bar button opens this sheet
 * with an Audio section and a Subtitles section. The old two dropdowns are gone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSubtitlesSheet(
    player: HasikitPlayer,
    audioTracks: List<TrackInfo>,
    subtitleTracks: List<TrackInfo>,
    onPickLocalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1A1A2E)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {

            // ── AUDIO section ──────────────────────────────────────────────
            item {
                SheetHeader(Icons.Default.Audiotrack, "Audio")
            }
            item {
                ListItem(
                    headlineContent = { Text("Original Audio", fontWeight = FontWeight.Medium, color = Color.White) },
                    supportingContent = { Text("Restore full volume and the default track", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp) },
                    leadingContent = { Icon(Icons.Default.Audiotrack, null, tint = Color.White) },
                    modifier = Modifier.clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        player.setVolume(100); onDismiss()
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Mute Audio", color = Color.White) },
                    leadingContent = { Icon(Icons.Default.VolumeOff, null, tint = Color.White) },
                    modifier = Modifier.clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        player.muteAudio(); onDismiss()
                    }
                )
            }
            items(audioTracks, key = { "a_${it.groupIndex}_${it.trackIndex}" }) { track ->
                ListItem(
                    headlineContent = {
                        Text(
                            track.label,
                            fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (track.isSelected) MaterialTheme.colorScheme.primary else Color.White
                        )
                    },
                    trailingContent = { if (track.isSelected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        player.selectAudioTrack(track.groupIndex, track.trackIndex)
                    }
                )
            }

            // ── SUBTITLES section ──────────────────────────────────────────
            item {
                SheetHeader(Icons.Default.ClosedCaption, "Subtitles")
            }
            item {
                ListItem(
                    headlineContent = { Text("Off", color = Color.White) },
                    leadingContent = { Icon(Icons.Default.ClosedCaption, null, tint = Color.White) },
                    modifier = Modifier.clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        player.selectSubtitleTrack(null); onDismiss()
                    }
                )
            }
            items(subtitleTracks, key = { "s_${it.groupIndex}_${it.trackIndex}" }) { track ->
                ListItem(
                    headlineContent = {
                        Text(
                            track.label,
                            fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (track.isSelected) MaterialTheme.colorScheme.primary else Color.White
                        )
                    },
                    trailingContent = { if (track.isSelected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable {
                        Haptics.tap()
                        player.selectSubtitleTrack(track.groupIndex)
                    }
                )
            }
            // v1.1.6 (issue #12) feature kept: pick any local subtitle file
            item {
                ListItem(
                    headlineContent = { Text("Load Local Subtitle", color = Color.White) },
                    supportingContent = { Text("SRT / SSA / VTT — any subtitle file on the device", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp) },
                    leadingContent = { Icon(Icons.Default.FolderOpen, null, tint = Color.White) },
                    modifier = Modifier.clickable {
                        Haptics.tap()
                        onPickLocalSubtitle()
                    }
                )
            }
        }
    }
}

@Composable
private fun SheetHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/**
 * v1.1.8 (issue #17 — VLC parity): "Jump to time" — VLC's exact feature. Accepts
 * mm:ss or hh:mm:ss (or a bare seconds count) and seeks there.
 */
@Composable
fun JumpToTimeDialog(
    currentMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Schedule, null) },
        title = { Text("Jump to time") },
        text = {
            Column {
                Text(
                    "Enter mm:ss or hh:mm:ss — currently at ${Formatters.formatTime(currentMs)} of ${Formatters.formatTime(durationMs)}.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { text -> value = text.filter { it.isDigit() || it == ':' } },
                    placeholder = { Text("e.g. 12:34") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val target = parseTimecode(value)
                    if (target != null && durationMs > 0 && target < durationMs) {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        onSeek(target)
                    }
                    onDismiss()
                },
                enabled = value.isNotBlank()
            ) { Text("Jump") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** "12:34:56" / "12:34" / "90" → millis; null when unparseable. */
internal fun parseTimecode(raw: String): Long? {
    val clean = raw.trim().trimStart(':')
    if (clean.isEmpty()) return null
    val parts = clean.split(':').map { it.toIntOrNull() ?: return null }
    val seconds = when (parts.size) {
        1 -> parts[0]
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> return null
    }
    return seconds * 1000L
}

/**
 * v1.1.8 (issue #17 — VLC parity): VLC's Equalizer — presets + per-band sliders,
 * attached to ExoPlayer's audio session (see [EqualizerController]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    controller: EqualizerController,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember { mutableStateOf(controller.selectedPreset) }
    // Present the device's real band range once; sliders stay stable afterwards.
    val range = remember { controller.bandLevelRange() }
    val minDb = range.first.toFloat()
    val maxDb = range.second.toFloat()

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1A1A2E)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Equalizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.height(12.dp))

            // Presets as chips (VLC shows the same preset list)
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                controller.presets.take(3).forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset.id,
                        onClick = {
                            com.trixsearch.hasikit.util.Haptics.tap()
                            selectedPreset = preset.id
                            controller.applyPreset(preset.id)
                        },
                        label = { Text(preset.label, fontSize = 12.sp) }
                    )
                }
            }
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                controller.presets.drop(3).forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset.id,
                        onClick = {
                            com.trixsearch.hasikit.util.Haptics.tap()
                            selectedPreset = preset.id
                            controller.applyPreset(preset.id)
                        },
                        label = { Text(preset.label, fontSize = 12.sp) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // Per-band sliders — the count the device actually reports
            val bandCount = controller.bandCount
            if (bandCount > 0) {
                Text("Bands — drag to shape the sound (Custom)", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
            }
            repeat(bandCount) { band ->
                var level by remember(band) { mutableStateOf(controller.customBandLevel(band)) }
                val freq = controller.bandFrequency(band)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (freq > 0) "${if (freq >= 1000) "${freq / 1000}kHz" else "${freq}Hz"}" else "Band ${band + 1}",
                            color = Color.White, fontSize = 11.sp
                        )
                        Text("${level} dB", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                    Slider(
                        value = level,
                        onValueChange = { level = it },
                        onValueChangeFinished = { controller.setCustomBandLevel(band, level) },
                        valueRange = minDb..maxDb
                    )
                }
            }
            if (bandCount == 0) {
                Text(
                    "Equalizer unavailable on this audio session.",
                    color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
