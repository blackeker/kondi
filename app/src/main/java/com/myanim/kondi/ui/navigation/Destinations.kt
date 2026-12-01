package com.myanim.kondi.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object HomeDestination

@Serializable
object FavoritesDestination

@Serializable
object DownloadsDestination

@Serializable
object SettingsDestination

@Serializable
data class DetailDestination(val id: Int)

@Serializable
object StorageDestination

@Serializable
object HentaizmBrowseDestination

@Serializable
data class HentaizmDetailDestination(val url: String)

@Serializable
object AniziumBrowseDestination

@Serializable
data class AniziumDetailDestination(val animeId: String)

@Serializable
object HubDestination

@Serializable
data class YouTubeDestination(val initialUrl: String = "")

@Serializable
data class ProviderHomeDestination(val providerId: String)

@Serializable
data class ProviderDetailDestination(val providerId: String, val url: String)

@Serializable
object MainDestination

/**
 * İndirilmiş yerel videoyu uygulama içi oynatıcıda açar.
 * [path] dosya yolu (mutlak yol, file:// veya content://) olabilir.
 */
@Serializable
data class LocalPlayerDestination(
    val path: String,
    val title: String = "",
    val nextPath: String? = null,
    val nextTitle: String? = null
)

