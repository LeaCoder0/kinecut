package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.background
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.leacoder0.kinecut.model.MIN_CLIP_MS
import io.github.leacoder0.kinecut.model.TextLayer
import io.github.leacoder0.kinecut.assets.Fonts
import kotlin.math.roundToLong

private val TEXT_COLORS = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFEB3B, 0xFFFF5252, 0xFF40C4FF, 0xFF69F0AE).map { it.toInt() }

private enum class TextPreset(val label: String, val y: Float) { TOP("Top", 0.75f), CENTER("Center", 0f), BOTTOM("Bottom", -0.75f) }

@Composable
fun TextDialog(
    initial: TextLayer,
    timelineMs: Long,
    isNew: Boolean,
    fonts: List<String>,
    onMoreFonts: () -> Unit,
    onSave: (TextLayer) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var item by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Add text" else "Edit text") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(item.text, { item = item.copy(text = it) }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    (fonts + item.font).distinct().forEach { f ->
                        FilterChip(selected = item.font == f, onClick = { item = item.copy(font = f) }, label = { Text(Fonts.name(f), fontFamily = fontFamily(f)) })
                    }
                    TextButton(onClick = onMoreFonts) { Text("More…") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TEXT_COLORS.forEach { c ->
                        Box(
                            Modifier
                                .size(28.dp)
                                .background(Color(c), CircleShape)
                                .border(if (item.color == c) 3.dp else 1.dp, if (item.color == c) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                .clickable { item = item.copy(color = c) },
                        )
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    TextPreset.entries.forEachIndexed { i, pos ->
                        SegmentedButton(
                            selected = item.transform.x == 0f && item.transform.y == pos.y,
                            onClick = { item = item.copy(transform = item.transform.copy(x = 0f, y = pos.y)) },
                            shape = SegmentedButtonDefaults.itemShape(i, TextPreset.entries.size),
                        ) { Text(pos.label) }
                    }
                }
                Text("Size", style = MaterialTheme.typography.labelLarge)
                Slider(item.size, { item = item.copy(size = it) }, valueRange = 0.03f..0.2f)
                Text("Shown ${formatMs(item.startMs)} – ${formatMs(item.endMs)}", style = MaterialTheme.typography.labelLarge)
                RangeSlider(
                    value = item.startMs.toFloat()..item.endMs.toFloat(),
                    onValueChange = { r -> item = item.copy(startMs = r.start.roundToLong(), endMs = r.endInclusive.roundToLong()) },
                    valueRange = 0f..timelineMs.toFloat(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(item) }, enabled = item.text.isNotBlank() && item.endMs - item.startMs >= MIN_CLIP_MS) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun ExportDialog(state: ExportState, onCancel: () -> Unit, onOpen: (android.net.Uri) -> Unit, onShare: (android.net.Uri) -> Unit, onDismiss: () -> Unit) {
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Exporting…") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("${state.percent}%", modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        )
        is ExportState.Done -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Saved to Movies/KineCut") },
            confirmButton = {
                Row {
                    TextButton(onClick = { onShare(state.uri) }) { Text("Share") }
                    TextButton(onClick = { onOpen(state.uri) }) { Text("Play") }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
        is ExportState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Export failed") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
    }
}

