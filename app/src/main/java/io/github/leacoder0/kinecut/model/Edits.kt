package io.github.leacoder0.kinecut.model

/** Pure project transformations; every edit goes through here so it can be unit-tested. */
object Edits {

    // --- Primary track ---

    fun addClips(p: Project, clips: List<Clip>) = p.copy(clips = p.clips + clips).clampToTimeline()

    fun remove(p: Project, id: String) = p.copy(clips = p.clips.filterNot { it.id == id }).clampToTimeline()

    fun move(p: Project, id: String, delta: Int): Project {
        val from = p.clips.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in p.clips.indices) return p
        val list = p.clips.toMutableList().apply { add(to, removeAt(from)) }
        return p.copy(clips = list)
    }

    /** Inserts a copy of the clip right after it. */
    fun duplicate(p: Project, id: String): Project {
        val i = p.clips.indexOfFirst { it.id == id }
        if (i < 0) return p
        val copy = p.clips[i].copy(id = newId())
        return p.copy(clips = p.clips.toMutableList().apply { add(i + 1, copy) })
    }

    fun trim(p: Project, id: String, startMs: Long, endMs: Long): Project = updateClip(p, id) { c ->
        val s = startMs.coerceIn(0, c.sourceDurationMs - MIN_CLIP_MS)
        val e = endMs.coerceIn(s + MIN_CLIP_MS, c.sourceDurationMs)
        c.copy(trimStartMs = s, trimEndMs = e)
    }.clampToTimeline()

    fun setVolume(p: Project, id: String, volume: Float) = updateClip(p, id) { it.copy(volume = volume.coerceIn(0f, 2f)) }

    fun setFilter(p: Project, id: String, filter: String?) = updateClip(p, id) { it.copy(filter = filter) }

    /** Splits the clip under [timeMs] into two; no-op if either half would be shorter than [MIN_CLIP_MS]. */
    fun split(p: Project, timeMs: Long): Project {
        if (p.clips.isEmpty()) return p
        val i = p.indexAt(timeMs)
        val c = p.clips[i]
        val cut = c.trimStartMs + (timeMs - p.clipStarts()[i])
        if (cut - c.trimStartMs < MIN_CLIP_MS || c.trimEndMs - cut < MIN_CLIP_MS) return p
        val first = c.copy(trimEndMs = cut)
        val second = c.copy(trimStartMs = cut, id = newId())
        val list = p.clips.toMutableList().apply { set(i, first); add(i + 1, second) }
        return p.copy(clips = list)
    }

    // --- Layers ---

    fun upsertLayer(p: Project, layer: Layer): Project {
        val exists = p.layers.any { it.id == layer.id }
        val layers = if (exists) p.layers.map { if (it.id == layer.id) layer else it } else p.layers + layer
        return p.copy(layers = layers).clampToTimeline()
    }

    fun removeLayer(p: Project, id: String) = p.copy(layers = p.layers.filterNot { it.id == id })

    fun duplicateLayer(p: Project, id: String): Project {
        val l = p.layer(id) ?: return p
        val copy = when (l) {
            is TextLayer -> l.copy(id = newId())
            is StickerLayer -> l.copy(id = newId(), transform = l.transform.nudged())
            is MediaLayer -> l.copy(id = newId(), transform = l.transform.nudged())
            is DrawingLayer -> l.copy(id = newId())
            is EffectLayer -> l.copy(id = newId())
        }
        return p.copy(layers = p.layers + copy)
    }

    /** Moves a layer one step up (+1) or down (-1) in z-order. */
    fun reorderLayer(p: Project, id: String, delta: Int): Project {
        val from = p.layers.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in p.layers.indices) return p
        return p.copy(layers = p.layers.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun setTransform(p: Project, id: String, t: Transform): Project {
        val clamped = t.copy(x = t.x.coerceIn(-1.5f, 1.5f), y = t.y.coerceIn(-1.5f, 1.5f), scale = t.scale.coerceIn(0.05f, 8f))
        return p.copy(layers = p.layers.map { l ->
            if (l.id != id) l
            else when (l) {
                is TextLayer -> l.copy(transform = clamped)
                is StickerLayer -> l.copy(transform = clamped)
                is MediaLayer -> l.copy(transform = clamped)
                is DrawingLayer, is EffectLayer -> l
            }
        })
    }

    /**
     * Changes a layer's time range. For a video [MediaLayer] moving the start edge also moves the
     * source position (it trims), and the end can't pass the end of the source.
     */
    fun retimeLayer(p: Project, id: String, startMs: Long, endMs: Long): Project {
        val l = p.layer(id) ?: return p
        val total = p.durationMs
        var s = startMs.coerceIn(0, (total - MIN_CLIP_MS).coerceAtLeast(0))
        var e = endMs.coerceIn(s + MIN_CLIP_MS, total.coerceAtLeast(s + MIN_CLIP_MS))
        val updated: Layer = when (l) {
            is MediaLayer -> if (l.type == ClipType.VIDEO) {
                val trim = (l.trimStartMs + (s - l.startMs)).coerceAtLeast(0)
                s = l.startMs + (trim - l.trimStartMs)
                e = e.coerceAtMost(s + (l.sourceDurationMs - trim))
                l.copy(startMs = s, endMs = e, trimStartMs = trim)
            } else l.copy(startMs = s, endMs = e)
            is TextLayer -> l.copy(startMs = s, endMs = e)
            is StickerLayer -> l.copy(startMs = s, endMs = e)
            is DrawingLayer -> l.copy(startMs = s, endMs = e)
            is EffectLayer -> l.copy(startMs = s, endMs = e)
        }
        return p.copy(layers = p.layers.map { if (it.id == id) updated else it })
    }

    // --- Audio ---

    fun addAudio(p: Project, t: AudioTrack) = p.copy(audio = p.audio + t).clampToTimeline()

    fun updateAudio(p: Project, id: String, f: (AudioTrack) -> AudioTrack) =
        p.copy(audio = p.audio.map { if (it.id == id) f(it) else it }).clampToTimeline()

    fun removeAudio(p: Project, id: String) = p.copy(audio = p.audio.filterNot { it.id == id })

    /** Moves a track's start (keeping its length) or changes its length via the end edge. */
    fun retimeAudio(p: Project, id: String, startMs: Long, endMs: Long) = updateAudio(p, id) { t ->
        val s = startMs.coerceIn(0, (p.durationMs - MIN_CLIP_MS).coerceAtLeast(0))
        val len = (endMs - s).coerceIn(MIN_CLIP_MS, t.sourceDurationMs)
        t.copy(startMs = s, lengthMs = if (t.loop) null else len)
    }

    // --- Helpers ---

    private fun updateClip(p: Project, id: String, f: (Clip) -> Clip) =
        p.copy(clips = p.clips.map { if (it.id == id) f(it) else it })

    private fun Transform.nudged() = copy(x = x + 0.08f, y = y - 0.08f)

    /** Keeps layers and audio inside the (possibly shrunk) timeline; drops ones that fall off the end. */
    private fun Project.clampToTimeline(): Project {
        val total = durationMs
        val keptLayers = layers.mapNotNull { l ->
            val s = l.startMs.coerceAtLeast(0)
            val e = l.endMs.coerceAtMost(total)
            if (e - s < MIN_CLIP_MS) null else l.withRange(s, e)
        }
        val keptAudio = audio.filter { it.startMs + MIN_CLIP_MS <= total }
        return copy(layers = keptLayers, audio = keptAudio)
    }

    private fun Layer.withRange(s: Long, e: Long): Layer = when (this) {
        is TextLayer -> copy(startMs = s, endMs = e)
        is StickerLayer -> copy(startMs = s, endMs = e)
        is MediaLayer -> copy(startMs = s, endMs = e)
        is DrawingLayer -> copy(startMs = s, endMs = e)
        is EffectLayer -> copy(startMs = s, endMs = e)
    }
}
