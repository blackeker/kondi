package com.myanim.kondi.data.turkifsalar

class TurkIfsalarRepository {
    private val scraper = TurkIfsalarScraper()

    val categories = listOf(
        "Türk İfşa" to "https://turkifsalar2.site/kategori/turk-ifsa",
        "Amatör" to "https://turkifsalar2.site/kategori/amator",
        "Onlyfans" to "https://turkifsalar2.site/kategori/onlyfans",
        "Fenomen İfşa" to "https://turkifsalar2.site/kategori/fenomen-ifsa",
        "Tango & Canlı Yayın" to "https://turkifsalar2.site/kategori/tango-canli-yayin",
        "Genç" to "https://turkifsalar2.site/kategori/genc",
        "Türbanlı" to "https://turkifsalar2.site/kategori/turbanli",
        "Türk Çift" to "https://turkifsalar2.site/kategori/turk-cift",
        "Ev Yapımı" to "https://turkifsalar2.site/kategori/ev-yapimi",
        "Ev Hanımı" to "https://turkifsalar2.site/kategori/ev-hanimi",
        "Solo" to "https://turkifsalar2.site/kategori/solo",
        "Milf" to "https://turkifsalar2.site/kategori/milf",
        "Olgun" to "https://turkifsalar2.site/kategori/olgun",
        "Büyük Kalça" to "https://turkifsalar2.site/kategori/buyuk-kalca",
        "Büyük Göğüs" to "https://turkifsalar2.site/kategori/buyuk-gogus",
        "Esmer" to "https://turkifsalar2.site/kategori/esmer",
        "Sarışın" to "https://turkifsalar2.site/kategori/sarisin",
        "Dolgun" to "https://turkifsalar2.site/kategori/dolgun",
        "Sakso" to "https://turkifsalar2.site/kategori/sakso",
        "Anal" to "https://turkifsalar2.site/kategori/anal",
        "Hardcore" to "https://turkifsalar2.site/kategori/hardcore",
        "Masturbasyon" to "https://turkifsalar2.site/kategori/masturbasyon",
        "Lezbiyen" to "https://turkifsalar2.site/kategori/lezbiyen",
        "Cuckold" to "https://turkifsalar2.site/kategori/cuckold",
        "Hotwife" to "https://turkifsalar2.site/kategori/hotwife",
        "BBC" to "https://turkifsalar2.site/kategori/bbc",
        "Aldatan" to "https://turkifsalar2.site/kategori/aldatan",
        "Swinger" to "https://turkifsalar2.site/kategori/swinger",
        "Gizli Çekim" to "https://turkifsalar2.site/kategori/gizli-cekim",
        "Masaj" to "https://turkifsalar2.site/kategori/masaj"
    )

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null) =
        scraper.getPopularVideos(page, categoryUrl)

    suspend fun searchVideos(query: String, page: Int = 1) =
        scraper.searchVideos(query, page)

    suspend fun getVideoDetails(videoUrl: String) =
        scraper.getVideoDetails(videoUrl)
}

