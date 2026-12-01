package com.myanim.kondi.data.provider

import java.io.Serializable

data class ProviderVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val duration: String? = null,
    val views: String? = null,
    val rating: String? = null
) : Serializable

data class ProviderSource(
    val name: String,
    val url: String,
    val quality: String? = "Default"
) : Serializable

data class ProviderDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val description: String?,
    val year: Int?,
    val tags: List<String>,
    val sources: List<ProviderSource>
) : Serializable

data class ProviderConfig(
    val id: String,
    val name: String,
    val mainUrl: String,
    val lang: String,
    val gridSelector: String,
    val titleSelector: String,
    val posterSelector: String,
    val hrefSelector: String,
    val searchUrlTemplate: String,
    val detailTitleSelector: String,
    val detailPosterSelector: String,
    val detailPlotSelector: String,
    val categoryUrlTemplate: String? = null
) : Serializable

