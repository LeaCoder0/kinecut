package io.github.leacoder0.kinecut.assets

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** An audio file the browser can list: generated, on the device, or recorded in-app. */
data class AudioEntry(val id: String, val name: String, val category: String, val durationMs: Long, val uri: Uri? = null)

/** Installed store packs, favourites, and on-disk audio (synth cache, device library, recordings). */
class AssetRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("assets", Context.MODE_PRIVATE)
    private val genLock = Mutex()

    private val _installed = MutableStateFlow(
        prefs.getStringSet(KEY_INSTALLED, null) ?: Catalog.packs.filter { it.installedByDefault }.map { it.id }.toSet(),
    )
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    private val _favorites = MutableStateFlow(prefs.getStringSet(KEY_FAVORITES, emptySet())!!.toSet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    fun install(packId: String) = saveInstalled(_installed.value + packId)
    fun uninstall(packId: String) = saveInstalled(_installed.value - packId)

    fun toggleFavorite(id: String) {
        val next = _favorites.value.let { if (id in it) it - id else it + id }
        _favorites.value = next
        prefs.edit { putStringSet(KEY_FAVORITES, next) }
    }

    private fun saveInstalled(set: Set<String>) {
        _installed.value = set
        prefs.edit { putStringSet(KEY_INSTALLED, set) }
    }

    /** Items of [type] from installed packs, in catalogue order. */
    fun installedItems(type: AssetType): List<AssetItem> =
        Catalog.packsOf(type).filter { it.id in _installed.value }.flatMap { it.items }

    fun installedSounds(type: AssetType): List<AudioEntry> {
        val list = if (type == AssetType.MUSIC) Synth.music else Synth.sfx
        val ids = installedItems(type).map { it.id }.toSet()
        return list.filter { it.id in ids }.map { AudioEntry(it.id, it.name, it.category, it.durationMs) }
    }

    /** Renders a synth sound to a cached WAV on first use. */
    suspend fun soundFile(id: String): File = withContext(Dispatchers.Default) {
        genLock.withLock {
            val f = File(context.filesDir, "synth/$id.wav")
            if (!f.exists()) {
                f.parentFile!!.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(Synth.wav(Synth.render(id)))
                tmp.renameTo(f)
            }
            f
        }
    }

    /** Audio files in the device library (needs the audio read permission). */
    suspend fun deviceAudio(): List<AudioEntry> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AudioEntry>()
        val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ARTIST)
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, "${MediaStore.Audio.Media.DURATION} > 0", null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                    out += AudioEntry("file:$uri", c.getString(1) ?: "Audio", c.getString(3)?.takeUnless { it == "<unknown>" } ?: "My files", c.getLong(2), uri)
                }
            }
        }
        out
    }

    val recordingsDir: File get() = File(context.filesDir, "recordings").apply { mkdirs() }

    suspend fun recordings(probe: suspend (Uri) -> Long?): List<AudioEntry> = withContext(Dispatchers.IO) {
        recordingsDir.listFiles { f -> f.extension == "m4a" }.orEmpty().sortedByDescending { it.lastModified() }.mapNotNull { f ->
            val uri = Uri.fromFile(f)
            probe(uri)?.let { AudioEntry("rec:${f.name}", f.nameWithoutExtension.replace('_', ' '), "Recorded", it, uri) }
        }
    }

    private companion object {
        const val KEY_INSTALLED = "installed"
        const val KEY_FAVORITES = "favorites"
    }
}
