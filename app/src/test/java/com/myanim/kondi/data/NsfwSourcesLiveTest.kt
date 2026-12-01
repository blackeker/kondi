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
import com.myanim.kondi.data.gizlikeyif.GizliKeyifRepository
import com.myanim.kondi.data.provider.ProviderScraper

class NsfwSourcesLiveTest {

    data class SourceResult(
        val name: String,
        val success: Boolean,
        val itemCount: Int = 0,
        val sampleTitle: String? = null,
        val durationMs: Long = 0,
        val error: String? = null
    )

    private val results = mutableListOf<SourceResult>()

    private inline fun testSource(name: String, timeoutMs: Long = 12000L, crossinline block: suspend () -> List<Any>) {
        val start = System.currentTimeMillis()
        try {
            val list = runBlocking {
                withTimeoutOrNull(timeoutMs) {
                    block()
                }
            }
            val duration = System.currentTimeMillis() - start
            if (list == null) {
                results.add(SourceResult(name, false, durationMs = duration, error = "Zaman aşımı ($timeoutMs ms)"))
            } else if (list.isEmpty()) {
                results.add(SourceResult(name, false, durationMs = duration, error = "0 sonuç döndü"))
            } else {
                val sample = list.firstOrNull()?.toString()?.take(50)
                results.add(SourceResult(name, true, list.size, sample, duration))
            }
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - start
            results.add(SourceResult(name, false, durationMs = duration, error = "${e.javaClass.simpleName}: ${e.message}"))
        }
    }

    @Test
    fun testNsfwSources() {
        println("\n=======================================================")
        println("       KONDİ NSFW / 18+ KAYNAKLARI CANLI TESTİ")
        println("=======================================================\n")

        // 1. Hentaizm
        testSource("Hentaizm") {
            val repo = HentaizmRepository.getInstance()
            repo.getLatestEpisodes(1)
        }

        // 2. Doeda
        testSource("Doeda") {
            DoedaScraper().getPopularVideos(1)
        }

        // 3. Pornhub
        testSource("Pornhub") {
            PornhubScraper().getPopularVideos(1)
        }

        // 4. TurkPorno
        testSource("TurkPorno") {
            TurkPornoScraper().getPopularVideos(1)
        }

        // 5. TurkIfsaHub
        testSource("TurkIfsaHub") {
            TurkifsahubScraper().getPopularVideos(1)
        }

        // 6. TurkIfsalar
        testSource("TurkIfsalar") {
            TurkIfsalarScraper().getPopularVideos(1)
        }

        // 7. GizliKeyif eklenti listesi
        testSource("GizliKeyif (110 Plugin)") {
            val client = okhttp3.OkHttpClient()
            val req = okhttp3.Request.Builder().url("https://raw.githubusercontent.com/Kraptor123/Cs-GizliKeyif/refs/heads/builds/plugins.json").build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string() ?: ""
                val arr = org.json.JSONArray(body)
                List(arr.length()) { arr.getJSONObject(it).getString("name") }
            }
        }

        // 8. Diğer NSFW Provider Scrapers
        val nsfwProviderIds = listOf("HdAbla", "HentaizmManga", "JavGuru", "Kopeda", "Koreanpornmovie", "Kalite18", "Maheir", "Rule34video", "Xhamster")
        for (id in nsfwProviderIds) {
            val cfg = ProviderScraper.CONFIGS[id]
            if (cfg != null) {
                testSource("Provider: $id") {
                    val scraper = ProviderScraper(cfg)
                    scraper.getPopularVideos(1)
                }
            }
        }

        // RAPORLAMA
        println("\n=======================================================")
        println("               NSFW TEST SONUÇLARI")
        println("=======================================================")
        var passed = 0
        var failed = 0
        for (r in results) {
            val status = if (r.success) "✅ AKTİF" else "❌ BAŞARISIZ"
            val countInfo = if (r.success) "(${r.itemCount} içerik - ${r.durationMs}ms)" else "(${r.durationMs}ms)"
            val errInfo = if (r.error != null) " -> Hata: ${r.error}" else ""
            println(String.format("%-25s : %-12s %s%s", r.name, status, countInfo, errInfo))
            if (r.success) passed++ else failed++
        }
        println("=======================================================")
        println("TOPLAM: ${results.size} kaynak test edildi. Aktif: $passed, Erişilemeyen: $failed")
        println("=======================================================\n")
    }
}
