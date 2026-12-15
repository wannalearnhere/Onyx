package com.example.data

import android.content.Context
import android.util.AtomicFile
import com.example.model.TmdbMediaType
import com.example.model.TmdbMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Small, restart-safe JSON cache for TMDB metadata.
 *
 * The file lives in [Context.getNoBackupFilesDir], so it survives app restarts and process
 * death but is excluded from Android backup/restore. Writes go through [AtomicFile] so a
 * crash mid-write cannot leave a corrupt cache behind. Losing this file is always safe: the
 * worst case is that metadata is fetched again.
 */
class TmdbMetadataCache(context: Context) {

    private val cacheFile = File(context.applicationContext.noBackupFilesDir, CACHE_FILE_NAME)
    private val lock = Any()
    private val entries = HashMap<String, Entry>()
    private var loaded = false
    private var dirty = false

    data class Entry(
        val metadata: TmdbMetadata?,
        val notFound: Boolean,
        val fetchedAtMs: Long
    )

    /** Loads the cache once from disk. Safe to call from any background dispatcher. */
    suspend fun load(): Unit = withContext(Dispatchers.IO) {
        ensureLoaded()
    }

    /** Returns the cached entry for [key] if it is still fresh. */
    fun get(key: String): Entry? {
        return synchronized(lock) {
            ensureLoaded()
            val entry = entries[key] ?: return null
            if (isExpired(entry, System.currentTimeMillis())) {
                entries.remove(key)
                dirty = true
                return null
            }
            return entry
        }
    }

    fun getMetadata(key: String): TmdbMetadata? = get(key)?.metadata

    fun putSuccess(key: String, metadata: TmdbMetadata) {
        synchronized(lock) {
            ensureLoaded()
            entries[key] = Entry(
                metadata = metadata,
                notFound = false,
                fetchedAtMs = System.currentTimeMillis()
            )
            dirty = true
        }
    }

    fun putNotFound(key: String) {
        synchronized(lock) {
            ensureLoaded()
            entries[key] = Entry(
                metadata = null,
                notFound = true,
                fetchedAtMs = System.currentTimeMillis()
            )
            dirty = true
        }
    }

    /** Persists pending changes. Called after a batch of lookups completes. */
    suspend fun persist(): Unit = withContext(Dispatchers.IO) {
        persistNow()
    }

    private fun ensureLoaded() {
        synchronized(lock) {
            if (loaded) return
            loaded = true
            try {
                if (!cacheFile.isFile) return
                val root = JSONObject(cacheFile.readText())
                if (root.optInt(FIELD_VERSION, 0) != SCHEMA_VERSION) return
                val stored = root.optJSONObject(FIELD_ENTRIES) ?: return
                val now = System.currentTimeMillis()
                val keys = stored.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = stored.optJSONObject(key) ?: continue
                    val entry = parseEntry(item) ?: continue
                    if (!isExpired(entry, now)) {
                        entries[key] = entry
                    }
                }
            } catch (_: Exception) {
                // A corrupt or unreadable cache is treated as empty.
                entries.clear()
            }
        }
    }

    private fun persistNow() {
        val root = synchronized(lock) {
            if (!dirty) return
            ensureLoaded()
            pruneLocked()
            dirty = false
            JSONObject()
                .put(FIELD_VERSION, SCHEMA_VERSION)
                .put(FIELD_ENTRIES, JSONObject().apply {
                    for ((key, entry) in entries) {
                        put(key, entryToJson(entry))
                    }
                })
        }

        var output: java.io.FileOutputStream? = null
        val atomicFile = AtomicFile(cacheFile)
        try {
            val stream = atomicFile.startWrite()
            output = stream
            stream.write(root.toString().toByteArray(Charsets.UTF_8))
            stream.flush()
            atomicFile.finishWrite(stream)
        } catch (_: Exception) {
            output?.let { atomicFile.failWrite(it) }
        }
    }

    private fun pruneLocked() {
        if (entries.size <= MAX_ENTRIES) return
        val kept = entries.entries
            .sortedByDescending { it.value.fetchedAtMs }
            .take(MAX_ENTRIES)
        entries.clear()
        for ((key, entry) in kept) {
            entries[key] = entry
        }
    }

    private fun isExpired(entry: Entry, nowMs: Long): Boolean {
        val ttl = if (entry.notFound) NOT_FOUND_TTL_MS else SUCCESS_TTL_MS
        return nowMs - entry.fetchedAtMs > ttl
    }

    private fun parseEntry(json: JSONObject): Entry? {
        return try {
            val notFound = json.optBoolean(FIELD_NOT_FOUND, false)
            val fetchedAtMs = json.optLong(FIELD_FETCHED_AT, 0L)
            if (fetchedAtMs <= 0L) return null
            if (notFound) {
                Entry(metadata = null, notFound = true, fetchedAtMs = fetchedAtMs)
            } else {
                val metadata = parseMetadata(json.optJSONObject(FIELD_METADATA) ?: return null)
                    ?: return null
                Entry(metadata = metadata, notFound = false, fetchedAtMs = fetchedAtMs)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseMetadata(json: JSONObject): TmdbMetadata? {
        return try {
            val id = json.optInt("id", -1)
            val title = json.optString("title").takeIf { it.isNotBlank() } ?: return null
            val mediaType = when (json.optString("mediaType")) {
                TmdbMediaType.TV.name -> TmdbMediaType.TV
                else -> TmdbMediaType.MOVIE
            }
            TmdbMetadata(
                tmdbId = id,
                mediaType = mediaType,
                title = title,
                releaseYear = json.optInt("releaseYear", 0).takeIf { it > 0 },
                rating = if (json.has("rating") && !json.isNull("rating")) json.optDouble("rating") else null,
                voteCount = if (json.has("voteCount") && !json.isNull("voteCount")) json.optInt("voteCount") else null,
                overview = json.optString("overview").takeIf { it.isNotBlank() },
                posterUrl = json.optString("posterUrl").takeIf { it.isNotBlank() },
                backdropUrl = json.optString("backdropUrl").takeIf { it.isNotBlank() }
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun entryToJson(entry: Entry): JSONObject {
        val json = JSONObject()
            .put(FIELD_NOT_FOUND, entry.notFound)
            .put(FIELD_FETCHED_AT, entry.fetchedAtMs)
        entry.metadata?.let { metadata ->
            json.put(
                FIELD_METADATA,
                JSONObject()
                    .put("id", metadata.tmdbId)
                    .put("mediaType", metadata.mediaType.name)
                    .put("title", metadata.title)
                    .apply {
                        metadata.releaseYear?.let { put("releaseYear", it) }
                        metadata.rating?.let { put("rating", it) }
                        metadata.voteCount?.let { put("voteCount", it) }
                        metadata.overview?.let { put("overview", it) }
                        metadata.posterUrl?.let { put("posterUrl", it) }
                        metadata.backdropUrl?.let { put("backdropUrl", it) }
                    }
            )
        }
        return json
    }

    companion object {
        private const val CACHE_FILE_NAME = "tmdb_metadata_cache.json"
        private const val SCHEMA_VERSION = 1
        private const val FIELD_VERSION = "version"
        private const val FIELD_ENTRIES = "entries"
        private const val FIELD_METADATA = "metadata"
        private const val FIELD_NOT_FOUND = "notFound"
        private const val FIELD_FETCHED_AT = "fetchedAtMs"
        private const val MAX_ENTRIES = 2_000
        private const val SUCCESS_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private const val NOT_FOUND_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
