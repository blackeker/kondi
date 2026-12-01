package com.myanim.kondi.data.turkifsahub

data class TurkifsahubVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val duration: String? = null,
    val views: String? = null,
    val rating: String? = null
)

data class TurkifsahubSource(
    val name: String,
    val url: String,
    val quality: String? = "Default"
)

data class TurkifsahubDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val description: String?,
    val actor: String?,
    val tags: List<String>,
    val sources: List<TurkifsahubSource>
)

