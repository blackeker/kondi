package com.myanim.kondi.data.turkifsahub

class TurkifsahubRepository {
    private val scraper = TurkifsahubScraper()

    val categories = listOf(
        "Ana Sayfa" to "https://turkifsahub.com",
        "Amatör" to "https://turkifsahub.com/kategoriler/amatör",
        "Anal" to "https://turkifsahub.com/kategoriler/anal",
        "Cuckold" to "https://turkifsahub.com/kategoriler/cuckold",
        "Genç" to "https://turkifsahub.com/kategoriler/genç",
        "Grup" to "https://turkifsahub.com/kategoriler/grup",
        "Konulu" to "https://turkifsahub.com/kategoriler/konulu",
        "Konuşmalı" to "https://turkifsahub.com/kategoriler/konuşmalı",
        "Lezbiyen" to "https://turkifsahub.com/kategoriler/lezbiyen",
        "Mastürbasyon" to "https://turkifsahub.com/kategoriler/mastürbasyon",
        "Milf" to "https://turkifsahub.com/kategoriler/milf",
        "Sahibe" to "https://turkifsahub.com/kategoriler/sahibe",
        "Şişman" to "https://turkifsahub.com/kategoriler/şişman",
        "Türbanlı" to "https://turkifsahub.com/kategoriler/türbanlı",
        "Vip" to "https://turkifsahub.com/kategoriler/vip",
        "Zenci" to "https://turkifsahub.com/kategoriler/zenci"
    )

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null) = 
        scraper.getPopularVideos(page, categoryUrl)

    suspend fun searchVideos(query: String, page: Int = 1) = 
        scraper.searchVideos(query, page)

    suspend fun getVideoDetails(videoUrl: String) = 
        scraper.getVideoDetails(videoUrl)
}

