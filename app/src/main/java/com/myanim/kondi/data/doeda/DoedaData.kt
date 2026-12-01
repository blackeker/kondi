package com.myanim.kondi.data.doeda

data class DoedaVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val duration: String? = null,
    val views: String? = null,
    val rating: String? = null
)

data class DoedaSource(
    val name: String,
    val url: String,
    val quality: String? = "Default"
)

data class DoedaDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val description: String?,
    val year: Int?,
    val tags: List<String>,
    val sources: List<DoedaSource>
)

