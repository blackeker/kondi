package com.myanim.kondi.data.gizlikeyif

import java.io.Serializable

data class GizliKeyifPlugin(
    val name: String,
    val internalName: String,
    val description: String,
    val url: String,
    val iconUrl: String?,
    val language: String = "tr",
    val authors: List<String> = emptyList(),
    val version: Int = 1,
    val tvTypes: List<String> = listOf("NSFW"),
    val category: String = "Tümü" // Yerli, Anime, Global, JAV, 3D
) : Serializable
