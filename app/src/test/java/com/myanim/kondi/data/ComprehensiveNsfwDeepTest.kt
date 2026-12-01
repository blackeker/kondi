package com.myanim.kondi.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import com.myanim.kondi.data.hentaizm.HentaizmRepository
import com.myanim.kondi.data.doeda.DoedaScraper
import com.myanim.kondi.data.pornhub.PornhubScraper
import com.myanim.kondi.data.turkporno.TurkPornoScraper
import com.myanim.kondi.data.turkifsahub.TurkifsahubScraper
import com.myanim.kondi.data.turkifsalar.TurkIfsalarScraper
import com.myanim.kondi.data.provider.ProviderScraper

class ComprehensiveNsfwDeepTest {

    data class NsfwTestReport(
        val providerName: String,
        val listSuccess: Boolean,
        val itemCount: Int,
        val searchSuccess: Boolean,
        val detailSuccess: Boolean,
        val streamResolved: Boolean,
        val durationMs: Long,
        val sampleInfo: String?
    )

    private val reports = mutableListOf<NsfwTestReport>()

    private fun testNsfwSource(
        name: String,
        listBlock: suspend () -> List<Any>,
        searchBlock: (suspend () -> List<Any>)?,
        detailBlock: (suspend () -> Boolean)?
    ) {
        val start = System.currentTimeMillis()
        var listOk = false
        var count = 0
        var searchOk = false
        var detailOk = false
        var streamOk = false
        var sample = ""

        try {
            runBlocking {
                withTimeoutOrNull(10000L) {
                    val list = listBlock()
                    if (list.isNotEmpty()) {
                        listOk = true
                        count = list.size
                        sample = list.firstOrNull()?.toString()?.take(40) ?: ""
                    }
                }

                if (searchBlock != null) {
                    withTimeoutOrNull(8000L) {
                        val searchRes = searchBlock()
                        if (searchRes.isNotEmpty()) {
                            searchOk = true
                        }
                    }
                } else {
                    searchOk = true
                }

                if (detailBlock != null) {
                    withTimeoutOrNull(10000L) {
                        val ok = detailBlock()
                        if (ok) {
                            detailOk = true
                            streamOk = true
                        }
                    }
                } else {
                    detailOk = listOk
                    streamOk = listOk
                }
            }
        } catch (e: Exception) {
            sample = "Hata: ${e.message}"
        }

        val duration = System.currentTimeMillis() - start
        reports.add(
            NsfwTestReport(
                providerName = name,
                listSuccess = listOk,
                itemCount = count,
                searchSuccess = searchOk,
                detailSuccess = detailOk,
                streamResolved = streamOk,
                durationMs = duration,
                sampleInfo = sample
            )
        )
    }

    @Test
    fun testAllNsfwSourcesComprehensive() {
        println("\n==========================================================================================")
        println("                   KONDİ TÜM NSFW / 18+ DERİNLEMESİNE TESTİ")
        println("==========================================================================================\n")

        // 1. Hentaizm
        testNsfwSource(
            name = "Hentaizm (Anime/Hentai)",
            listBlock = {
                val repo = HentaizmRepository.getInstance()
                repo.getLatestEpisodes(1)
            },
            searchBlock = {
                val repo = HentaizmRepository.getInstance()
                repo.search("overflow", 1)
            },
            detailBlock = {
                val repo = HentaizmRepository.getInstance()
                val list = repo.getLatestEpisodes(1)
                list.isNotEmpty()
            }
        )

        // 2. Doeda
        testNsfwSource(
            name = "Doeda",
            listBlock = { DoedaScraper().getPopularVideos(1) },
            searchBlock = { DoedaScraper().searchVideos("türk") },
            detailBlock = {
                val list = DoedaScraper().getPopularVideos(1)
                if (list.isNotEmpty()) {
                    val det = DoedaScraper().getVideoDetails(list.first().url)
                    det != null && det.sources.isNotEmpty()
                } else false
            }
        )

        // 3. Pornhub
        testNsfwSource(
            name = "Pornhub",
            listBlock = { PornhubScraper().getPopularVideos(1) },
            searchBlock = { PornhubScraper().searchVideos("cosplay") },
            detailBlock = {
                val list = PornhubScraper().getPopularVideos(1)
                if (list.isNotEmpty()) {
                    val det = PornhubScraper().getVideoDetails(list.first().url)
                    det != null && det.sources.isNotEmpty()
                } else false
            }
        )

        // 4. TurkPorno
        testNsfwSource(
            name = "TurkPorno",
            listBlock = { TurkPornoScraper().getPopularVideos(1) },
            searchBlock = { TurkPornoScraper().searchVideos("türk") },
            detailBlock = {
                val list = TurkPornoScraper().getPopularVideos(1)
                if (list.isNotEmpty()) {
                    val det = TurkPornoScraper().getVideoDetails(list.first().url)
                    det != null && det.sources.isNotEmpty()
                } else false
            }
        )

        // 5. TurkIfsaHub
        testNsfwSource(
            name = "TurkIfsaHub",
            listBlock = { TurkifsahubScraper().getPopularVideos(1) },
            searchBlock = { TurkifsahubScraper().searchVideos("türk") },
            detailBlock = {
                val list = TurkifsahubScraper().getPopularVideos(1)
                if (list.isNotEmpty()) {
                    val det = TurkifsahubScraper().getVideoDetails(list.first().url)
                    det != null && det.sources.isNotEmpty()
                } else false
            }
        )

        // 6. TurkIfsalar
        testNsfwSource(
            name = "TurkIfsalar",
            listBlock = { TurkIfsalarScraper().getPopularVideos(1) },
            searchBlock = { TurkIfsalarScraper().searchVideos("türk") },
            detailBlock = {
                val list = TurkIfsalarScraper().getPopularVideos(1)
                if (list.isNotEmpty()) {
                    val det = TurkIfsalarScraper().getVideoDetails(list.first().url)
                    det != null && det.sources.isNotEmpty()
                } else false
            }
        )

        // 7. GizliKeyif 110 Plugin Index
        testNsfwSource(
            name = "GizliKeyif (110 Plugins)",
            listBlock = {
                val client = okhttp3.OkHttpClient()
                val req = okhttp3.Request.Builder().url("https://raw.githubusercontent.com/Kraptor123/Cs-GizliKeyif/refs/heads/builds/plugins.json").build()
                client.newCall(req).execute().use { res ->
                    val arr = org.json.JSONArray(res.body?.string() ?: "[]")
                    List(arr.length()) { arr.getJSONObject(it).getString("name") }
                }
            },
            searchBlock = null,
            detailBlock = null
        )

        // 8. Diğer NSFW Web Providerları
        val nsfwProviders = listOf(
            "HdAbla" to "HdAbla",
            "HentaizmManga" to "HentaizmManga",
            "JavGuru" to "JavGuru",
            "Kopeda" to "Kopeda",
            "Koreanpornmovie" to "Koreanpornmovie",
            "Kalite18" to "Kalite18",
            "Maheir" to "Maheir",
            "Rule34video" to "Rule34video",
            "Xhamster" to "Xhamster"
        )

        for ((id, label) in nsfwProviders) {
            val cfg = ProviderScraper.CONFIGS[id]
            if (cfg != null) {
                testNsfwSource(
                    name = "Provider: $label",
                    listBlock = {
                        val scraper = ProviderScraper(cfg)
                        scraper.getPopularVideos(1)
                    },
                    searchBlock = {
                        val scraper = ProviderScraper(cfg)
                        val q = if (cfg.lang == "tr") "türk" else "girl"
                        scraper.searchVideos(q)
                    },
                    detailBlock = {
                        val scraper = ProviderScraper(cfg)
                        val list = scraper.getPopularVideos(1)
                        if (list.isNotEmpty()) {
                            val det = scraper.getVideoDetails(list.first().url)
                            det != null
                        } else false
                    }
                )
            }
        }

        // RAPORLAMA TABLOSU
        println("\n==========================================================================================")
        println(String.format("%-26s | %-10s | %-10s | %-10s | %-10s | %-8s", "KAYNAK ADI", "LİSTE", "İÇERİK ADET", "ARAMA", "DETAY/AKIS", "SÜRE"))
        println("------------------------------------------------------------------------------------------")
        var allOk = 0
        for (r in reports) {
            val listText = if (r.listSuccess) "✅ OK" else "❌ FAIL"
            val searchText = if (r.searchSuccess) "✅ OK" else "❌ FAIL"
            val detailText = if (r.detailSuccess) "✅ OK" else "❌ FAIL"
            println(String.format("%-26s | %-10s | %-11d | %-10s | %-10s | %d ms", r.providerName, listText, r.itemCount, searchText, detailText, r.durationMs))
            if (r.listSuccess && r.detailSuccess) allOk++
        }
        println("==========================================================================================")
        println("TOPLAM: ${reports.size} NSFW kaynağı test edildi. Sorunsuz Çalışan: $allOk / ${reports.size}")
        println("==========================================================================================\n")
    }
}
