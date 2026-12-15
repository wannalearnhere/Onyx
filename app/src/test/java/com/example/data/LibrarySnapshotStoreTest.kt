package com.example.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.model.VideoItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibrarySnapshotStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        runBlocking { LibrarySnapshotStore(context).invalidate() }
    }

    @After
    fun tearDown() {
        runBlocking { LibrarySnapshotStore(context).invalidate() }
    }

    @Test
    fun `save then load round trips items and header`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = listOf(video(1L), video(2L), video(3L))

        val outcome = store.save(items, partialAccess = true, vaultGeneration = 7L)
        val snapshot = store.load()

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, outcome)
        assertNotNull(snapshot)
        assertEquals(items, snapshot!!.items)
        assertTrue(snapshot.partialAccess)
        assertEquals(7L, snapshot.vaultGeneration)
        assertTrue(snapshot.appVersionCode > 0)
        assertTrue(snapshot.savedAtMs > 0L)
    }

    @Test
    fun `snapshot is gzip compressed`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = (1L..1_000L).map { video(it) }

        store.save(items)

        val file = snapshotFile()
        assertTrue(file.isFile)
        val header = file.readBytes().copyOfRange(0, 2)
        assertEquals(0x1f.toByte(), header[0])
        assertEquals(0x8b.toByte(), header[1])

        val uncompressedBytes = LibrarySnapshotCodec.encodeItems(items).toString().toByteArray().size
        assertTrue(
            "compressed snapshot (${file.length()} B) should be smaller than plain JSON ($uncompressedBytes B)",
            file.length() < uncompressedBytes
        )
    }

    @Test
    fun `identical library is not rewritten`(): Unit = runBlocking {
        var now = 1_700_000_000_000L
        val store = LibrarySnapshotStore(context, clock = { now })
        val items = (1L..20L).map { video(it) }

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        val firstBytes = snapshotFile().readBytes()

        // A rewrite would refresh savedAtMs, changing the compressed bytes.
        now += 60_000L
        assertEquals(LibrarySnapshotStore.SaveOutcome.UNCHANGED, store.save(items))
        assertArrayEquals(firstBytes, snapshotFile().readBytes())
    }

    @Test
    fun `a missing snapshot file forces a rewrite despite a matching fingerprint`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = (1L..5L).map { video(it) }

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        assertTrue(store.hasCachedFingerprint)
        assertTrue(snapshotFile().delete())

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        assertTrue(snapshotFile().isFile)
    }

    @Test
    fun `discarded snapshot clears the cached fingerprint`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = (1L..5L).map { video(it) }

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        assertTrue(store.hasCachedFingerprint)

        writeRaw(snapshotFile(), byteArrayOf(1, 2, 3))

        assertNull(store.load())
        assertFalse(store.hasCachedFingerprint)
        assertFalse(snapshotFile().exists())

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        assertTrue(snapshotFile().isFile)
    }

    @Test
    fun `failed save clears the cached fingerprint and keeps the previous snapshot`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = (1L..5L).map { video(it) }
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))

        val hooks = LibrarySnapshotStore.TestHooks()
        hooks.beforeSaveWrite = { throw IOException("simulated disk failure") }
        store.testHooks = hooks

        val changed = items.map { it.copy(title = "Changed ${it.id}") }
        assertEquals(LibrarySnapshotStore.SaveOutcome.FAILED, store.save(changed))
        assertFalse(store.hasCachedFingerprint)
        assertEquals(items, LibrarySnapshotStore(context).load()!!.items)

        store.testHooks = null
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(changed))
        assertEquals(changed, store.load()!!.items)
    }

    @Test
    fun `loading establishes the fingerprint for a fresh instance`(): Unit = runBlocking {
        val items = (1L..10L).map { video(it) }
        LibrarySnapshotStore(context).save(items)

        val relaunched = LibrarySnapshotStore(context)
        assertNotNull(relaunched.load())

        assertEquals(LibrarySnapshotStore.SaveOutcome.UNCHANGED, relaunched.save(items))
    }

    @Test
    fun `empty save keeps the previous snapshot`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        store.save(listOf(video(1L), video(2L)))

        assertEquals(LibrarySnapshotStore.SaveOutcome.EMPTY, store.save(emptyList()))
        assertEquals(2, store.load()!!.items.size)
    }

    @Test
    fun `vault, sample, external and private media are never persisted`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val vaultUri = "file:///storage/emulated/0/Movies/.OnyxVault/secret.oxv"
        val legacyVaultUri = "file:///storage/emulated/0/Movies/.onyx_vault/legacy.oxv"
        val privateUri = "content://media/external/video/media/42"

        val saved = store.save(
            items = listOf(
                video(1L),
                video(2L, uri = vaultUri, path = "/storage/emulated/0/Movies/.OnyxVault/secret.oxv"),
                video(3L, uri = legacyVaultUri, path = "/storage/emulated/0/Movies/.onyx_vault/legacy.oxv"),
                video(4L, uri = privateUri),
                video(5L).copy(isSampleStream = true),
                video(6L).copy(isExternalIntent = true),
                video(7L, uri = "https://example.com/stream.mp4", path = ""),
                video(8L, uri = privateUri)
            ),
            privateUris = setOf(privateUri)
        )

        val loaded = store.load()

        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, saved)
        assertEquals(listOf(1L), loaded!!.items.map { it.id })

        val raw = GZIPInputStream(snapshotFile().inputStream()).use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        }
        assertFalse(raw.contains(".OnyxVault"))
        assertFalse(raw.contains(".onyx_vault"))
        assertFalse(raw.contains("secret.oxv"))
        assertFalse(raw.contains("legacy.oxv"))
        assertFalse(raw.contains("example.com"))
    }

    @Test
    fun `corrupt bytes are discarded and the file is deleted`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        writeRaw(
            snapshotFile(),
            byteArrayOf(0x1f.toByte(), 0x8b.toByte(), 0x08.toByte(), 0x00.toByte(), 0x00.toByte())
        )

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `empty file is discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        writeRaw(snapshotFile(), ByteArray(0))

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `truncated gzip is discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        store.save((1L..50L).map { video(it) })

        val bytes = snapshotFile().readBytes()
        writeRaw(snapshotFile(), bytes.copyOfRange(0, bytes.size / 2))

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `unsupported schema version is discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        writeGzip(
            """
            {"v": 99, "savedAtMs": ${System.currentTimeMillis()}, "appVersionCode": 1,
             "partialAccess": false, "vaultGeneration": 0, "count": 0, "items": []}
            """.trimIndent()
        )

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `stale snapshot is discarded`(): Unit = runBlocking {
        val now = System.currentTimeMillis()
        LibrarySnapshotStore(context, clock = { now }).save(listOf(video(1L)))

        val later = LibrarySnapshotStore(
            context,
            clock = { now + 31L * 24L * 60L * 60L * 1000L }
        )

        assertNull(later.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `snapshot asking to be from the future is discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val future = System.currentTimeMillis() + 3L * 24L * 60L * 60L * 1000L
        writeGzip(
            """
            {"v": ${LibrarySnapshotCodec.SCHEMA_VERSION}, "savedAtMs": $future, "appVersionCode": 1,
             "partialAccess": false, "vaultGeneration": 0, "count": 0, "items": []}
            """.trimIndent()
        )

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `count mismatch is discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val now = System.currentTimeMillis()
        writeGzip(
            """
            {"v": ${LibrarySnapshotCodec.SCHEMA_VERSION}, "savedAtMs": $now, "appVersionCode": 1,
             "partialAccess": false, "vaultGeneration": 0, "count": 2, "items": []}
            """.trimIndent()
        )

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `non-array items are discarded`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val now = System.currentTimeMillis()
        writeGzip(
            """
            {"v": ${LibrarySnapshotCodec.SCHEMA_VERSION}, "savedAtMs": $now, "appVersionCode": 1,
             "partialAccess": false, "vaultGeneration": 0, "count": 0, "items": 12}
            """.trimIndent()
        )

        assertNull(store.load())
        assertFalse(snapshotFile().exists())
    }

    @Test
    fun `invalidate removes the snapshot`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        store.save(listOf(video(1L)))
        assertTrue(snapshotFile().isFile)

        store.invalidate()

        assertFalse(snapshotFile().exists())
        assertNull(store.load())
    }

    @Test
    fun `load holds the file lock while a concurrent save waits`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val original = (1L..5L).map { video(it) }
        val replacement = (6L..10L).map { video(it) }
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(original))

        val readDone = CompletableDeferred<Unit>()
        val releaseLoad = CompletableDeferred<Unit>()
        val hooks = LibrarySnapshotStore.TestHooks()
        hooks.afterLoadRead = {
            readDone.complete(Unit)
            releaseLoad.await()
        }
        store.testHooks = hooks

        val loadJob = async(Dispatchers.IO) { store.load() }
        readDone.await()

        val saveJob = async(Dispatchers.IO) { store.save(replacement) }
        assertNull(
            "save must not touch the file while load holds the lock",
            withTimeoutOrNull(1_000L) { saveJob.join() }
        )

        releaseLoad.complete(Unit)
        assertEquals(original, loadJob.await()!!.items)
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, saveJob.await())

        store.testHooks = null
        assertEquals(replacement, store.load()!!.items)
    }

    @Test
    fun `load holds the file lock while a concurrent invalidate waits`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val original = (1L..5L).map { video(it) }
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(original))

        val readDone = CompletableDeferred<Unit>()
        val releaseLoad = CompletableDeferred<Unit>()
        val hooks = LibrarySnapshotStore.TestHooks()
        hooks.afterLoadRead = {
            readDone.complete(Unit)
            releaseLoad.await()
        }
        store.testHooks = hooks

        val loadJob = async(Dispatchers.IO) { store.load() }
        readDone.await()

        val invalidateJob = async(Dispatchers.IO) { store.invalidate() }
        assertNull(
            "invalidate must not delete the file while load holds the lock",
            withTimeoutOrNull(1_000L) { invalidateJob.join() }
        )

        releaseLoad.complete(Unit)
        assertEquals(original, loadJob.await()!!.items)
        invalidateJob.await()

        store.testHooks = null
        assertFalse(snapshotFile().exists())
        assertNull(store.load())
    }

    @Test
    fun `cancelling a save that holds the lock releases it`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val items = (1L..5L).map { video(it) }

        val writeStarted = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val hooks = LibrarySnapshotStore.TestHooks()
        hooks.beforeSaveWrite = {
            writeStarted.complete(Unit)
            never.await()
        }
        store.testHooks = hooks

        val job = async(Dispatchers.IO) { store.save(items) }
        writeStarted.await()
        job.cancel()
        job.join()

        store.testHooks = null
        assertEquals(LibrarySnapshotStore.SaveOutcome.WRITTEN, store.save(items))
        assertEquals(items, store.load()!!.items)
    }

    @Test
    fun `the last-started save request wins`(): Unit = runBlocking {
        val store = LibrarySnapshotStore(context)
        val libraries = (1..6).map { libraryIndex ->
            (1..25).map { itemIndex -> video(libraryIndex * 1_000L + itemIndex) }
        }

        val registered = libraries.indices.map { CompletableDeferred<Unit>() }
        val release = CompletableDeferred<Unit>()
        var startedCount = 0
        val hooks = LibrarySnapshotStore.TestHooks()
        hooks.afterRequestRegistered = {
            val index = startedCount++
            registered[index].complete(Unit)
            release.await()
        }
        store.testHooks = hooks

        val jobs = libraries.map { library ->
            async(Dispatchers.IO, start = CoroutineStart.LAZY) { store.save(library) }
        }
        // Start requests one at a time so request-id order is deterministic, and hold every
        // request at the registration gate so the newest id is fixed before any write can run.
        jobs.indices.forEach { index ->
            jobs[index].start()
            registered[index].await()
        }
        release.complete(Unit)

        val outcomes = jobs.awaitAll()
        assertEquals(
            List(libraries.size - 1) { LibrarySnapshotStore.SaveOutcome.SUPERSEDED } +
                LibrarySnapshotStore.SaveOutcome.WRITTEN,
            outcomes
        )

        store.testHooks = null
        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals(libraries.last(), loaded!!.items)
    }

    private fun snapshotFile(): File =
        File(context.noBackupFilesDir, LibrarySnapshotStore.SNAPSHOT_FILE_NAME)

    private fun writeRaw(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun writeGzip(json: String) {
        val file = snapshotFile()
        file.parentFile?.mkdirs()
        GZIPOutputStream(file.outputStream()).use { gzip ->
            gzip.write(json.toByteArray(Charsets.UTF_8))
        }
    }

    private fun video(
        id: Long,
        uri: String = "content://media/external/video/media/$id",
        path: String = "/storage/emulated/0/Movies/video_$id.mp4"
    ): VideoItem = VideoItem(
        id = id,
        uri = Uri.parse(uri),
        title = "Video $id",
        displayName = "video_$id.mp4",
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
        mimeType = "video/mp4"
    )
}
