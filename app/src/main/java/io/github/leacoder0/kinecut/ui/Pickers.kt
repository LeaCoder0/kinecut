package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leacoder0.kinecut.assets.AssetType
import io.github.leacoder0.kinecut.assets.Catalog
import io.github.leacoder0.kinecut.assets.FilterKind
import io.github.leacoder0.kinecut.assets.StickerArt

/** Title row for pane pickers: close on the left, store shortcut on the right. */
@Composable
fun PaneHeader(title: String, onClose: () -> Unit, onStore: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        onStore?.let { IconButton(onClick = it) { Icon(Icons.Default.Storefront, "Store") } }
    }
}

@Composable
fun StickerThumb(id: String, modifier: Modifier = Modifier) {
    val bmp = remember(id) { StickerArt.render(id, 160, 90).asImageBitmap() }
    Image(bmp, null, modifier)
}

@Composable
fun StickerPicker(installedPacks: Set<String>, onPick: (String) -> Unit, onClose: () -> Unit, onStore: () -> Unit, modifier: Modifier = Modifier) {
    val packs = Catalog.packsOf(AssetType.STICKER).filter { it.id in installedPacks }
    var current by remember { mutableStateOf(packs.firstOrNull()?.id) }
    Column(modifier.background(PaneBg).padding(6.dp)) {
        PaneHeader("Sticker", onClose, onStore)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            packs.forEach { p -> FilterChip(selected = p.id == current, onClick = { current = p.id }, label = { Text(p.name) }) }
        }
        val items = packs.firstOrNull { it.id == current }?.items.orEmpty()
        LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.fillMaxSize().padding(top = 4.dp)) {
            items(items, key = { it.id }) { item ->
                Box(Modifier.padding(4.dp).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Tile).clickable { onPick(item.id) }.padding(6.dp)) {
                    StickerThumb(item.id, Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Effect layers (lens + filters) or a clip's colour filter ([forClip]: includes "None"). */
@Composable
fun EffectPicker(
    installedPacks: Set<String>,
    forClip: Boolean,
    current: String?,
    onPick: (FilterKind?) -> Unit,
    onClose: () -> Unit,
    onStore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val types = if (forClip) listOf(AssetType.FILTER) else listOf(AssetType.EFFECT, AssetType.FILTER)
    val kinds = types.flatMap { Catalog.packsOf(it) }.filter { it.id in installedPacks }.flatMap { it.items }.mapNotNull { FilterKind.of(it.id) }
    Column(modifier.background(PaneBg).padding(6.dp)) {
        PaneHeader(if (forClip) "Clip filter" else "Effect", onClose, onStore)
        LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxSize()) {
            if (forClip) item { EffectTile(null, current == null) { onPick(null) } }
            items(kinds, key = { it.id }) { k -> EffectTile(k, current == k.id) { onPick(k) } }
        }
    }
}

@Composable
private fun EffectTile(kind: FilterKind?, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.padding(4.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        FilterSwatch(
            kind,
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.3f)
                .clip(RoundedCornerShape(8.dp))
                .border(if (selected) 2.dp else 0.dp, if (selected) SelectionYellow else Color.Transparent, RoundedCornerShape(8.dp)),
        )
        Text(kind?.label ?: "None", fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A tiny sample scene drawn through a CPU approximation of the filter, for picker thumbnails. */
@Composable
fun FilterSwatch(kind: FilterKind?, modifier: Modifier) {
    val matrix = kind?.let(::approxMatrix)
    Canvas(modifier) {
        val filter = matrix?.let { ColorFilter.colorMatrix(it) }
        drawRect(Brush.verticalGradient(listOf(Color(0xFFFF8A65), Color(0xFFFFD54F), Color(0xFF4FC3F7))), colorFilter = filter)
        drawCircle(Color(0xFFFFF59D), size.minDimension * 0.16f, Offset(size.width * 0.7f, size.height * 0.35f), colorFilter = filter)
        drawRect(Color(0xFF2E7D32), Offset(0f, size.height * 0.7f), size.copy(height = size.height * 0.3f), colorFilter = filter)
        when (kind) {
            FilterKind.BLUR -> drawRect(Color.White.copy(alpha = 0.35f))
            FilterKind.VIGNETTE -> drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black), radius = size.maxDimension * 0.6f))
            FilterKind.PIXELATE -> pixelGrid()
            FilterKind.GLITCH -> repeat(4) { i -> drawRect(listOf(Color.Magenta, Color.Cyan)[i % 2].copy(alpha = 0.5f), Offset(size.width * 0.1f * i, size.height * (0.2f + 0.18f * i)), size.copy(height = size.height * 0.05f)) }
            FilterKind.GRAIN -> repeat(120) { i -> drawCircle(Color.White.copy(alpha = 0.4f), 1.2f, Offset((i * 37 % 100) / 100f * size.width, (i * 61 % 100) / 100f * size.height)) }
            FilterKind.SCANLINES -> { var y = 0f; while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.3f), Offset(0f, y), size.copy(height = 2f)); y += 5f } }
            FilterKind.MIRROR -> drawLine(Color.White, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 2f)
            else -> Unit
        }
    }
}

private fun DrawScope.pixelGrid() {
    val step = size.minDimension / 6
    var x = 0f
    while (x < size.width) { drawLine(Color.Black.copy(alpha = 0.25f), Offset(x, 0f), Offset(x, size.height)); x += step }
    var y = 0f
    while (y < size.height) { drawLine(Color.Black.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y)); y += step }
}

private fun approxMatrix(k: FilterKind): ColorMatrix? = when (k) {
    FilterKind.MONO, FilterKind.NOIR -> ColorMatrix().apply { setToSaturation(0f) }
    FilterKind.SEPIA -> ColorMatrix(floatArrayOf(0.39f, 0.77f, 0.19f, 0f, 20f, 0.35f, 0.69f, 0.17f, 0f, 12f, 0.27f, 0.53f, 0.13f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
    FilterKind.WARM -> ColorMatrix().apply { setToScale(1.12f, 1f, 0.84f, 1f) }
    FilterKind.COOL -> ColorMatrix().apply { setToScale(0.86f, 1f, 1.16f, 1f) }
    FilterKind.VINTAGE -> ColorMatrix().apply { setToSaturation(0.6f); timesAssign(ColorMatrix().apply { setToScale(1.08f, 0.98f, 0.8f, 1f) }) }
    FilterKind.VIVID -> ColorMatrix().apply { setToSaturation(1.7f) }
    FilterKind.FADE -> ColorMatrix(floatArrayOf(0.72f, 0f, 0f, 0f, 50f, 0f, 0.72f, 0f, 0f, 48f, 0f, 0f, 0.72f, 0f, 56f, 0f, 0f, 0f, 1f, 0f))
    FilterKind.CYBER -> ColorMatrix(floatArrayOf(0.8f, 0.2f, 0.3f, 0f, 0f, 0f, 0.4f, 0.3f, 0f, 30f, 0.3f, 0.3f, 0.8f, 0f, 30f, 0f, 0f, 0f, 1f, 0f))
    FilterKind.INVERT -> ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
    else -> null
}

val BrushColors = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF1744, 0xFFFFEA00, 0xFF00E676, 0xFF2979FF, 0xFFD500F9, 0xFFFF9100).map { it.toInt() }

/** Brush controls shown in the control pane while drawing on the preview. */
@Composable
fun HandwritingControls(
    color: Int,
    width: Float,
    canUndo: Boolean,
    onColor: (Int) -> Unit,
    onWidth: (Float) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(PaneBg).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel") }
            Text("Handwriting", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo stroke") }
            IconButton(onClick = onClear, enabled = canUndo) { Icon(Icons.Default.DeleteSweep, "Clear") }
            IconButton(onClick = onDone) {
                Icon(Icons.Default.Check, "Done", tint = Color.Black, modifier = Modifier.clip(CircleShape).background(SelectionYellow).padding(4.dp))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrushColors.forEach { c ->
                Box(
                    Modifier.size(30.dp).background(Color(c), CircleShape)
                        .border(if (c == color) 3.dp else 1.dp, if (c == color) SelectionYellow else Color.Gray, CircleShape)
                        .clickable { onColor(c) },
                )
            }
        }
        Text("Brush size", style = MaterialTheme.typography.labelMedium)
        Slider(width, onWidth, valueRange = 0.004f..0.04f)
    }
}

val PaneBg = Color(0xFF1C1C1E)
val Tile = Color(0xFF2A2A2E)

