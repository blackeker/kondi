package com.myanim.kondi.data.turkifsalar

data class TurkIfsalarVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val score: String? = null,
    val duration: String? = null
)

data class TurkIfsalarSource(
    val name: String,
    val url: String,
    val quality: String? = "Default"
)

data class TurkIfsalarDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val description: String?,
    val recommendations: List<TurkIfsalarVideo>,
    val sources: List<TurkIfsalarSource>
)

