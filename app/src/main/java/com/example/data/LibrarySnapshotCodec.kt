package com.example.data

import android.net.Uri
import com.example.model.VideoItem
import org.json.JSONArray

/**
 * Raised when a persisted library snapshot cannot be decoded safely.
 *
 * Callers (see [LibrarySnapshotStore]) treat any instance of this as "the snapshot is
 * unusable" and discard the file instead of exposing partially parsed data to the UI.
 */
internal class SnapshotFormatException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Compact, versioned JSON encoding for local library snapshots.
 *
 * Only the stable facts needed to repaint Home are persisted. Everything that is owned by
 * another source of truth is deliberately omitted:
 * - playback progress / watch counts / explicit watched flags (owned by [NocturnePrefs]),
 * - custom titles (re-applied from prefs after loading),
 * - TMDB metadata (owned by [TmdbMetadataCache]),
 * - vault/private media, sample streams and external-intent items (never persisted at all).
 *
 * Each item is a positional JSON array rather than an object with repeated keys, which keeps
 * the document small enough to gzip into a few hundred kilobytes for large libraries.
 */
internal object LibrarySnapshotCodec {

    const val SCHEMA_VERSION: Int = 1

    /** Number of positional fields written by [encodeItems]. */
    private const val FIELD_COUNT: Int = 15

    private const val ID = 0
    private const val URI = 1
    private const val DISPLAY_NAME = 2
    private const val TITLE = 3
    private const val DURATION_MS = 4
    private const val SIZE_BYTES = 5
    private const val DATE_ADDED_SEC = 6
    private const val DATE_MODIFIED_SEC = 7
    private const val WIDTH = 8
    private const val HEIGHT = 9
    private const val FRAME_RATE = 10
    private const val BUCKET_ID = 11
    private const val BUCKET_NAME = 12
    private const val PATH = 13
    private const val MIME_TYPE = 14

    /**
     * Encodes [items] into a positional JSON array.
     *
     * Sample streams and external-intent entries are skipped here as a final safety net, so a
     * caller cannot accidentally persist session-only media through this codec.
     */
    fun encodeItems(items: List<VideoItem>): JSONArray {
        val encoded = JSONArray()
        for (item in items) {
            if (item.isSampleStream || item.isExternalIntent) continue
            encoded.put(
                JSONArray()
                    .put(item.id)
                    .put(item.uri.toString())
                    .put(item.displayName)
                    .put(item.title)
                    .put(item.durationMs)
                    .put(item.sizeBytes)
                    .put(item.dateAddedSec)
                    .put(item.dateModifiedSec)
                    .put(item.width)
                    .put(item.height)
                    .put(if (item.frameRate.isFinite()) item.frameRate.toDouble() else 0.0)
                    .put(item.bucketId)
                    .put(item.bucketName)
                    .put(item.path)
                    .put(item.mimeType)
            )
        }
        return encoded
    }

    /**
     * Decodes the positional array produced by [encodeItems].
     *
     * @throws SnapshotFormatException when the document shape is wrong or any row is malformed.
     */
    fun decodeItems(items: JSONArray): List<VideoItem> {
        val decoded = ArrayList<VideoItem>(items.length())
        for (index in 0 until items.length()) {
            val row = items.optJSONArray(index)
                ?: throw SnapshotFormatException("Snapshot item $index is not an array")
            decoded.add(decodeRow(row, index))
        }
        return decoded
    }

    private fun decodeRow(row: JSONArray, index: Int): VideoItem {
        if (row.length() < FIELD_COUNT) {
            throw SnapshotFormatException("Snapshot item $index has ${row.length()} fields")
        }
        return try {
            val uriString = row.getString(URI).trim()
            if (uriString.isEmpty()) {
                throw SnapshotFormatException("Snapshot item $index has an empty URI")
            }
            val frameRate = row.optDouble(FRAME_RATE, 0.0).toFloat()
            VideoItem(
                id = row.getLong(ID),
                uri = Uri.parse(uriString),
                displayName = row.getString(DISPLAY_NAME),
                title = row.getString(TITLE),
                durationMs = row.getLong(DURATION_MS),
                sizeBytes = row.getLong(SIZE_BYTES),
                dateAddedSec = row.getLong(DATE_ADDED_SEC),
                dateModifiedSec = row.getLong(DATE_MODIFIED_SEC),
                width = row.getInt(WIDTH),
                height = row.getInt(HEIGHT),
                frameRate = if (frameRate.isFinite()) frameRate else 0f,
                bucketId = row.getString(BUCKET_ID),
                bucketName = row.getString(BUCKET_NAME),
                path = row.getString(PATH),
                mimeType = row.optString(MIME_TYPE, DEFAULT_MIME_TYPE).ifBlank { DEFAULT_MIME_TYPE }
            )
        } catch (format: SnapshotFormatException) {
            throw format
        } catch (malformed: Exception) {
            throw SnapshotFormatException("Snapshot item $index is malformed", malformed)
        }
    }

    private const val DEFAULT_MIME_TYPE = "video/mp4"
}
