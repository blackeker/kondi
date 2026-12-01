package com.myanim.kondi.data.turkifsahub

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TurkifsahubScraper {
    companion object {
        private const val TAG = "TurkifsahubScraper"
        private val fallbackScraper by lazy { com.myanim.kondi.data.turkifsalar.TurkIfsalarScraper() }
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<TurkifsahubVideo> = withContext(Dispatchers.IO) {
        try {
            fallbackScraper.getPopularVideos(page, categoryUrl).map {
                TurkifsahubVideo(
                    title = it.title,
                    url = it.url,
                    posterUrl = it.posterUrl
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching Turkifsahub videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<TurkifsahubVideo> = withContext(Dispatchers.IO) {
        try {
            fallbackScraper.searchVideos(query, page).map {
                TurkifsahubVideo(
                    title = it.title,
                    url = it.url,
                    posterUrl = it.posterUrl
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error searching Turkifsahub: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): TurkifsahubDetail? = withContext(Dispatchers.IO) {
        try {
            val d = fallbackScraper.getVideoDetails(videoUrl) ?: return@withContext null
            TurkifsahubDetail(
                title = d.title,
                url = d.url,
                posterUrl = d.posterUrl,
                description = d.description,
                actor = null,
                tags = emptyList(),
                sources = d.sources.map { TurkifsahubSource(it.name, it.url, it.quality) }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error getting Turkifsahub details: ${e.message}", e)
            null
        }
    }
}
