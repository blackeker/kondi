package com.myanim.kondi.data.hentaizm

import java.io.Serializable

data class HentaizmAnime(
    val title: String,
    val url: String,
    val poster: String?,
    val description: String?,
    val year: Int?,
    val tags: List<String>?,
    val episodes: List<HentaizmEpisode>
) : Serializable

data class HentaizmEpisode(
    val name: String,
    val url: String,
    val episodeNumber: Int
) : Serializable

data class HentaizmVideo(
    val title: String,
    val url: String,
    val posterUrl: String?
) : Serializable

data class HentaizmSource(
    val name: String,
    val url: String,
    val quality: String? = null
) : Serializable
