package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Undo / redo / export strip: vertical on the left in landscape, a top bar in portrait. */
@Composable
fun SideToolbar(
    vertical: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    canExport: Boolean,
    aspectLabel: String,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onAspect: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons: @Composable () -> Unit = {
        IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
        IconButton(onClick = onRedo, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onAspect) { Icon(Icons.Default.Crop, "Aspect ratio $aspectLabel") }
            Text(aspectLabel, fontSize = 10.sp, color = Color.Gray)
        }
        IconButton(onClick = onExport, enabled = canExport) {
            Icon(Icons.Default.IosShare, "Export", tint = if (canExport) MaterialTheme.colorScheme.primary else Color.Gray)
        }
    }
    if (vertical) {
        Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            buttons()
        }
    } else {
        Row(modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("KineCut", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
            buttons()
        }
    }
}
