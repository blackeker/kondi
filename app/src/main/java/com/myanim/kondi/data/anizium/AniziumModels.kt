package com.myanim.kondi.data.anizium

import java.io.Serializable

data class AniziumAnime(
    val id: String,
    val name: String,
    val poster: String?,
    val type: String = "series",
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val imdbPoint: Double? = null
) : Serializable

data class AniziumDetail(
    val id: String,
    val name: String,
    val detailsBanner: String?,
    val poster: String?,
    val overview: String?,
    val genres: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val type: String = "series",
    val imdbPoint: Double? = null,
    val seasons: List<AniziumSeason> = emptyList()
) : Serializable

data class AniziumSeason(
    val id: String,
    val name: String,
    val number: Int,
    val episodes: List<AniziumEpisode> = emptyList()
) : Serializable

data class AniziumEpisode(
    val id: String,
    val name: String,
    val number: Int,
    val overview: String? = null,
    val bannerLink: String? = null,
    val seasonNumber: Int = 1
) : Serializable

data class AniziumLatestEpisode(
    val id: String,
    val name: String,
    val poster: String?,
    val season: Int,
    val episode: Int
) : Serializable

data class AniziumSource(
    val label: String,
    val quality: String,
    val url: String,
    val type: String = "mp4",
    val platform: String = "backblaze"
) : Serializable

data class AniziumSubtitle(
    val label: String,
    val url: String
) : Serializable

data class AniziumStreamResult(
    val sources: List<AniziumSource>,
    val subtitles: List<AniziumSubtitle>
) : Serializable
