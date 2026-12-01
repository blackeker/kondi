package com.myanim.kondi.data.turkporno

class TurkPornoRepository {
    private val scraper = TurkPornoScraper()

    val categories = listOf(
        "Popüler" to "https://turkporno129.cfd/?filter=popular",
        "Amatör Porno" to "https://turkporno129.cfd/tag/amator-porno/",
        "Genç Porno" to "https://turkporno129.cfd/tag/genc-porno/",
        "ifşa Alemi" to "https://turkporno129.cfd/tag/ifsa-alemi/",
        "Konuşmalı Porno" to "https://turkporno129.cfd/tag/konusmali-porno/",
        "Mastürbasyon" to "https://turkporno129.cfd/tag/masturbasyon/",
        "Milf Porno" to "https://turkporno129.cfd/tag/milf-porno/",
        "Türk ifşa" to "https://turkporno129.cfd/tag/turk-ifsa/",
        "Türk Sakso" to "https://turkporno129.cfd/tag/turk-sakso/",
        "VIP ifşa" to "https://turkporno129.cfd/tag/vip-ifsa/",
        "Youtube" to "https://turkporno129.cfd/tag/youtube/",
        "Antarism" to "https://turkporno129.cfd/actor/antarism/",
        "Athelina" to "https://turkporno129.cfd/actor/athelina/",
        "Ayşe Elbi" to "https://turkporno129.cfd/actor/ayse-elbi/",
        "Açelya" to "https://turkporno129.cfd/actor/acelya/",
        "Berfe Ece Talin" to "https://turkporno129.cfd/actor/berfe-ece-talin/",
        "Biricik" to "https://turkporno129.cfd/actor/biricik/",
        "Cerhawk" to "https://turkporno129.cfd/actor/cerhawk/",
        "Damla Özden" to "https://turkporno129.cfd/actor/damla-ozden/",
        "DilaMete" to "https://turkporno129.cfd/actor/dilamete/",
        "Emine Coşkun" to "https://turkporno129.cfd/actor/emine-coskun/",
        "Fatma ile Her Telden" to "https://turkporno129.cfd/actor/fatma-ile-her-telden/",
        "HeraandPoseidon" to "https://turkporno129.cfd/actor/heraandposeidon/"
    )

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null) =
        scraper.getPopularVideos(page, categoryUrl)

    suspend fun searchVideos(query: String, page: Int = 1) =
        scraper.searchVideos(query, page)

    suspend fun getVideoDetails(videoUrl: String) =
        scraper.getVideoDetails(videoUrl)
}

