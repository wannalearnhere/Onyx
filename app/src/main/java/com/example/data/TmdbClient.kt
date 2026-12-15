package com.example.data

import com.example.model.TmdbMediaType
import com.example.model.TmdbMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Result of a TMDB metadata lookup.
 *
 * Failures are separated so transient outages stay retryable instead of turning into a
 * permanent "no match" for a file.
 */
sealed class TmdbLookupResult {
    data class Found(val metadata: TmdbMetadata) : TmdbLookupResult()

    /** TMDB replied but had no movie/TV match for the query. */
    data object NotFound : TmdbLookupResult()

    /** No API key is configured, so metadata lookups are turned off. */
    data object Disabled : TmdbLookupResult()

    /** The configured key was rejected; retrying will not help until the key changes. */
    data object AuthError : TmdbLookupResult()

    /** Timeout, connectivity problem, rate limit or server error. Safe to retry later. */
    data object NetworkError : TmdbLookupResult()
}

/**
 * Minimal TMDB v3 client.
 *
 * Authentication uses TMDB's public v3 `api_key` query parameter. This key is a public
 * client identifier, **not a secret** and **not a Bearer read-access token**; it may be
 * visible in an APK or in network traffic. The key is injected at build time and is never
 * hardcoded in source. When no key is configured the client reports [TmdbLookupResult.Disabled]
 * and the rest of the app keeps working normally.
 */
class TmdbClient(
    private val apiKey: String
) {
    private val baseUrl = "https://api.themoviedb.org/3/"
    private val posterBaseUrl = "https://image.tmdb.org/t/p/w500"
    private val backdropBaseUrl = "https://image.tmdb.org/t/p/w780"
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}]+")
    private val combiningMarksRegex = Regex("\\p{M}+")

    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    suspend fun searchMetadata(
        title: String,
        yearHint: Int? = null
    ): TmdbLookupResult = withContext(Dispatchers.IO) {
        val query = title.trim()
        if (!isConfigured) return@withContext TmdbLookupResult.Disabled
        if (query.isEmpty()) return@withContext TmdbLookupResult.NotFound

        var connection: HttpURLConnection? = null
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
            val url = URL(
                "${baseUrl}search/multi?api_key=$encodedKey" +
                    "&query=$encodedQuery&include_adult=false&language=en-US&page=1"
            )
            val activeConnection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            connection = activeConnection

            val code = activeConnection.responseCode
            when {
                code == HttpURLConnection.HTTP_OK -> {
                    val body = activeConnection.inputStream.bufferedReader().use { it.readText() }
                    parseSearchResponse(JSONObject(body), query, yearHint)
                }
                code == HttpURLConnection.HTTP_UNAUTHORIZED ||
                    code == HttpURLConnection.HTTP_FORBIDDEN -> TmdbLookupResult.AuthError
                code == 429 || code in 500..599 -> TmdbLookupResult.NetworkError
                code in 400..499 -> TmdbLookupResult.NotFound
                else -> TmdbLookupResult.NetworkError
            }
        } catch (_: Exception) {
            // Never log the API key or the full request URL.
            TmdbLookupResult.NetworkError
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseSearchResponse(
        root: JSONObject,
        query: String,
        yearHint: Int?
    ): TmdbLookupResult {
        val results = root.optJSONArray("results") ?: return TmdbLookupResult.NotFound
        val normalizedQuery = normalizeForMatch(query)

        var bestMetadata: TmdbMetadata? = null
        var bestScore = Int.MIN_VALUE

        for (index in 0 until results.length()) {
            val item = results.optJSONObject(index) ?: continue
            val mediaType = when (item.optString("media_type")) {
                "movie" -> TmdbMediaType.MOVIE
                "tv" -> TmdbMediaType.TV
                else -> continue // Skip people and unsupported result types.
            }
            val rawTitle = when (mediaType) {
                TmdbMediaType.MOVIE -> item.optionalString("title")
                TmdbMediaType.TV -> item.optionalString("name")
            }
            if (rawTitle.isNullOrBlank()) continue

            val rawDate = when (mediaType) {
                TmdbMediaType.MOVIE -> item.optionalString("release_date")
                TmdbMediaType.TV -> item.optionalString("first_air_date")
            }
            val releaseYear = rawDate?.take(4)?.toIntOrNull()

            val score = scoreCandidate(normalizedQuery, rawTitle, releaseYear, yearHint)
            if (bestMetadata == null || score > bestScore) {
                bestScore = score
                bestMetadata = item.toMetadata(mediaType, rawTitle, releaseYear)
            }
        }

        return if (bestMetadata != null && bestScore >= MIN_MATCH_SCORE) {
            TmdbLookupResult.Found(bestMetadata)
        } else {
            TmdbLookupResult.NotFound
        }
    }

    private fun scoreCandidate(
        normalizedQuery: String,
        candidateTitle: String,
        releaseYear: Int?,
        yearHint: Int?
    ): Int {
        val candidate = normalizeForMatch(candidateTitle)
        if (normalizedQuery.isEmpty() || candidate.isEmpty()) return 0

        var score = when {
            candidate == normalizedQuery -> 100
            candidate.startsWith(normalizedQuery) || normalizedQuery.startsWith(candidate) -> 70
            candidate.contains(normalizedQuery) || normalizedQuery.contains(candidate) -> 40
            else -> 0
        }

        if (yearHint != null && releaseYear != null) {
            val diff = abs(yearHint - releaseYear)
            score += when {
                diff == 0 -> 25
                diff == 1 -> 10
                diff <= 2 -> 2
                else -> -15
            }
        }
        return score
    }

    private fun normalizeForMatch(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed.lowercase(Locale.US)
            .replace(combiningMarksRegex, "")
            .replace(nonWordRegex, " ")
            .trim()
    }

    private fun JSONObject.toMetadata(
        mediaType: TmdbMediaType,
        title: String,
        releaseYear: Int?
    ): TmdbMetadata {
        val posterPath = optionalString("poster_path")
        val backdropPath = optionalString("backdrop_path")
        val rating = if (has("vote_average") && !isNull("vote_average")) {
            optDouble("vote_average").takeIf { !it.isNaN() }
        } else {
            null
        }
        val voteCount = if (has("vote_count") && !isNull("vote_count")) {
            optInt("vote_count").takeIf { it > 0 }
        } else {
            null
        }

        return TmdbMetadata(
            tmdbId = optInt("id"),
            mediaType = mediaType,
            title = title,
            releaseYear = releaseYear,
            rating = rating,
            voteCount = voteCount,
            overview = optionalString("overview"),
            posterUrl = posterPath?.let { "$posterBaseUrl$it" },
            backdropUrl = backdropPath?.let { "$backdropBaseUrl$it" }
        )
    }

    /** `optString` does not distinguish JSON null from the literal text "null". */
    private fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key)
        return value.takeIf { it.isNotBlank() && it != "null" }
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
        const val MIN_MATCH_SCORE = 40
    }
}
