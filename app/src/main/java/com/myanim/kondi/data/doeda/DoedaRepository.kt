package com.myanim.kondi.data.doeda

class DoedaRepository {
    private val scraper = DoedaScraper()

    val categories = listOf(
        "Ana Sayfa" to "https://www.doeda.one",
        "1080p" to "https://www.doeda.one/category/1080p-porno-one/",
        "Türbanlı" to "https://www.doeda.one/category/turbanli-sex/",
        "Türkçe Altyazılı" to "https://www.doeda.one/category/turkce-altyazili-tr/",
        "Aile" to "https://www.doeda.one/category/aile-pornos/",
        "Amatör" to "https://www.doeda.one/category/amator/",
        "Anal" to "https://www.doeda.one/category/anal/",
        "Anne" to "https://www.doeda.one/category/anne-olgun/",
        "Asyalı" to "https://www.doeda.one/category/asyali-cekik-gozlu/",
        "Bakire" to "https://www.doeda.one/category/bakire/",
        "Brazzers" to "https://www.doeda.one/category/brazzers-premium/",
        "Büyük Meme" to "https://www.doeda.one/category/buyuk-meme-gogus/",
        "Ensest" to "https://www.doeda.one/category/ensest-p/",
        "İfşa" to "https://www.doeda.one/category/ifsa-gizli/",
        "Lezbiyen" to "https://www.doeda.one/category/lezbiyen-leziz/",
        "Liseli" to "https://www.doeda.one/category/liseli/",
        "Milf" to "https://www.doeda.one/category/milf/",
        "Olgun" to "https://www.doeda.one/category/olgun/",
        "Oral" to "https://www.doeda.one/category/oral-porno/",
        "Pornhub" to "https://www.doeda.one/category/pornhub-premium/",
        "Yabancı" to "https://www.doeda.one/category/yabanci-p/"
    )

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null) = 
        scraper.getPopularVideos(page, categoryUrl)

    suspend fun searchVideos(query: String, page: Int = 1) = 
        scraper.searchVideos(query, page)

    suspend fun getVideoDetails(videoUrl: String) = 
        scraper.getVideoDetails(videoUrl)
}

