package com.myanim.kondi.data.pornhub

import java.io.Serializable

data class PornhubVideo(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val duration: String? = null,
    val views: String? = null,
    val rating: String? = null
) : Serializable

data class PornhubDetail(
    val title: String,
    val url: String,
    val posterUrl: String?,
    val views: String? = null,
    val rating: String? = null,
    val duration: String? = null,
    val tags: List<String> = emptyList(),
    val description: String? = null,
    val sources: List<PornhubSource> = emptyList()
) : Serializable

data class PornhubSource(
    val name: String,
    val url: String,
    val quality: String? = null
) : Serializable

