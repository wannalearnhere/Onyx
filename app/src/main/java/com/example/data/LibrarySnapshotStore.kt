package com.example.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.example.BuildConfig
import com.example.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A validated, persisted snapshot of the local library.
 *
 * [items] never contains vault entries, sample streams or external-intent media: the store
 * filters them out before writing and the codec refuses to serialise them.
 */
data class LibrarySnapshot(
    val savedAtMs: Long,
    val appVersionCode: Int,
    val partialAccess: Boolean,
    val vaultGeneration: Long,
    val items: List<VideoItem>
)

/**
 * Restart-safe, gzip-compressed JSON snapshot of the local (non-private) video library.
 *
 * Design goals:
 * - **Fast startup**: [load] runs entirely off the main thread and returns a ready-to-publish
 *   list, so a future ViewModel can paint Home before the MediaStore scan completes.
 * - **Crash safety**: writes go through [AtomicFile]; readers use [AtomicFile.openRead] so an
 *   interrupted write can never yield a half-parsed document.
 * - **Bounded damage**: any unreadable, stale, oversized or schema-incompatible file is deleted
 *   and reported as "no snapshot". A broken snapshot must never affect library functionality.
 * - **Concurrent scans**: every [AtomicFile] access ([load], [save], [invalidate]) is serialised
 *   with a single [Mutex], so reads can never delete a write's staging file. The newest save
 *   request wins; older queued writes are reported as [SaveOutcome.SUPERSEDED].
 * - **No redundant writes**: an order-independent fingerprint over the persisted fields skips
 *   writes when a rescan produced an identical library.
 *
 * The file lives in [Context.getNoBackupFilesDir], so it is excluded from Android backup and
 * cloud restore.
 */
class LibrarySnapshotStore(
    context: Context,
    private val appVersionCode: Int = BuildConfig.VERSION_CODE,
    private val clock: () -> Long = System::currentTimeMillis
) {

    enum class SaveOutcome {
        /** A new snapshot file was written. */
        WRITTEN,

        /** The persisted library is identical to the in-memory one; nothing was written. */
        UNCHANGED,

        /** Nothing eligible was left after filtering; the previous snapshot is kept untouched. */
        EMPTY,

        /** A newer [save] request started while this one was encoding; this write was skipped. */
        SUPERSEDED,

        /** Encoding or disk IO failed; the previous snapshot is kept untouched. */
        FAILED
    }

    private val snapshotFile = File(context.applicationContext.noBackupFilesDir, SNAPSHOT_FILE_NAME)

    /**
     * Serialises **every** [AtomicFile] access for [snapshotFile]. AOSP's `AtomicFile` has no
     * internal locking, and `openRead()`/`startWrite()` delete each other's staging files, so
     * [load], [save] and [invalidate] must never touch the file concurrently.
     *
     * Non-reentrant: never acquire it from inside another `fileMutex` block.
     */
    private val fileMutex = Mutex()

    /**
     * Monotonic id of the most recently *started* [save]/[invalidate] call. A request may only
     * write while its id is still the newest, so a slow older scan can never overwrite a newer
     * one. Comparing against the counter (instead of publishing an id in a separate field) avoids
     * the race where an older thread resumes and stores its own smaller id last.
     */
    private val requestCounter = AtomicLong(0L)

    @Volatile
    private var lastSavedFingerprint: String? = null

    /**
     * Test-only coordination seams. Production code never sets these; they exist so unit tests can
     * force a load/save overlap and a write failure without sleeps or timing races.
     */
    internal class TestHooks {
        /** Invoked after a save request id is registered and before any filtering work. */
        var afterRequestRegistered: (suspend (Long) -> Unit)? = null

        /** Invoked inside the file lock after a snapshot was read and parsed. */
        var afterLoadRead: (suspend () -> Unit)? = null

        /** Invoked inside the file lock immediately before the atomic write starts. */
        var beforeSaveWrite: (suspend () -> Unit)? = null
    }

    internal var testHooks: TestHooks? = null

    /** Test-only view of the change-detection state. */
    internal val hasCachedFingerprint: Boolean
        get() = lastSavedFingerprint != null

    /**
     * Reads and validates the persisted snapshot, or returns `null` when none can be trusted.
     * Safe to call from any dispatcher; all parsing happens on [Dispatchers.IO]/[Dispatchers.Default].
     *
     * Callers are responsible for deciding whether the returned header still matches the current
     * session (for example rejecting a [LibrarySnapshot.partialAccess] snapshot on a full-access
     * launch, or one whose [LibrarySnapshot.vaultGeneration] predates a vault mutation).
     */
    suspend fun load(): LibrarySnapshot? = withContext(Dispatchers.IO) {
        fileMutex.withLock { loadLocked() }
    }

    /**
     * Runs under [fileMutex] so a concurrent [save]/[invalidate] cannot delete the staging file
     * this read depends on, and so the published fingerprint describes exactly the bytes read.
     */
    private suspend fun loadLocked(): LibrarySnapshot? {
        // AtomicFile.openRead() would restore ".bak" after an interrupted rename, so a snapshot
        // can still be valid even when only the backup exists.
        if (!snapshotExists()) {
            // Nothing on disk: make sure a later save cannot be skipped as "unchanged".
            lastSavedFingerprint = null
            return null
        }

        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        val snapshot = try {
            val text = readDecompressedText(snapshotFile)
            parseSnapshot(JSONObject(text))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.w(TAG, "Discarding unreadable library snapshot", failure)
            discardSnapshot()
            return null
        }

        if (snapshot == null) {
            // Schema/age/count validation failed: the document is structurally intact but unusable.
            discardSnapshot()
            return null
        }

        testHooks?.afterLoadRead?.invoke()

        lastSavedFingerprint = withContext(Dispatchers.Default) {
            fingerprintOf(snapshot.items, snapshot.partialAccess, snapshot.vaultGeneration)
        }
        Log.i(
            TAG,
            "Loaded library snapshot: items=${snapshot.items.size} " +
                "ageMs=${(clock() - snapshot.savedAtMs).coerceAtLeast(0L)} " +
                "loadMs=${android.os.SystemClock.elapsedRealtime() - startedAtMs}"
        )
        return snapshot
    }

    /**
     * Persists [items] unless they are already represented by the current snapshot.
     *
     * @param privateUris vault original/vault file URIs and paths, hidden or deleted URIs, and
     *   any other URIs that must never be written to disk. The store additionally drops vault
     *   paths, sample streams, external-intent entries and non-local schemes.
     * @param partialAccess whether the scan only had partial media access; recorded in the
     *   header so a later full-access launch can reject a partial snapshot.
     * @param vaultGeneration monotonic counter owned by the caller; a snapshot written before a
     *   vault mutation can be rejected on load.
     */
    suspend fun save(
        items: List<VideoItem>,
        privateUris: Set<String> = emptySet(),
        partialAccess: Boolean = false,
        vaultGeneration: Long = 0L
    ): SaveOutcome {
        val requestId = requestCounter.incrementAndGet()
        testHooks?.afterRequestRegistered?.invoke(requestId)

        val filtered = withContext(Dispatchers.Default) {
            filterForSnapshot(items, privateUris)
        }
        if (filtered.isEmpty()) return SaveOutcome.EMPTY
        if (requestId != requestCounter.get()) return SaveOutcome.SUPERSEDED

        val fingerprint = withContext(Dispatchers.Default) {
            fingerprintOf(filtered, partialAccess, vaultGeneration)
        }
        if (fingerprint == lastSavedFingerprint && withContext(Dispatchers.IO) { snapshotExists() }) {
            return SaveOutcome.UNCHANGED
        }

        val payload = withContext(Dispatchers.Default) {
            JSONObject()
                .put(FIELD_SCHEMA_VERSION, LibrarySnapshotCodec.SCHEMA_VERSION)
                .put(FIELD_SAVED_AT, clock())
                .put(FIELD_APP_VERSION_CODE, appVersionCode)
                .put(FIELD_PARTIAL_ACCESS, partialAccess)
                .put(FIELD_VAULT_GENERATION, vaultGeneration)
                .put(FIELD_COUNT, filtered.size)
                .put(FIELD_ITEMS, LibrarySnapshotCodec.encodeItems(filtered))
                .toString()
        }

        return withContext(Dispatchers.IO) {
            fileMutex.withLock {
                if (requestId != requestCounter.get()) return@withLock SaveOutcome.SUPERSEDED
                // Re-check under the lock: a load/invalidate may have changed the file meanwhile.
                if (fingerprint == lastSavedFingerprint && snapshotExists()) {
                    return@withLock SaveOutcome.UNCHANGED
                }
                try {
                    testHooks?.beforeSaveWrite?.invoke()
                    writeCompressedAtomically(payload)
                    lastSavedFingerprint = fingerprint
                    Log.i(TAG, "Saved library snapshot: items=${filtered.size} jsonBytes=${payload.length}")
                    SaveOutcome.WRITTEN
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    Log.w(TAG, "Failed to save library snapshot", failure)
                    // The fingerprint must never outlive a write it claims to represent, or a
                    // later "unchanged" save would skip the write that repairs the file.
                    lastSavedFingerprint = null
                    SaveOutcome.FAILED
                }
            }
        }
    }

    /** Deletes the snapshot. Also drops the in-memory fingerprint so the next save writes again. */
    suspend fun invalidate() = withContext(Dispatchers.IO) {
        fileMutex.withLock {
            // Bumping the counter supersedes any save that is still encoding or queued.
            requestCounter.incrementAndGet()
            lastSavedFingerprint = null
            deleteFileQuietly()
        }
    }

    private fun parseSnapshot(root: JSONObject): LibrarySnapshot? {
        if (root.optInt(FIELD_SCHEMA_VERSION, -1) != LibrarySnapshotCodec.SCHEMA_VERSION) {
            Log.i(TAG, "Library snapshot schema mismatch; discarding")
            return null
        }

        val savedAtMs = root.optLong(FIELD_SAVED_AT, 0L)
        if (savedAtMs <= 0L) return null

        val now = clock()
        if (savedAtMs > now + FUTURE_TOLERANCE_MS) {
            Log.i(TAG, "Library snapshot timestamp is in the future; discarding")
            return null
        }
        if (now - savedAtMs > MAX_AGE_MS) {
            Log.i(TAG, "Library snapshot is older than the maximum age; discarding")
            return null
        }

        val items = root.optJSONArray(FIELD_ITEMS) ?: return null
        val declaredCount = root.optInt(FIELD_COUNT, -1)
        if (declaredCount != items.length()) {
            Log.i(TAG, "Library snapshot item count mismatch; discarding")
            return null
        }

        val decoded = LibrarySnapshotCodec.decodeItems(items)
        if (decoded.isEmpty()) return null

        return LibrarySnapshot(
            savedAtMs = savedAtMs,
            appVersionCode = root.optInt(FIELD_APP_VERSION_CODE, 0),
            partialAccess = root.optBoolean(FIELD_PARTIAL_ACCESS, false),
            vaultGeneration = root.optLong(FIELD_VAULT_GENERATION, 0L),
            items = decoded
        )
    }

    private fun filterForSnapshot(items: List<VideoItem>, privateUris: Set<String>): List<VideoItem> {
        val seenUris = HashSet<String>(items.size.coerceAtLeast(1))
        val filtered = ArrayList<VideoItem>(items.size)
        for (item in items) {
            if (item.isSampleStream || item.isExternalIntent) continue

            val uriString = item.uri.toString()
            if (uriString.isBlank()) continue
            if (!seenUris.add(uriString)) continue

            if (uriString in privateUris || item.path in privateUris) continue
            if (OnyxVaultHeaderLock.isVaultPath(uriString)) continue
            if (OnyxVaultHeaderLock.isVaultPath(item.path)) continue
            if (!isLocalScheme(uriString)) continue

            filtered.add(item)
        }
        return filtered
    }

    private fun isLocalScheme(uriString: String): Boolean {
        val scheme = android.net.Uri.parse(uriString).scheme?.lowercase(Locale.US)
        return scheme == null || scheme == "content" || scheme == "file"
    }

    /**
     * Order-independent 64-bit FNV-1a fold over the persisted fields.
     *
     * This is a change-detection heuristic, not a cryptographic digest: it exists only to avoid
     * rewriting an identical library after every rescan or MediaStore notification.
     */
    private fun fingerprintOf(
        items: List<VideoItem>,
        partialAccess: Boolean,
        vaultGeneration: Long
    ): String {
        var xorFold = 0L
        var sumFold = 0L
        for (item in items) {
            var itemHash = FNV_OFFSET_BASIS
            itemHash = mix(itemHash, item.id)
            itemHash = mix(itemHash, item.uri.toString())
            itemHash = mix(itemHash, item.displayName)
            itemHash = mix(itemHash, item.title)
            itemHash = mix(itemHash, item.path)
            itemHash = mix(itemHash, item.bucketId)
            itemHash = mix(itemHash, item.bucketName)
            itemHash = mix(itemHash, item.dateAddedSec)
            itemHash = mix(itemHash, item.dateModifiedSec)
            itemHash = mix(itemHash, item.durationMs)
            itemHash = mix(itemHash, item.sizeBytes)
            itemHash = mix(itemHash, item.width)
            itemHash = mix(itemHash, item.height)
            itemHash = mix(itemHash, item.frameRate.toRawBits())
            itemHash = mix(itemHash, item.mimeType)
            xorFold = xorFold xor itemHash
            sumFold += itemHash
        }

        var rootHash = FNV_OFFSET_BASIS
        rootHash = mix(rootHash, LibrarySnapshotCodec.SCHEMA_VERSION)
        rootHash = mix(rootHash, partialAccess)
        rootHash = mix(rootHash, vaultGeneration)
        rootHash = mix(rootHash, items.size)
        rootHash = (rootHash xor xorFold) + (sumFold shl 1) + (sumFold ushr 63)
        return java.lang.Long.toHexString(rootHash)
    }

    private fun mix(hash: Long, value: String): Long {
        var mixed = hash
        for (character in value) {
            mixed = (mixed xor character.code.toLong()) * FNV_PRIME
        }
        return mixed
    }

    private fun mix(hash: Long, value: Long): Long = (hash xor value) * FNV_PRIME

    private fun mix(hash: Long, value: Int): Long = mix(hash, value.toLong())

    private fun mix(hash: Long, value: Boolean): Long = mix(hash, if (value) 1L else 0L)

    private fun readDecompressedText(file: File): String {
        AtomicFile(file).openRead().use { raw ->
            GZIPInputStream(raw).use { gzip ->
                val buffer = ByteArray(READ_BUFFER_BYTES)
                val output = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = gzip.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_DECOMPRESSED_BYTES) {
                        throw SnapshotFormatException("Snapshot exceeds the decompressed size limit")
                    }
                    output.write(buffer, 0, read)
                }
                return output.toString(Charsets.UTF_8.name())
            }
        }
    }

    /**
     * Compresses to memory first so the [GZIPOutputStream] can be closed (releasing its native
     * deflater) before [AtomicFile.finishWrite] syncs and closes the atomic stream.
     */
    private fun writeCompressedAtomically(payload: String) {
        val compressed = ByteArrayOutputStream(payload.length / 4 + 64)
        GZIPOutputStream(compressed).use { gzip ->
            gzip.write(payload.toByteArray(Charsets.UTF_8))
        }
        val bytes = compressed.toByteArray()

        val atomicFile = AtomicFile(snapshotFile)
        var stream: FileOutputStream? = null
        try {
            val output = atomicFile.startWrite()
            stream = output
            output.write(bytes)
            output.flush()
            atomicFile.finishWrite(output)
            // finishWrite() has taken ownership of the stream; never hand it to failWrite().
            stream = null
            // AtomicFile.finishWrite() only *logs* a failed rename, so verify the commit here.
            val committedBytes = snapshotFile.length()
            if (committedBytes != bytes.size.toLong()) {
                throw IOException(
                    "Snapshot commit verification failed: " +
                        "expected ${bytes.size} B, found $committedBytes B"
                )
            }
        } catch (failure: Exception) {
            stream?.let { atomicFile.failWrite(it) }
            throw failure
        }
    }

    /** True when the base file or an interrupted-rename backup is present. */
    private fun snapshotExists(): Boolean =
        snapshotFile.exists() || File(snapshotFile.path + BACKUP_SUFFIX).exists()

    /** Deletes an unusable snapshot and drops the fingerprint that described it. */
    private fun discardSnapshot() {
        lastSavedFingerprint = null
        deleteFileQuietly()
    }

    private fun deleteFileQuietly() {
        try {
            AtomicFile(snapshotFile).delete()
        } catch (_: Exception) {
            // Deleting a broken snapshot is best-effort only.
        }
    }

    companion object {
        /** Visible for tests and diagnostics. */
        const val SNAPSHOT_FILE_NAME: String = "library_snapshot_v1.json.gz"

        private const val TAG = "OnyxLibrarySnapshot"
        private const val FIELD_SCHEMA_VERSION = "v"
        private const val FIELD_SAVED_AT = "savedAtMs"
        private const val FIELD_APP_VERSION_CODE = "appVersionCode"
        private const val FIELD_PARTIAL_ACCESS = "partialAccess"
        private const val FIELD_VAULT_GENERATION = "vaultGeneration"
        private const val FIELD_COUNT = "count"
        private const val FIELD_ITEMS = "items"

        private const val READ_BUFFER_BYTES = 16 * 1024
        private const val BACKUP_SUFFIX = ".bak"
        private const val MAX_DECOMPRESSED_BYTES = 32 * 1024 * 1024
        private const val MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L
        private const val FUTURE_TOLERANCE_MS = 24L * 60L * 60L * 1000L

        private const val FNV_OFFSET_BASIS = -3750763034362895579L
        private const val FNV_PRIME = 1099511628211L
    }
}
