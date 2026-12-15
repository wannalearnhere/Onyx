package com.example.data

import android.net.Uri
import com.example.model.TmdbMediaType
import com.example.model.TmdbMetadata
import com.example.model.VideoItem
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibrarySnapshotCodecTest {

    @Test
    fun `round trip persists only library facts`() {
        val original = video(
            id = 101L,
            title = "Sintel",
            displayName = "Sintel.2010.mkv"
        ).copy(
            // Decorative / user-owned state must never reach the snapshot.
            plotsummary = "A lonely dragon.",
            posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg",
            tmdb = TmdbMetadata(
                tmdbId = 45745,
                mediaType = TmdbMediaType.MOVIE,
                title = "Sintel",
                releaseYear = 2010
            ),
            lastPositionMs = 123_456L,
            watchCount = 4,
            lastPlayedTimestamp = 987_654_321L,
            explicitWatched = true,
            matchedInternalUriString = "content://media/external/video/media/999"
        )

        val encoded = LibrarySnapshotCodec.encodeItems(listOf(original))
        val decoded = LibrarySnapshotCodec.decodeItems(encoded)
        val raw = encoded.toString()

        assertEquals(1, decoded.size)
        val restored = decoded.single()
        assertEquals(original.id, restored.id)
        assertEquals(original.uri, restored.uri)
        assertEquals(original.title, restored.title)
        assertEquals(original.displayName, restored.displayName)
        assertEquals(original.durationMs, restored.durationMs)
        assertEquals(original.sizeBytes, restored.sizeBytes)
        assertEquals(original.dateAddedSec, restored.dateAddedSec)
        assertEquals(original.dateModifiedSec, restored.dateModifiedSec)
        assertEquals(original.width, restored.width)
        assertEquals(original.height, restored.height)
        assertEquals(original.frameRate, restored.frameRate, 0.001f)
        assertEquals(original.bucketId, restored.bucketId)
        assertEquals(original.bucketName, restored.bucketName)
        assertEquals(original.path, restored.path)
        assertEquals(original.mimeType, restored.mimeType)

        assertNull(restored.tmdb)
        assertNull(restored.plotsummary)
        assertNull(restored.posterUrl)
        assertNull(restored.matchedInternalUriString)
        assertNull(restored.explicitWatched)
        assertEquals(0L, restored.lastPositionMs)
        assertEquals(0, restored.watchCount)
        assertEquals(0L, restored.lastPlayedTimestamp)

        // The encoded document must not even contain the discarded values as text.
        assertFalse(raw.contains("A lonely dragon."))
        assertFalse(raw.contains("image.tmdb.org"))
        assertFalse(raw.contains("45745"))
        assertFalse(raw.contains("123456"))
        assertFalse(raw.contains("987654321"))
    }

    @Test
    fun `encode skips sample streams and external intents`() {
        val encoded = LibrarySnapshotCodec.encodeItems(
            listOf(
                video(1L),
                video(2L).copy(isSampleStream = true),
                video(3L).copy(isExternalIntent = true)
            )
        )

        assertEquals(1, encoded.length())
        assertEquals(1L, encoded.getJSONArray(0).getLong(0))
    }

    @Test
    fun `unicode and control characters survive the round trip`() {
        val title = "Amélie \"Director's Cut\" 🎬\n\t— 2001"
        val decoded = LibrarySnapshotCodec.decodeItems(
            LibrarySnapshotCodec.encodeItems(listOf(video(7L, title = title)))
        )

        assertEquals(title, decoded.single().title)
    }

    @Test
    fun `empty input encodes to an empty array`() {
        val encoded = LibrarySnapshotCodec.encodeItems(emptyList())

        assertEquals(0, encoded.length())
        assertEquals(0, LibrarySnapshotCodec.decodeItems(encoded).size)
    }

    @Test
    fun `decode rejects short rows`() {
        val truncated = JSONArray().put(JSONArray().put(42L).put("content://media/1"))

        assertThrows(SnapshotFormatException::class.java) {
            LibrarySnapshotCodec.decodeItems(truncated)
        }
    }

    @Test
    fun `decode rejects rows with the wrong field types`() {
        val row = JSONArray()
        repeat(15) { row.put("not-a-number") }

        assertThrows(SnapshotFormatException::class.java) {
            LibrarySnapshotCodec.decodeItems(JSONArray().put(row))
        }
    }

    @Test
    fun `decode rejects an empty uri`() {
        val row = videoRow(uri = "")

        assertThrows(SnapshotFormatException::class.java) {
            LibrarySnapshotCodec.decodeItems(JSONArray().put(row))
        }
    }

    @Test
    fun `large libraries round trip without loss`() {
        val items = (0 until 10_000).map { index ->
            video(
                id = index.toLong(),
                title = "Library Item $index",
                displayName = "library_item_$index.mkv"
            )
        }

        val encoded = LibrarySnapshotCodec.encodeItems(items)
        val decoded = LibrarySnapshotCodec.decodeItems(encoded)

        assertEquals(10_000, encoded.length())
        assertEquals(items, decoded)
    }

    private fun videoRow(uri: String): JSONArray = JSONArray()
        .put(1L)
        .put(uri)
        .put("clip.mp4")
        .put("Clip")
        .put(60_000L)
        .put(1024L)
        .put(100L)
        .put(200L)
        .put(1920)
        .put(1080)
        .put(60.0)
        .put("movies")
        .put("Movies")
        .put("/storage/emulated/0/Movies/clip.mp4")
        .put("video/mp4")

    companion object {
        fun video(
            id: Long,
            title: String = "Video $id",
            displayName: String = "video_$id.mp4",
            uri: String = "content://media/external/video/media/$id",
            path: String = "/storage/emulated/0/Movies/video_$id.mp4"
        ): VideoItem = VideoItem(
            id = id,
            uri = Uri.parse(uri),
            title = title,
            displayName = displayName,
            durationMs = 90_000L + id,
            sizeBytes = 1_000_000L + id,
            dateAddedSec = 1_600_000_000L + id,
            dateModifiedSec = 1_700_000_000L + id,
            width = 1920,
            height = 1080,
            frameRate = 60f,
            bucketId = "movies",
            bucketName = "Movies",
            path = path,
            mimeType = "video/x-matroska"
        )
    }
}
