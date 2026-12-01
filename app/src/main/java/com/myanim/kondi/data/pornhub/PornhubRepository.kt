package com.myanim.kondi.data.pornhub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PornhubRepository {
    private val scraper = PornhubScraper()

    companion object {
        private val hashToUrlMap = java.util.concurrent.ConcurrentHashMap<Int, String>()
        
        fun getUrlFromHash(hash: Int): String? {
            return hashToUrlMap[hash]
        }
        
        fun registerHash(url: String) {
            hashToUrlMap[url.hashCode()] = url
        }
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<PornhubVideo> = withContext(Dispatchers.IO) {
        scraper.getPopularVideos(page, categoryUrl)
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<PornhubVideo> = withContext(Dispatchers.IO) {
        scraper.searchVideos(query, page)
    }

    suspend fun getVideoDetails(url: String): PornhubDetail? = withContext(Dispatchers.IO) {
        registerHash(url)
        scraper.getVideoDetails(url)
    }

    val categories = listOf(
        "Featured" to "https://www.pornhub.com/video",
        "18-25" to "https://www.pornhub.com/categories/teen",
        "60FPS" to "https://www.pornhub.com/video?c=105",
        "Amateur" to "https://www.pornhub.com/video?c=3",
        "Anal" to "https://www.pornhub.com/video?c=35",
        "Asian" to "https://www.pornhub.com/video?c=1",
        "Babe" to "https://www.pornhub.com/categories/babe",
        "Big Ass" to "https://www.pornhub.com/video?c=4",
        "Brunette" to "https://www.pornhub.com/video?c=11",
        "Cosplay" to "https://www.pornhub.com/video?c=241",
        "Ebony" to "https://www.pornhub.com/video?c=17",
        "HD Porn" to "https://www.pornhub.com/hd",
        "Mature" to "https://www.pornhub.com/video?c=28",
        "MILF" to "https://www.pornhub.com/video?c=29"
    )
}

