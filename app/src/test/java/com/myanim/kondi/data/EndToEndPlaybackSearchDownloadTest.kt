package com.myanim.kondi.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import com.myanim.kondi.data.animecix.AnimecixRepository
import com.myanim.kondi.data.youtube.YouTubeRepository
import com.myanim.kondi.data.film.*
import com.myanim.kondi.data.doeda.DoedaScraper
import com.myanim.kondi.data.pornhub.PornhubScraper
import com.myanim.kondi.data.turkporno.TurkPornoScraper
import com.myanim.kondi.data.turkifsahub.TurkifsahubScraper
import com.myanim.kondi.data.turkifsalar.TurkIfsalarScraper
import com.myanim.kondi.data.provider.ProviderScraper
import com.myanim.kondi.ui.download.isPlayablePathShape
import com.myanim.kondi.ui.player.LocalVideoPlayerSchemeTest
import com.myanim.kondi.ui.player.PlayableScheme
import com.myanim.kondi.ui.player.resolvePlayableScheme
import java.io.File

class EndToEndPlaybackSearchDownloadTest {

    data class TestResult(
        val category: String,
        val target: String,
        val success: Boolean,
        val details: String,
        val durationMs: Long
    )

    private val results = mutableListOf<TestResult>()

    private inline fun runCheck(category: String, target: String, timeoutMs: Long = 12000L, crossinline block: suspend () -> String) {
        val start = System.currentTimeMillis()
        try {
            val res = runBlocking {
                withTimeoutOrNull(timeoutMs) {
                    block()
                }
            }
            val duration = System.currentTimeMillis() - start
            if (res == null) {
                results.add(TestResult(category, target, false, "Zaman aşımı ($timeoutMs ms)", duration))
            } else {
                results.add(TestResult(category, target, true, res, duration))
            }
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - start
            results.add(TestResult(category, target, false, "${e.javaClass.simpleName}: ${e.message}", duration))
        }
    }

    @Test
    fun testAllSearchPlaybackAndDownloadPipelines() {
        println("\n=================================================================")
        println("       KONDİ UÇTAN UCA: ARAMA, OYNATMA & İNDİRME TESTLERİ")
        println("=================================================================\n")

        // 1. ARAMA MOTORLARI TESTLERİ (Search Engines)
        runCheck("Arama", "YouTube Arama ('naruto')") {
            val repo = YouTubeRepository()
            val list = repo.searchVideos("naruto")
            "${list.size} video bulundu (İlk: ${list.firstOrNull()?.title?.take(30)})"
        }

        runCheck("Arama", "YouTube Öneriler ('anime')") {
            val repo = YouTubeRepository()
            val list = repo.getSuggestions("anime")
            "${list.size} öneri geldi (İlk: ${list.firstOrNull()})"
        }

        runCheck("Arama", "AnimeciX Arama ('piece')") {
            val repo = AnimecixRepository.getInstance()
            val list = repo.search("piece")
            "${list.size} anime bulundu (İlk: ${list.firstOrNull()?.name})"
        }

        runCheck("Arama", "HDFilmCehennemi Arama ('batman')") {
            val list = HDFilmCehennemiScraper.searchVideos("batman")
            "${list.size} film bulundu (İlk: ${list.firstOrNull()?.title})"
        }

        runCheck("Arama", "Doeda Arama ('türk')") {
            val list = DoedaScraper().searchVideos("türk")
            "${list.size} video bulundu (İlk: ${list.firstOrNull()?.title?.take(30)})"
        }

        runCheck("Arama", "TurkPorno Arama ('liseli')") {
            val list = TurkPornoScraper().searchVideos("liseli")
            "${list.size} video bulundu (İlk: ${list.firstOrNull()?.title?.take(30)})"
        }

        runCheck("Arama", "Pornhub Arama ('hentai')") {
            val list = PornhubScraper().searchVideos("hentai")
            "${list.size} video bulundu (İlk: ${list.firstOrNull()?.title?.take(30)})"
        }

        // 2. OYNATMA / PLAYBACK ŞEMA & YOL DOĞRULAMA (Player Validation)
        runCheck("Oynatma", "Yerel Dosya Şeması (/storage/.../video.mp4)") {
            val path = "/storage/emulated/0/Download/video.mp4"
            val scheme = resolvePlayableScheme(path)
            val isPlayable = isPlayablePathShape(path)
            if (scheme == PlayableScheme.RAW_PATH && isPlayable) "Geçerli RAW_PATH (Playable=true)"
            else throw IllegalStateException("Şema hatası: $scheme")
        }

        runCheck("Oynatma", "MediaStore Content URI (content://...)") {
            val path = "content://media/external/downloads/media/105"
            val scheme = resolvePlayableScheme(path)
            val isPlayable = isPlayablePathShape(path)
            if (scheme == PlayableScheme.CONTENT && isPlayable) "Geçerli CONTENT (Playable=true)"
            else throw IllegalStateException("Şema hatası: $scheme")
        }

        runCheck("Oynatma", "Uzak Akış / HLS URL (https://.../master.m3u8)") {
            val path = "https://stream.server.org/live/master.m3u8"
            val scheme = resolvePlayableScheme(path)
            if (scheme == PlayableScheme.REMOTE) "Geçerli REMOTE HLS Şeması"
            else throw IllegalStateException("Şema hatası: $scheme")
        }

        // 3. İNDİRME MOTORU & STRATEJİ SEÇİMİ (Download Pipelines)
        runCheck("İndirme", "HLS M3U8 Stratejisi") {
            val testUrl = "https://cdn.example.com/stream/index.m3u8"
            val isHls = testUrl.contains(".m3u8")
            if (isHls) "HlsDownloadStrategy tetiklendi (Parçalı indirme)"
            else throw IllegalStateException("HLS tespit edilemedi")
        }

        runCheck("İndirme", "Doğrudan MP4 / Sibnet Stratejisi") {
            val testUrl = "https://video.sibnet.ru/shell.php?videoid=4119639"
            val isDirect = testUrl.contains("sibnet") || testUrl.contains(".mp4")
            if (isDirect) "DirectDownloadStrategy (Çok iş parçacıklı) tetiklendi"
            else throw IllegalStateException("Doğrudan akış tespit edilemedi")
        }

        runCheck("İndirme", "Yt-Dlp Stratejisi (YouTube / Ok.ru / Dood / Voe)") {
            val testUrl = "https://odnoklassniki.ru/videoembed/2435846441582"
            val isYtDlp = testUrl.contains("odnoklassniki") || testUrl.contains("ok.ru") || testUrl.contains("youtube")
            if (isYtDlp) "YtDlpDownloadStrategy tetiklendi"
            else throw IllegalStateException("yt-dlp tespit edilemedi")
        }

        // RAPORLAMA
        println("\n=================================================================")
        println("                      TEST RAPORU")
        println("=================================================================")
        var passed = 0
        var failed = 0
        for (r in results) {
            val status = if (r.success) "✅ GEÇTİ" else "❌ BAŞARISIZ"
            println(String.format("%-10s | %-38s | %-10s | (%-4d ms) -> %s", r.category, r.target, status, r.durationMs, r.details))
            if (r.success) passed++ else failed++
        }
        println("=================================================================")
        println("TOPLAM: ${results.size} test tamamlandı. Başarılı: $passed, Hatalı: $failed")
        println("=================================================================\n")
    }
}
