package io.github.leacoder0.kinecut.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.leacoder0.kinecut.assets.AssetType
import io.github.leacoder0.kinecut.assets.AudioEntry
import io.github.leacoder0.kinecut.model.AudioKind
import kotlinx.coroutines.launch

private enum class AudioSection(val label: String, val icon: ImageVector) {
    MUSIC("Music", Icons.Default.MusicNote),
    SFX("SFX", Icons.Default.GraphicEq),
    FILES("My files", Icons.Default.Folder),
    RECORDED("Recorded", Icons.Default.Mic),
}

private const val FAVORITES = "★ Favorites"
private const val ALL = "All"

/** Audio browser: sections on the left, category chips, a two-column track grid. */
@OptIn(UnstableApi::class)
@Composable
fun AudioBrowser(vm: EditorViewModel, onStore: (AssetType) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Read so installing a pack in the store refreshes the lists.
    val installed by vm.assets.installed.collectAsState()
    val favorites by vm.assets.favorites.collectAsState()
    val recVersion by vm.recordingsVersion.collectAsState()
    var section by remember { mutableStateOf(AudioSection.MUSIC) }
    var chip by remember(section) { mutableStateOf(ALL) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<AudioEntry>?>(null) }
    var recordings by remember { mutableStateOf<List<AudioEntry>>(emptyList()) }
    var playing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf<String?>(null) }

    val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var hasAudioPermission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED) }
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasAudioPermission = it }
    val browse = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        scope.launch {
            val d = vm.probe.durationMs(uri) ?: return@launch
            vm.addAudio(AudioEntry("file:$uri", vm.probe.displayName(uri), "My files", d, uri), AudioKind.FILE)
        }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { onClose(); vm.startRecording() } else vm.message.value = "Microphone permission is needed to record"
    }

    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) playing = null }
        }
        player.addListener(l)
        onDispose { player.release() }
    }
    LaunchedEffect(section, hasAudioPermission) {
        if (section == AudioSection.FILES && hasAudioPermission && files == null) files = vm.assets.deviceAudio()
    }
    LaunchedEffect(section, recVersion) {
        if (section == AudioSection.RECORDED) recordings = vm.assets.recordings { vm.probe.durationMs(it) }
    }

    val source: List<AudioEntry> = when (section) {
        AudioSection.MUSIC -> installed.let { vm.assets.installedSounds(AssetType.MUSIC) }
        AudioSection.SFX -> installed.let { vm.assets.installedSounds(AssetType.SFX) }
        AudioSection.FILES -> files.orEmpty()
        AudioSection.RECORDED -> recordings
    }
    val chips = listOf(ALL, FAVORITES) + source.map { it.category }.distinct()
    val shown = source
        .filter { chip == ALL || (chip == FAVORITES && it.id in favorites) || it.category == chip }
        .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    val kind = when (section) {
        AudioSection.MUSIC -> AudioKind.MUSIC
        AudioSection.SFX -> AudioKind.SFX
        AudioSection.FILES -> AudioKind.FILE
        AudioSection.RECORDED -> AudioKind.VOICE
    }

    fun togglePreview(e: AudioEntry) {
        if (playing == e.id) { player.stop(); playing = null; return }
        scope.launch {
            loading = e.id
            val uri = vm.audioUri(e)
            loading = null
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
            playing = e.id
        }
    }

    Column(modifier.background(Color(0xFF121214))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.MusicNote, null, Modifier.padding(8.dp))
            Text("Audio", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (searching) {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search") }, modifier = Modifier.width(220.dp).height(52.dp))
            }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Default.Search, "Search") }
            IconButton(onClick = { onStore(if (section == AudioSection.SFX) AssetType.SFX else AssetType.MUSIC) }) { Icon(Icons.Default.Storefront, "Store") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
        }
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(150.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                AudioSection.entries.forEach { s ->
                    val sel = s == section
                    Row(
                        Modifier.fillMaxWidth().clickable { section = s }.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(s.icon, null, tint = if (sel) Color.White else Color.Gray)
                        Text("  ${s.label}", color = if (sel) Color.White else Color.Gray, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                when {
                    section == AudioSection.FILES && !hasAudioPermission -> CenterNote("Allow access to show the audio on this device.") {
                        Button(onClick = { askAudio.launch(audioPermission) }) { Text("Allow access") }
                        OutlinedButton(onClick = { browse.launch(arrayOf("audio/*")) }) { Text("Browse files…") }
                    }
                    else -> {
                        if (section == AudioSection.RECORDED) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { onClose(); vm.startRecording() }
                                    else askMic.launch(Manifest.permission.RECORD_AUDIO)
                                }) {
                                    Icon(Icons.Default.Mic, null)
                                    Text("  Record voice-over from playhead")
                                }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chips.forEach { c -> FilterChip(selected = c == chip, onClick = { chip = c }, label = { Text(c) }) }
                            if (section == AudioSection.FILES) FilterChip(selected = false, onClick = { browse.launch(arrayOf("audio/*")) }, label = { Text("Browse…") })
                        }
                        if (shown.isEmpty()) {
                            CenterNote(
                                when {
                                    section == AudioSection.RECORDED -> "No recordings yet."
                                    chip == FAVORITES -> "Tap ☆ on a track to add it to favourites."
                                    section == AudioSection.FILES && files == null -> "Loading…"
                                    else -> "Nothing here. Get more in the Store."
                                },
                            ) {}
                        }
                        LazyVerticalGrid(GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(shown, key = { it.id }) { e ->
                                TrackRow(
                                    e, favorite = e.id in favorites, playing = playing == e.id, loading = loading == e.id,
                                    onFavorite = { vm.assets.toggleFavorite(e.id) },
                                    onPreview = { togglePreview(e) },
                                    onAdd = { player.stop(); vm.addAudio(e, kind) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterNote(text: String, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = Color.Gray)
        actions()
    }
}

@Composable
private fun TrackRow(e: AudioEntry, favorite: Boolean, playing: Boolean, loading: Boolean, onFavorite: () -> Unit, onPreview: () -> Unit, onAdd: () -> Unit) {
    val hue = (e.category.hashCode() and 0xFFFFFF).toFloat() / 0xFFFFFF * 360f
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onPreview).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(listOf(Color.hsv(hue, 0.6f, 0.9f), Color.hsv((hue + 60) % 360, 0.8f, 0.4f)))),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                else -> Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, if (playing) "Stop" else "Preview", tint = Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text("${formatDuration(e.durationMs)} · ${e.category}", color = Color.Gray, fontSize = 12.sp, maxLines = 1)
        }
        IconButton(onClick = onFavorite) { Icon(if (favorite) Icons.Default.Star else Icons.Default.StarBorder, "Favorite", tint = if (favorite) SelectionYellow else Color.Gray) }
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, "Add", tint = Color.White, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFF3B30)).padding(2.dp)) }
        Spacer(Modifier.width(2.dp))
    }
}
