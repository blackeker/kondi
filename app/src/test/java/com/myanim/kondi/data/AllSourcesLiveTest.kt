package com.myanim.kondi.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import com.myanim.kondi.data.animecix.AnimecixRepository
import com.myanim.kondi.data.hentaizm.HentaizmRepository
import com.myanim.kondi.data.film.*
import com.myanim.kondi.data.youtube.YouTubeRepository
import com.myanim.kondi.data.doeda.DoedaScraper
import com.myanim.kondi.data.pornhub.PornhubScraper
import com.myanim.kondi.data.turkporno.TurkPornoScraper
import com.myanim.kondi.data.turkifsahub.TurkifsahubScraper
import com.myanim.kondi.data.turkifsalar.TurkIfsalarScraper
import com.myanim.kondi.data.provider.ProviderScraper

class AllSourcesLiveTest {

    data class SourceResult(
        val name: String,
        val category: String,
        val success: Boolean,
        val itemCount: Int = 0,
        val sampleTitle: String? = null,
        val durationMs: Long = 0,
        val error: String? = null
    )

    private val results = mutableListOf<SourceResult>()

    private inline fun testSource(name: String, category: String, timeoutMs: Long = 15000L, crossinline block: suspend () -> List<Any>) {
        val start = System.currentTimeMillis()
        try {
            val list = runBlocking {
                withTimeoutOrNull(timeoutMs) {
                    block()
                }
            }
            val duration = System.currentTimeMillis() - start
            if (list == null) {
                results.add(SourceResult(name, category, false, durationMs = duration, error = "Zaman aşımı ($timeoutMs ms)"))
            } else if (list.isEmpty()) {
                results.add(SourceResult(name, category, false, durationMs = duration, error = "0 sonuç döndü"))
            } else {
                val sample = list.firstOrNull()?.toString()?.take(60)
                results.add(SourceResult(name, category, true, list.size, sample, duration))
            }
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - start
            results.add(SourceResult(name, category, false, durationMs = duration, error = "${e.javaClass.simpleName}: ${e.message}"))
        }
    }

    @Test
    fun testAllSources() {
        println("\n=======================================================")
        println("       TÜM KONDİ KAYNAKLARI CANLI TEST BAŞLADI")
        println("=======================================================\n")

        // 1. ANIME
        testSource("AnimeciX", "Anime") {
            val repo = AnimecixRepository.getInstance()
            repo.getLatestEpisodes(1)
        }

        // 2. HENTAIZM
        testSource("Hentaizm", "Anime/Hentai") {
            val repo = HentaizmRepository.getInstance()
            repo.getLatestEpisodes(1)
        }

        // 3. YOUTUBE
        testSource("YouTube Arama", "Video") {
            val repo = YouTubeRepository()
            repo.searchVideos("anime trailer")
        }

        testSource("YouTube Öneriler", "Video") {
            val repo = YouTubeRepository()
            repo.getSuggestions("anime")
        }

        // 4. FİLM & DİZİ KAYNAKLARI
        testSource("HDFilmCehennemi", "Film/Dizi") {
            HDFilmCehennemiScraper.getPopularVideos(1)
        }

        testSource("Dizipal", "Film/Dizi") {
            DizipalScraper.getPopularVideos(1)
        }

        testSource("FullHDFilm", "Film/Dizi") {
            FullHDFilmScraper.getPopularVideos(1)
        }

        testSource("FilmMakinesi", "Film/Dizi") {
            FilmMakinesiScraper.getPopularVideos(1)
        }

        testSource("SezonlukDizi", "Film/Dizi") {
            SezonlukDiziScraper.getPopularVideos(1)
        }

        testSource("YabanciDizi", "Film/Dizi") {
            YabanciDiziScraper.getPopularVideos(1)
        }

        testSource("FilmModu", "Film/Dizi") {
            FilmModuScraper.getPopularVideos(1)
        }

        testSource("HDKore", "Film/Dizi") {
            HDKoreScraper.getPopularVideos(1)
        }

        // 5. YETİŞKİN / 18+ KAYNAKLAR
        testSource("Doeda", "18+") {
            DoedaScraper().getPopularVideos(1)
        }

        testSource("Pornhub", "18+") {
            PornhubScraper().getPopularVideos(1)
        }

        testSource("TurkPorno", "18+") {
            TurkPornoScraper().getPopularVideos(1)
        }

        testSource("TurkIfsaHub", "18+") {
            TurkifsahubScraper().getPopularVideos(1)
        }

        testSource("TurkIfsalar", "18+") {
            TurkIfsalarScraper().getPopularVideos(1)
        }

        // 6. DİĞER PROVIDERLAR (HdAbla, HentaizmManga, JavGuru)
        ProviderScraper.CONFIGS.forEach { (id, config) ->
            testSource(config.name, "Provider ($id)") {
                val scraper = ProviderScraper(config)
                scraper.getPopularVideos(1)
            }
        }

        // RAPORLAMA
        println("\n=======================================================")
        println("                   TEST SONUÇLARI")
        println("=======================================================")
        var passed = 0
        var failed = 0
        for (r in results) {
            val status = if (r.success) "✅ AKTİF" else "❌ BAŞARISIZ"
            val countInfo = if (r.success) "(${r.itemCount} içerik - ${r.durationMs}ms)" else "(${r.durationMs}ms)"
            val errInfo = if (r.error != null) " -> Hata: ${r.error}" else ""
            println(String.format("%-20s [%-12s] : %-12s %s%s", r.name, r.category, status, countInfo, errInfo))
            if (r.success) passed++ else failed++
        }
        println("=======================================================")
        println("TOPLAM: ${results.size} kaynak test edildi. Başarılı: $passed, Hatalı/Erişilemeyen: $failed")
        println("=======================================================\n")
    }
}
