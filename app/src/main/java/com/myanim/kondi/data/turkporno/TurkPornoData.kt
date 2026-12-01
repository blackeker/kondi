package com.myanim.kondi.data.turkporno

data class TurkPornoVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val score: String? = null,
    val duration: String? = null
)

data class TurkPornoSource(
    val name: String,
    val url: String,
    val quality: String? = "Default"
)

data class TurkPornoDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val description: String?,
    val year: Int?,
    val score: String?,
    val duration: Int?,
    val tags: List<String>,
    val actors: List<String>,
    val recommendations: List<TurkPornoVideo>,
    val sources: List<TurkPornoSource>
)

