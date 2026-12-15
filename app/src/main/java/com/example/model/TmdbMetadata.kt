package com.example.model

import androidx.compose.runtime.Immutable

enum class TmdbMediaType {
    MOVIE,
    TV
}

@Immutable
data class TmdbMetadata(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val releaseYear: Int? = null,
    val rating: Double? = null,
    val voteCount: Int? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null
)
