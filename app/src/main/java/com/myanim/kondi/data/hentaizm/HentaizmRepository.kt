package com.myanim.kondi.data.hentaizm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HentaizmRepository {
    private val scraper = HentaizmScraper()

    companion object {
        private val hashToUrlMap = java.util.concurrent.ConcurrentHashMap<Int, String>()
        
        @Volatile
        private var instance: HentaizmRepository? = null

        fun getInstance(): HentaizmRepository {
            return instance ?: synchronized(this) {
                instance ?: HentaizmRepository().also { instance = it }
            }
        }
        
        fun getUrlFromHash(hash: Int): String? {
            return hashToUrlMap[hash]
        }
        
        fun registerHash(url: String) {
            hashToUrlMap[url.hashCode()] = url
        }
    }

    suspend fun getActiveDomain(): String = withContext(Dispatchers.IO) {
        scraper.getActiveDomain()
    }

    suspend fun getLatestEpisodes(page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        scraper.getLatestEpisodes(page)
    }

    suspend fun getCategoryItems(categoryName: String, page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        scraper.getCategoryItems(categoryName, page)
    }

    suspend fun search(query: String, page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        scraper.search(query, page)
    }

    suspend fun getAnimeDetails(url: String): HentaizmAnime? = withContext(Dispatchers.IO) {
        registerHash(url)
        scraper.getAnimeDetails(url)
    }

    suspend fun getVideoSources(episodeUrl: String): List<HentaizmSource> = withContext(Dispatchers.IO) {
        scraper.getVideoSources(episodeUrl)
    }

    fun getCategories(): List<Pair<String, String>> {
        return scraper.categories
    }
}
