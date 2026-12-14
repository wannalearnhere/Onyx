package com.example.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.VideoFolder
import com.example.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal fun computeThumbnailCacheSizeKb(maxMemoryBytes: Long): Int {
    return computeOnyxThumbMemoryCacheKb(
        maxMemoryBytes = maxMemoryBytes,
        percent = 12,
        minKb = 12 * 1024,
        maxKb = 64 * 1024
    )
}

/**
 * Compatibility facade delegating all thumbnail caching, eviction, and loading to [OnyxThumbnailLoader].
 */
object VideoThumbnailCache {
    fun cacheKeyFor(
        video: VideoItem,
        widthPx: Int = OnyxThumbnailLoader.DEFAULT_WIDTH_PX,
        heightPx: Int = OnyxThumbnailLoader.DEFAULT_HEIGHT_PX
    ): String = OnyxThumbnailLoader.thumbKeyFor(video, widthPx, heightPx)

    fun getCached(uriString: String): Bitmap? = OnyxThumbnailLoader.getBitmapByRawKey(uriString)

    fun getCached(video: VideoItem): Bitmap? = OnyxThumbnailLoader.getBitmapFromMemory(video)

    fun getCachedById(id: Long): Bitmap? = null

    fun getCachedImageBitmap(uriString: String): ImageBitmap? =
        OnyxThumbnailLoader.getImageBitmapByRawKey(uriString)

    fun getCachedImageBitmap(video: VideoItem): ImageBitmap? =
        OnyxThumbnailLoader.getFromMemory(video)

    fun getCachedImageBitmapById(id: Long): ImageBitmap? = null

    suspend fun loadThumbnailImageBitmap(
        context: Context,
        video: VideoItem,
        widthPx: Int = OnyxThumbnailLoader.DEFAULT_WIDTH_PX,
        heightPx: Int = OnyxThumbnailLoader.DEFAULT_HEIGHT_PX,
        isVault: Boolean = OnyxThumbnailLoader.isVaultVideo(video)
    ): ImageBitmap? = OnyxThumbnailLoader.loadThumbnail(context, video, widthPx, heightPx, isVault)

    suspend fun loadThumbnail(
        context: Context,
        video: VideoItem,
        widthPx: Int = OnyxThumbnailLoader.DEFAULT_WIDTH_PX,
        heightPx: Int = OnyxThumbnailLoader.DEFAULT_HEIGHT_PX,
        isVault: Boolean = OnyxThumbnailLoader.isVaultVideo(video)
    ): Bitmap? = OnyxThumbnailLoader.loadThumbnailBitmap(context, video, widthPx, heightPx, isVault)

    fun evictVideo(video: VideoItem) = OnyxThumbnailLoader.evictVideo(video)

    fun evict(uriString: String, id: Long = 0L) = OnyxThumbnailLoader.evict(uriString)

    fun clearVaultMemoryCache() = OnyxThumbnailLoader.clearVaultMemoryCache()

    fun trimHalf() = OnyxThumbnailLoader.trimHalf()
}

@Composable
fun NetworkStreamThumbnail(
    entry: CustomStreamEntry,
    modifier: Modifier = Modifier
) {
    val bmp by produceState<Bitmap?>(initialValue = null, key1 = entry.uriString, key2 = entry.thumbnailUrl) {
        value = withContext(Dispatchers.IO) {
            try {
                val thumbUrl = entry.thumbnailUrl.trim()
                if (thumbUrl.isNotBlank()) {
                    val conn = (java.net.URL(thumbUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 2500
                        readTimeout = 2500
                        instanceFollowRedirects = true
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            android.graphics.BitmapFactory.decodeStream(conn.inputStream)
                        } else null
                    } finally {
                        conn.disconnect()
                    }
                } else null
            } catch (_: Exception) {
                null
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF141418))
    ) {
        val loaded = bmp
        if (loaded != null) {
            val imageBmp = androidx.compose.runtime.remember(loaded) { loaded.asImageBitmap() }
            Image(
                bitmap = imageBmp,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "STREAM",
                color = Color(0xFFA1A1AA),
                fontSize = 9.sp
            )
        }
    }
}

class VideoLibraryScanner(
    private val context: Context,
    private val prefs: NocturnePrefs
) {
    suspend fun scanFullLibrary(): List<VideoItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<VideoItem>()
        val globalSettings = prefs.globalSettings
        val newThresholdSec = globalSettings.newTagPeriod.durationSeconds
        val enabledExts = globalSettings.enabledFileExtensions
        val deletedUris = prefs.deletedVideoUris
        val vaultHiddenUris = prefs.vaultHiddenUris

        // Clean up any legacy demo file if present from older builds
        try {
            val legacyFile = File(context.filesDir, "nocturne_oled_120hz_demo.mp4")
            if (legacyFile.exists()) {
                legacyFile.delete()
            }
        } catch (_: Exception) {
        }

        // 1. Query Android MediaStore.Video.Media.EXTERNAL_CONTENT_URI for 100% real local videos
        try {
            val baseProjection = mutableListOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.BUCKET_ID,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.MIME_TYPE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                baseProjection.add(MediaStore.Video.Media.RELATIVE_PATH)
            }

            val sortOrderSql = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                baseProjection.toTypedArray(),
                null,
                null,
                sortOrderSql
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val bucketNameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val bucketIdCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val uriString = uri.toString()
                    if (uriString in deletedUris || uriString in vaultHiddenUris) continue

                    val displayName = cursor.getString(nameCol) ?: "Video_$id.mp4"
                    val ext = displayName.substringAfterLast('.', "mp4").lowercase()
                    if (enabledExts.isNotEmpty() && ext !in enabledExts) continue

                    val defaultTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val title = prefs.getCustomVideoTitle(uriString) ?: defaultTitle
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val addedSec = cursor.getLong(addedCol)
                    val modSec = cursor.getLong(modCol).takeIf { it > 0L } ?: addedSec
                    val width = cursor.getInt(widthCol).takeIf { it > 0 } ?: 1920
                    val height = cursor.getInt(heightCol).takeIf { it > 0 } ?: 1080
                    val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol) else null
                    val bucketName = cursor.getString(bucketNameCol)?.takeIf { it.isNotBlank() }
                        ?: relativePath?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                        ?: "Internal Storage"
                    val bucketId = cursor.getString(bucketIdCol) ?: bucketName.lowercase()
                    val path = cursor.getString(dataCol)
                        ?: if (!relativePath.isNullOrBlank()) "/storage/emulated/0/$relativePath$displayName"
                        else "/storage/emulated/0/$bucketName/$displayName"
                    if (OnyxVaultHeaderLock.isVaultPath(path) || path in vaultHiddenUris) continue
                    val mime = cursor.getString(mimeCol) ?: "video/mp4"

                    private val tmdbClient = TmdbClient(31a693d1d356504a8b0d3ea6ce7d76c9)
                    val metadata = tmdbClient.fetchVideoDetails(title)
                    val saved = prefs.getVideoProgress(uriString)
                    results.add(
                        VideoItem(
                            id = id,
                            uri = uri,
                            title = title,
                            plotSummary = metadata.first,
                            posterurl = metadata.second,
                            displayName = displayName,
                            durationMs = durationMs,
                            sizeBytes = sizeBytes,
                            dateAddedSec = addedSec,
                            dateModifiedSec = modSec,
                            width = width,
                            height = height,
                            frameRate = 60f,
                            bucketId = bucketId,
                            bucketName = bucketName,
                            path = path,
                            mimeType = mime,
                            lastPositionMs = saved?.positionMs ?: 0L,
                            watchCount = saved?.watchCount ?: 0,
                            lastPlayedTimestamp = saved?.lastPlayedTimestamp ?: 0L,
                            isSampleStream = false,
                            explicitWatched = saved?.explicitWatched,
                            newThresholdSeconds = newThresholdSec
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet; handled by UI permission state
        } catch (_: Exception) {
        }

        // 2. Load any user-imported local files only (NEVER inject "URL Streams" or http/https network URLs into local library)
        prefs.getCustomStreams().forEachIndexed { idx, entry ->
            val isNetworkUrl = entry.uriString.startsWith("http://", ignoreCase = true) ||
                entry.uriString.startsWith("https://", ignoreCase = true) ||
                entry.folderName.equals("URL Streams", ignoreCase = true)
            if (isNetworkUrl) return@forEachIndexed
            if (entry.uriString in deletedUris || entry.uriString in vaultHiddenUris || OnyxVaultHeaderLock.isVaultPath(entry.uriString)) return@forEachIndexed
            if (results.any { it.uri.toString() == entry.uriString }) return@forEachIndexed
            val saved = prefs.getVideoProgress(entry.uriString)
            val customTitle = prefs.getCustomVideoTitle(entry.uriString) ?: entry.title
            results.add(
                VideoItem(
                    id = 800_000L + idx,
                    uri = Uri.parse(entry.uriString),
                    title = customTitle,
                    displayName = "${customTitle}.mp4",
                    durationMs = saved?.durationMs?.takeIf { it > 0L } ?: entry.durationMs,
                    sizeBytes = entry.sizeBytes,
                    dateAddedSec = entry.addedSec,
                    dateModifiedSec = entry.addedSec,
                    width = entry.width,
                    height = entry.height,
                    frameRate = entry.frameRate,
                    bucketId = entry.folderName.lowercase().replace(" ", "_"),
                    bucketName = entry.folderName,
                    path = entry.uriString,
                    mimeType = "video/mp4",
                    lastPositionMs = saved?.positionMs ?: 0L,
                    watchCount = saved?.watchCount ?: 0,
                    lastPlayedTimestamp = saved?.lastPlayedTimestamp ?: 0L,
                    isSampleStream = false,
                    explicitWatched = saved?.explicitWatched,
                    newThresholdSeconds = newThresholdSec
                )
            )
        }

        results
    }

    suspend fun importPickedVideo(uri: Uri, folderName: String = "Picked Videos"): VideoItem? = withContext(Dispatchers.IO) {
        try {
            var displayName = "Local_Video.mp4"
            var sizeBytes = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex >= 0) displayName = cursor.getString(nameIndex) ?: displayName
                    if (sizeIndex >= 0) sizeBytes = cursor.getLong(sizeIndex)
                }
            }
            var durationMs = 0L
            var width = 1920
            var height = 1080
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
                retriever.release()
            } catch (_: Exception) {
            }

            val title = displayName.substringBeforeLast('.')
            val nowSec = System.currentTimeMillis() / 1000L
            val entry = CustomStreamEntry(
                uriString = uri.toString(),
                title = title,
                folderName = folderName,
                durationMs = durationMs,
                width = width,
                height = height,
                frameRate = 60f,
                sizeBytes = sizeBytes,
                addedSec = nowSec
            )
            prefs.addCustomStream(entry)
            VideoItem(
                id = System.currentTimeMillis(),
                uri = uri,
                title = title,
                displayName = displayName,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                dateAddedSec = nowSec,
                dateModifiedSec = nowSec,
                width = width,
                height = height,
                frameRate = 60f,
                bucketId = folderName.lowercase().replace(" ", "_"),
                bucketName = folderName,
                path = uri.toString(),
                mimeType = "video/mp4",
                isSampleStream = false
            )
        } catch (_: Exception) {
            null
        }
    }

    fun groupIntoFolders(videos: List<VideoItem>, lastPlayedUri: String?): List<VideoFolder> {
        return videos
            .groupBy { it.bucketId to it.bucketName }
            .map { (bucketPair, folderVideos) ->
                val (bucketId, bucketName) = bucketPair
                val samplePath = folderVideos.firstOrNull()?.path?.substringBeforeLast('/')
                    ?: "/storage/emulated/0/$bucketName"
                VideoFolder(
                    bucketId = bucketId,
                    name = bucketName,
                    path = samplePath,
                    videos = folderVideos,
                    containsLastPlayed = lastPlayedUri != null && folderVideos.any { it.uri.toString() == lastPlayedUri }
                )
            }
    }

    fun sortVideos(videos: List<VideoItem>, field: SortField, order: SortOrder): List<VideoItem> {
        val comparator: Comparator<VideoItem> = when (field) {
            SortField.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            SortField.DATE -> compareBy { it.dateModifiedSec }
            SortField.PLAYED_TIME -> compareBy { it.lastPlayedTimestamp }
            SortField.STATUS -> compareBy { it.watchStatus.ordinal }
            SortField.LENGTH -> compareBy { it.durationMs }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.RESOLUTION -> compareBy { it.resolutionPixels }
            SortField.FRAME_RATE -> compareBy { it.frameRate }
            SortField.VIDEO_COUNT -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        }
        return if (order == SortOrder.OLDEST_FIRST) {
            videos.sortedWith(comparator)
        } else {
            videos.sortedWith(comparator.reversed())
        }
    }

    fun sortFolders(folders: List<VideoFolder>, field: SortField, order: SortOrder): List<VideoFolder> {
        val comparator: Comparator<VideoFolder> = when (field) {
            SortField.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy { it.newestModifiedSec }
            SortField.SIZE -> compareBy { it.totalSizeBytes }
            SortField.VIDEO_COUNT -> compareBy { it.videoCount }
            SortField.LENGTH -> compareBy { it.videos.sumOf { v -> v.durationMs } }
            SortField.PLAYED_TIME -> compareBy { it.videos.maxOfOrNull { v -> v.lastPlayedTimestamp } ?: 0L }
            else -> compareBy { it.videoCount }
        }
        return if (order == SortOrder.OLDEST_FIRST) {
            folders.sortedWith(comparator)
        } else {
            folders.sortedWith(comparator.reversed())
        }
    }
}
