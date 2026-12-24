package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PanelOption(val label: String, val icon: ImageVector, val enabled: Boolean = true, val onClick: () -> Unit)

/** Shown in place of the media wheel while something is selected: a title, an optional slider, an option grid. */
@Composable
fun OptionPanel(
    title: String,
    subtitle: String,
    options: List<PanelOption>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    slider: SliderSpec? = null,
) {
    Column(modifier.background(Color(0xFF1C1C1E)).padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Check, "Done", tint = Color.Black, modifier = Modifier.clip(RoundedCornerShape(50)).background(SelectionYellow).padding(4.dp))
            }
        }
        slider?.let { SliderRow(it) }
        LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options, key = { it.label }) { o ->
                val tint = if (o.enabled) Color.White else Color.DarkGray
                Column(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2A2A2E))
                        .clickable(enabled = o.enabled, onClick = o.onClick)
                        .aspectRatio(1.7f)
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(o.icon, null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(o.label, color = tint, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
        }
    }
}

/** A labelled slider that commits on release, so a drag is one undo step. */
data class SliderSpec(val label: String, val value: Float, val range: ClosedFloatingPointRange<Float>, val format: (Float) -> String, val onCommit: (Float) -> Unit)

@Composable
private fun SliderRow(spec: SliderSpec) {
    var v by remember(spec.value) { mutableFloatStateOf(spec.value) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Column {
            Text("${spec.label}  ${spec.format(v)}", style = MaterialTheme.typography.labelMedium)
            Slider(v, { v = it }, onValueChangeFinished = { spec.onCommit(v) }, valueRange = spec.range)
        }
    }
}
