package io.github.leacoder0.kinecut.model

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mock

class EditsTest {
    private val uri: Uri = mock(Uri::class.java)
    private fun video(ms: Long, id: String) = Clip(uri, ClipType.VIDEO, ms, id = id)
    private val base = Project(clips = listOf(video(4_000, "a"), video(6_000, "b")))

    @Test fun durationAndStarts() {
        assertEquals(10_000, base.durationMs)
        assertEquals(listOf(0L, 4_000L), base.clipStarts())
        assertEquals(1, base.indexAt(4_000))
        assertEquals(1, base.indexAt(99_000))
    }

    @Test fun splitCutsTheClipUnderThePlayhead() {
        val p = Edits.split(base, 7_000)
        assertEquals(listOf(4_000L, 3_000L, 3_000L), p.clips.map { it.durationMs })
        assertEquals(3_000, p.clips[2].trimStartMs)
        assertEquals(10_000, p.durationMs)
    }

    @Test fun splitRespectsTrimOffset() {
        val trimmed = Edits.trim(base, "b", 1_000, 5_000)
        val p = Edits.split(trimmed, 5_000) // 1 s into clip b
        assertEquals(1_000L to 2_000L, p.clips[1].trimStartMs to p.clips[1].trimEndMs)
        assertEquals(2_000L to 5_000L, p.clips[2].trimStartMs to p.clips[2].trimEndMs)
    }

    @Test fun splitNearEdgeIsNoOp() {
        assertSame(base, Edits.split(base, 4_100))
    }

    @Test fun trimClampsToMinimumLength() {
        val c = Edits.trim(base, "a", 3_900, 3_950).clips[0]
        assertEquals(MIN_CLIP_MS, c.durationMs)
    }

    @Test fun moveReorders() {
        assertEquals(listOf("b", "a"), Edits.move(base, "a", 1).clips.map { it.id })
        assertSame(base, Edits.move(base, "a", -1))
    }

    @Test fun duplicateInsertsCopyAfterOriginal() {
        val p = Edits.duplicate(base, "a")
        assertEquals(listOf("a", "?", "b"), p.clips.map { if (it.id in setOf("a", "b")) it.id else "?" })
        assertEquals(14_000, p.durationMs)
    }

    @Test fun removingClipsClampsAndDropsLayersAndAudio() {
        val p = base.copy(
            layers = listOf(TextLayer("x", 2_000, 8_000, id = "t1"), StickerLayer("s", 9_000, 10_000, id = "t2")),
            audio = listOf(AudioTrack(uri, "sfx", AudioKind.SFX, 1_000, startMs = 8_000, id = "a1")),
        )
        val after = Edits.remove(p, "b")
        assertEquals(listOf("t1"), after.layers.map { it.id })
        assertEquals(4_000, after.layers[0].endMs)
        assertEquals(emptyList<AudioTrack>(), after.audio)
    }

    @Test fun retimeVideoLayerStartTrimsSource() {
        val l = MediaLayer(uri, ClipType.VIDEO, sourceDurationMs = 5_000, startMs = 1_000, endMs = 6_000, id = "m")
        val p = Edits.retimeLayer(base.copy(layers = listOf(l)), "m", 2_000, 6_000)
        val m = p.layer("m") as MediaLayer
        assertEquals(Triple(2_000L, 6_000L, 1_000L), Triple(m.startMs, m.endMs, m.trimStartMs))
        // Can't extend past the source end: 5 s source from trim 1 s leaves 4 s.
        val longer = Edits.retimeLayer(p, "m", 2_000, 9_500).layer("m") as MediaLayer
        assertEquals(6_000, longer.endMs)
    }

    @Test fun reorderAndDuplicateLayers() {
        val p = base.copy(layers = listOf(TextLayer("a", 0, 1_000, id = "1"), TextLayer("b", 0, 1_000, id = "2")))
        assertEquals(listOf("2", "1"), Edits.reorderLayer(p, "1", 1).layers.map { it.id })
        assertEquals(3, Edits.duplicateLayer(p, "1").layers.size)
    }

    @Test fun audioEndsAtTimelineEnd() {
        val music = AudioTrack(uri, "m", AudioKind.MUSIC, 3_000, loop = true)
        assertEquals(10_000, music.endMs(10_000))
        val sfx = AudioTrack(uri, "s", AudioKind.SFX, 3_000, startMs = 8_500)
        assertEquals(10_000, sfx.endMs(10_000))
        val p = Edits.addAudio(base, sfx.copy(id = "s"))
        assertEquals(1_000L, Edits.retimeAudio(p, "s", 5_000, 6_000).track("s")!!.lengthMs)
    }
}
