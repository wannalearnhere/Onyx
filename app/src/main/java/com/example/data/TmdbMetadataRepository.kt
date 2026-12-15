package com.example.data

import com.example.model.TmdbMetadata
import com.example.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

/**
 * Turns a local file name into a safe TMDB search query.
 *
 * Only the file name is ever used. Folder names, vault paths and other library context are
 * never handed to this cleaner, so they can never be sent to TMDB.
 */
internal object TmdbQueryCleaner {

    data class Query(val title: String, val yearHint: Int?)

    private val yearRegex = Regex("""(?<!\d)((?:19|20)\d{2})(?!\d)""")
    private val bracketRegex = Regex("""[\[\(\{][^\]\)\}]*[\]\)\}]""")
    private val separatorRegex = Regex("""[._]+""")
    private val whitespaceRegex = Regex("""\s+""")
    private val resolutionRegex = Regex("""^\d{3,4}[pi]$""")
    private val codecRegex = Regex("""^[xh]26[45]$""")
    private val seasonEpisodeRegex = Regex("""^s\d{1,2}(e\d{1,3})?$""")
    private val episodeOnlyRegex = Regex("""^e\d{1,3}$""")
    private val crossEpisodeRegex = Regex("""^\d{1,2}x\d{2,3}$""")

    private val releaseTags = setOf(
        "4k", "8k", "uhd", "hdr", "hdr10", "hdr10plus", "dv", "dolby", "dolbyvision", "vision",
        "atmos", "truehd", "dts", "dtshd", "ac3", "eac3", "aac", "ddp", "dd", "flac", "mp3", "opus",
        "bluray", "blu", "ray", "brrip", "bdrip", "bdremux", "remux", "webrip", "webdl", "web",
        "hdtv", "pdtv", "dvdrip", "dvd", "hdrip", "cam", "ts", "tc", "scr", "screener", "r5",
        "xvid", "divx", "10bit", "8bit",
        "proper", "repack", "internal", "extended", "remastered", "uncut", "unrated",
        "directors", "director", "cut", "theatrical", "imax", "limited",
        "multi", "dual", "audio", "subs", "sub", "subbed", "dubbed", "dub"
    )

    fun build(fileName: String): Query {
        var base = fileName.substringAfterLast('/').substringAfterLast('\\')
        base = stripExtension(base)
        base = base.replace(separatorRegex, " ").trim()

        val yearMatch = yearRegex.findAll(base).lastOrNull()
        var year: Int? = null
        if (yearMatch != null) {
            val before = base.substring(0, yearMatch.range.first).trim()
            val after = base.substring(yearMatch.range.last + 1).trim()
            val candidateYear = yearMatch.groupValues[1].toIntOrNull()
            // A leading year is usually part of the title (e.g. "1917", "2001 A Space Odyssey"),
            // and far-future numbers are titles too (e.g. "Blade Runner 2049").
            if ((before.isNotEmpty() || after.isEmpty()) &&
                candidateYear != null &&
                isPlausibleReleaseYear(candidateYear)
            ) {
                year = candidateYear
                base = (before + " " + after).trim()
            }
        }

        base = base.replace(bracketRegex, " ")

        val titleTokens = ArrayList<String>()
        for (rawToken in base.split(whitespaceRegex)) {
            val token = rawToken.trim('-', '–', '—', ',', ':', ';', '!', '?', '\'', '"')
            if (token.isEmpty()) continue
            val normalized = token.lowercase(Locale.US)
            if (isReleaseToken(normalized)) break
            titleTokens.add(token)
        }

        val title = titleTokens
            .joinToString(" ")
            .trim()
            .trim('-', ' ', '.', ',', ':', ';', '_')
            .replace(whitespaceRegex, " ")

        return Query(title = title, yearHint = year)
    }

    private fun stripExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        if (lastDot <= 0 || lastDot == fileName.lastIndex) return fileName
        val extension = fileName.substring(lastDot + 1)
        // Only strip plausible media extensions (mp4, mkv, avi, ...), never a title fragment.
        return if (extension.length in 1..5 && extension.all { it.isLetter() }) {
            fileName.substring(0, lastDot)
        } else {
            fileName
        }
    }

    private fun isReleaseToken(token: String): Boolean {
        val compact = token.replace("-", "")
        if (token in releaseTags || compact in releaseTags) return true
        if (isTechnicalToken(token)) return true

        // Handle names like "WEB-DL" or "x264-GROUP" without breaking "Spider-Man".
        val firstSegment = token.substringBefore('-')
        if (firstSegment != token) {
            if (firstSegment in releaseTags || isTechnicalToken(firstSegment)) return true
        }
        return false
    }

    private fun isTechnicalToken(token: String): Boolean {
        return resolutionRegex.matches(token) ||
            codecRegex.matches(token) ||
            seasonEpisodeRegex.matches(token) ||
            episodeOnlyRegex.matches(token) ||
            crossEpisodeRegex.matches(token)
    }

    private fun isPlausibleReleaseYear(value: Int): Boolean {
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        return value in 1900..(currentYear + 1)
    }
}

/**
 * Coordinates TMDB lookups and the persistent [TmdbMetadataCache].
 *
 * The repository is deliberately conservative:
 *  - it never runs when the user-facing opt-in is off,
 *  - it only looks at public, local, non-vault videos (the caller supplies that predicate),
 *  - it only ever searches with the local file name, never folder names,
 *  - network/auth failures are not cached, so they stay retryable.
 */
class TmdbMetadataRepository(
    private val client: TmdbClient,
    private val cache: TmdbMetadataCache,
    private val isEnabled: () -> Boolean
) {

    suspend fun loadCache() {
        cache.load()
    }

    fun cacheKey(video: VideoItem): String {
        val query = TmdbQueryCleaner.build(querySource(video))
        return buildString {
            append(video.uri)
            append('|')
            append(video.sizeBytes)
            append('|')
            append(video.dateModifiedSec)
            append('|')
            append(query.title.lowercase(Locale.US))
        }
    }

    /** Metadata already on disk for the supplied videos, keyed by URI string. */
    fun cachedMetadataMap(
        videos: List<VideoItem>,
        isEligible: (VideoItem) -> Boolean
    ): Map<String, TmdbMetadata> {
        if (videos.isEmpty()) return emptyMap()
        val result = HashMap<String, TmdbMetadata>()
        for (video in videos) {
            if (!isEligible(video)) continue
            val metadata = cache.getMetadata(cacheKey(video)) ?: continue
            result[video.uri.toString()] = metadata
        }
        return result
    }

    /**
     * Fetches missing metadata in small batches and reports results through [onBatch].
     * [onBatch] may be invoked more than once and from a background dispatcher.
     */
    suspend fun enrich(
        videos: List<VideoItem>,
        isEligible: (VideoItem) -> Boolean,
        onBatch: (Map<String, TmdbMetadata>) -> Unit
    ) {
        if (videos.isEmpty() || !isEnabled() || !client.isConfigured) return

        cache.load()

        val seenUris = HashSet<String>()
        val pending = ArrayList<PendingLookup>()
        val cachedHits = HashMap<String, TmdbMetadata>()

        for (video in videos) {
            if (!isEligible(video)) continue
            val uriString = video.uri.toString()
            if (!seenUris.add(uriString)) continue

            val key = cacheKey(video)
            val cached = cache.get(key)
            if (cached != null) {
                cached.metadata?.let { cachedHits[uriString] = it }
                continue
            }

            val query = TmdbQueryCleaner.build(querySource(video))
            if (!isSensibleQuery(query.title)) continue
            pending.add(PendingLookup(key, uriString, query))
        }

        if (cachedHits.isNotEmpty()) onBatch(cachedHits)
        if (pending.isEmpty()) return

        withContext(Dispatchers.IO) {
            for (chunk in pending.chunked(MAX_CONCURRENT_REQUESTS)) {
                if (!isEnabled()) return@withContext

                val batchResults = coroutineScope {
                    chunk.map { lookup ->
                        async {
                            when (val result = client.searchMetadata(lookup.query.title, lookup.query.yearHint)) {
                                is TmdbLookupResult.Found -> {
                                    cache.putSuccess(lookup.cacheKey, result.metadata)
                                    lookup.uriString to result.metadata
                                }

                                TmdbLookupResult.NotFound -> {
                                    cache.putNotFound(lookup.cacheKey)
                                    null
                                }

                                // Disabled/AuthError/NetworkError: do not cache, retry on a later pass.
                                TmdbLookupResult.Disabled,
                                TmdbLookupResult.AuthError,
                                TmdbLookupResult.NetworkError -> null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }

                if (batchResults.isNotEmpty()) {
                    onBatch(batchResults.toMap())
                }
                cache.persist()
            }
        }
    }

    private fun querySource(video: VideoItem): String {
        // Prefer the file name; fall back to the display title only when no file name exists.
        return video.displayName.takeIf { it.isNotBlank() }
            ?: video.title.takeIf { it.isNotBlank() }
            ?: video.path
    }

    /**
     * Skips queries that cannot be real titles. This keeps camera dumps such as
     * "VID 20231215 123456" and generic names like "video" from ever being sent to TMDB.
     */
    private fun isSensibleQuery(title: String): Boolean {
        if (title.length < 2) return false
        if (title.count { it.isLetter() } < 2) return false
        if (TIMESTAMP_REGEX.containsMatchIn(title)) return false
        return title.lowercase(Locale.US) !in GENERIC_NAMES
    }

    private data class PendingLookup(
        val cacheKey: String,
        val uriString: String,
        val query: TmdbQueryCleaner.Query
    )

    private companion object {
        const val MAX_CONCURRENT_REQUESTS = 4
        val TIMESTAMP_REGEX = Regex("""\d{6,}""")
        val GENERIC_NAMES = setOf(
            "video", "movie", "clip", "vid", "img", "recording", "untitled", "new", "final"
        )
    }
}
