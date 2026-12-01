package com.myanim.kondi.data.youtube

import java.io.Serializable

data class YouTubeVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val channelAvatarUrl: String? = null,
    val duration: String? = null,
    val viewCount: String? = null,
    val uploadDate: String? = null,
    val thumbnailUrl: String = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
) : Serializable {
    val watchUrl: String
        get() = "https://www.youtube.com/watch?v=$id"
}

enum class QualityType {
    AUDIO,
    VIDEO
}

data class YouTubeDownloadOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val qualityType: QualityType,
    val formatString: String,
    val extension: String,
    val badge: String,
    val isAudioOnly: Boolean = false
)
