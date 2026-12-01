package com.myanim.kondi.data.provider

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

import com.myanim.kondi.data.doeda.DoedaScraper
import com.myanim.kondi.data.pornhub.PornhubScraper
import com.myanim.kondi.data.turkifsahub.TurkifsahubScraper
import com.myanim.kondi.data.turkifsalar.TurkIfsalarScraper
import com.myanim.kondi.data.turkporno.TurkPornoScraper
import com.myanim.kondi.data.film.*

class ProviderScraper(val config: ProviderConfig) {
    private val doedaScraper by lazy { DoedaScraper() }
    private val pornhubScraper by lazy { PornhubScraper() }
    private val turkifsahubScraper by lazy { TurkifsahubScraper() }
    private val turkifsalarScraper by lazy { TurkIfsalarScraper() }
    private val turkpornoScraper by lazy { TurkPornoScraper() }

    companion object {
        private const val TAG = "ProviderScraper"
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

        val CONFIGS = mapOf(
            "HdAbla" to ProviderConfig(
                id = "HdAbla",
                name = "HdAbla",
                mainUrl = "https://hdabla.net",
                lang = "tr",
                gridSelector = "div.item",
                titleSelector = "a.clip-link",
                posterSelector = "img",
                hrefSelector = "a.clip-link",
                searchUrlTemplate = "https://hdabla.net/?s=%s",
                detailTitleSelector = "h1.entry-title",
                detailPosterSelector = "div.poster > img",
                detailPlotSelector = "div.entry-content > p"
            ),
            "HentaizmManga" to ProviderConfig(
                id = "HentaizmManga",
                name = "HentaizmManga",
                mainUrl = "https://hentaizm.fun",
                lang = "tr",
                gridSelector = "div.video-list-item",
                titleSelector = "div.title > a",
                posterSelector = "div.img img",
                hrefSelector = "div.title > a",
                searchUrlTemplate = "https://hentaizm.fun/?q=%s",
                detailTitleSelector = "h1.entry-title",
                detailPosterSelector = "div.manga-info img",
                detailPlotSelector = "div.entry-content"
            ),
            "JavGuru" to ProviderConfig(
                id = "JavGuru",
                name = "JavGuru",
                mainUrl = "https://jav.guru",
                lang = "en",
                gridSelector = "div.inside-article",
                titleSelector = "div.grid1 h2 a",
                posterSelector = "div.imgg img",
                hrefSelector = "div.grid1 h2 a",
                searchUrlTemplate = "https://jav.guru/?s=%s",
                detailTitleSelector = "h1.entry-title",
                detailPosterSelector = "div.large-screen img",
                detailPlotSelector = "div.entry-content"
            ),
            "Kopeda" to ProviderConfig(
                id = "Kopeda",
                name = "Kopeda",
                mainUrl = "https://www.kopeda.com",
                lang = "tr",
                gridSelector = "div.item",
                titleSelector = "a.clip-link",
                posterSelector = "img",
                hrefSelector = "a.clip-link",
                searchUrlTemplate = "https://www.kopeda.com/?s=%s",
                detailTitleSelector = "h1.entry-title",
                detailPosterSelector = "div.entry-content img",
                detailPlotSelector = "div.entry-content"
            ),
            "Koreanpornmovie" to ProviderConfig(
                id = "Koreanpornmovie",
                name = "Koreanpornmovie",
                mainUrl = "https://koreanpornmovie.com",
                lang = "en",
                gridSelector = "article.loop-video",
                titleSelector = "a",
                posterSelector = "img",
                hrefSelector = "a",
                searchUrlTemplate = "https://koreanpornmovie.com/?s=%s",
                detailTitleSelector = "h1.post-title",
                detailPosterSelector = "div.post-entry img",
                detailPlotSelector = "div.post-entry"
            ),
            "Kalite18" to ProviderConfig(
                id = "Kalite18",
                name = "Kalite18",
                mainUrl = "https://www.kalite18.net",
                lang = "tr",
                gridSelector = "article.loop-video",
                titleSelector = "a",
                posterSelector = "img",
                hrefSelector = "a",
                searchUrlTemplate = "https://www.kalite18.net/?s=%s",
                detailTitleSelector = "h1.post-title",
                detailPosterSelector = "div.video-player img",
                detailPlotSelector = "div.video-description"
            ),
            "Maheir" to ProviderConfig(
                id = "Maheir",
                name = "Maheir",
                mainUrl = "https://maheir.com",
                lang = "en",
                gridSelector = "div.item",
                titleSelector = "a.clip-link",
                posterSelector = "img",
                hrefSelector = "a.clip-link",
                searchUrlTemplate = "https://maheir.com/?s=%s",
                detailTitleSelector = "h1.entry-title",
                detailPosterSelector = "div.post-thumbnail img",
                detailPlotSelector = "div.entry-content"
            ),
            "Rule34video" to ProviderConfig(
                id = "Rule34video",
                name = "Rule34video",
                mainUrl = "https://rule34video.com",
                lang = "en",
                gridSelector = "div.item.thumb, div[data-video-card-id], div.video-item",
                titleSelector = "a.th, a[href*='/video/']",
                posterSelector = "img.thumb, img",
                hrefSelector = "a.th, a[href*='/video/']",
                searchUrlTemplate = "https://rule34video.com/search/%s/",
                detailTitleSelector = "h1.title, h1",
                detailPosterSelector = "video, img",
                detailPlotSelector = "div.video-info"
            ),
            "Xhamster" to ProviderConfig(
                id = "Xhamster",
                name = "Xhamster",
                mainUrl = "https://tr.xhamster2.com",
                lang = "tr",
                gridSelector = "div.video-thumb",
                titleSelector = "a.video-thumb-info__name",
                posterSelector = "img",
                hrefSelector = "a.video-thumb-info__name",
                searchUrlTemplate = "https://tr.xhamster2.com/search/%s",
                detailTitleSelector = "h1.video-name",
                detailPosterSelector = "video",
                detailPlotSelector = "div.video-description"
            ),
            "Doeda" to ProviderConfig(
                id = "Doeda",
                name = "Doeda",
                mainUrl = "https://www.doeda.one",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "Pornhub" to ProviderConfig(
                id = "Pornhub",
                name = "Pornhub",
                mainUrl = "https://www.pornhub.com",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "Turkifsahub" to ProviderConfig(
                id = "Turkifsahub",
                name = "Turkifsahub",
                mainUrl = "https://turkifsahub.com",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "Turkifsalar" to ProviderConfig(
                id = "Turkifsalar",
                name = "Turkifsalar",
                mainUrl = "https://turkifsalar2.site",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "TurkPorno" to ProviderConfig(
                id = "TurkPorno",
                name = "TurkPorno",
                mainUrl = "https://turkporno.com",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "Dizipal" to ProviderConfig(
                id = "Dizipal",
                name = "Dizipal",
                mainUrl = "https://dizipal2225.com",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "HDFilmCehennemi" to ProviderConfig(
                id = "HDFilmCehennemi",
                name = "HD Film Cehennemi",
                mainUrl = "https://www.hdfilmcehennemi.nl",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "FullHDFilm" to ProviderConfig(
                id = "FullHDFilm",
                name = "Full HD Film İzlesene",
                mainUrl = "https://www.fullhdfilmizlesene.store",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "FilmMakinesi" to ProviderConfig(
                id = "FilmMakinesi",
                name = "Film Makinesi",
                mainUrl = "https://filmakinesi.cafe",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "SezonlukDizi" to ProviderConfig(
                id = "SezonlukDizi",
                name = "Sezonluk Dizi",
                mainUrl = "https://sezonlukdizi.cc",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "YabanciDizi" to ProviderConfig(
                id = "YabanciDizi",
                name = "Yabancı Dizi",
                mainUrl = "https://yabancidizi.fun",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "FilmModu" to ProviderConfig(
                id = "FilmModu",
                name = "Film Modu",
                mainUrl = "https://www.filmmodu.one",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            ),
            "HDKore" to ProviderConfig(
                id = "HDKore",
                name = "HD Kore",
                mainUrl = "https://hdkore1.com",
                lang = "tr",
                gridSelector = "",
                titleSelector = "",
                posterSelector = "",
                hrefSelector = "",
                searchUrlTemplate = "",
                detailTitleSelector = "",
                detailPosterSelector = "",
                detailPlotSelector = ""
            )
        )
    }

    private suspend fun executeGet(url: String, referer: String = config.mainUrl): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Cache-Control", "max-age=0")
            .header("Sec-Ch-Ua", "\"Google Chrome\";v=\"121\", \"Chromium\";v=\"121\", \"Not_A Brand\";v=\"24\"")
            .header("Sec-Ch-Ua-Mobile", "?0")
            .header("Sec-Ch-Ua-Platform", "\"Windows\"")
            .header("Upgrade-Insecure-Requests", "1")

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    private fun fixUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        if (url.startsWith("//")) return "https:$url"
        return if (url.startsWith("/")) "${config.mainUrl}$url" else url
    }

    suspend fun getPopularVideos(page: Int = 1): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            when (config.id) {
                "Doeda" -> doedaScraper.getPopularVideos(page).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, it.views, it.rating) }
                "Pornhub" -> pornhubScraper.getPopularVideos(page).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, it.views, it.rating) }
                "Turkifsahub" -> turkifsahubScraper.getPopularVideos(page).map { ProviderVideo(it.title, it.url, it.posterUrl, null, null, null) }
                "Turkifsalar" -> turkifsalarScraper.getPopularVideos(page).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, null, it.score) }
                "TurkPorno" -> turkpornoScraper.getPopularVideos(page).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, null, it.score) }
                "Dizipal" -> DizipalScraper.getPopularVideos(page)
                "HDFilmCehennemi" -> HDFilmCehennemiScraper.getPopularVideos(page)
                "FullHDFilm" -> FullHDFilmScraper.getPopularVideos(page)
                "FilmMakinesi" -> FilmMakinesiScraper.getPopularVideos(page)
                "SezonlukDizi" -> SezonlukDiziScraper.getPopularVideos(page)
                "YabanciDizi" -> YabanciDiziScraper.getPopularVideos(page)
                "FilmModu" -> FilmModuScraper.getPopularVideos(page)
                "HDKore" -> HDKoreScraper.getPopularVideos(page)
                else -> {
                    val url = when (config.id) {
                        "Rule34video" -> "${config.mainUrl}/latest-updates/$page/"
                        "Xhamster" -> if (page == 1) config.mainUrl else "${config.mainUrl}/$page"
                        else -> if (page == 1) config.mainUrl else "${config.mainUrl}/page/$page/"
                    }
                    Log.d(TAG, "[${config.id}] Fetching page $page from $url")
                    val html = executeGet(url)
                    val doc = Jsoup.parse(html)
                    parseVideoGrid(doc)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "[${config.id}] Error getting popular videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            when (config.id) {
                "Doeda" -> doedaScraper.searchVideos(query).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, it.views, it.rating) }
                "Pornhub" -> pornhubScraper.searchVideos(query).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, it.views, it.rating) }
                "Turkifsahub" -> turkifsahubScraper.searchVideos(query).map { ProviderVideo(it.title, it.url, it.posterUrl, null, null, null) }
                "Turkifsalar" -> turkifsalarScraper.searchVideos(query).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, null, it.score) }
                "TurkPorno" -> turkpornoScraper.searchVideos(query).map { ProviderVideo(it.title, it.url, it.posterUrl, it.duration, null, it.score) }
                "Dizipal" -> DizipalScraper.searchVideos(query)
                "HDFilmCehennemi" -> HDFilmCehennemiScraper.searchVideos(query)
                "FullHDFilm" -> FullHDFilmScraper.searchVideos(query)
                "FilmMakinesi" -> FilmMakinesiScraper.searchVideos(query)
                "SezonlukDizi" -> SezonlukDiziScraper.searchVideos(query)
                "YabanciDizi" -> YabanciDiziScraper.searchVideos(query)
                "FilmModu" -> FilmModuScraper.searchVideos(query)
                "HDKore" -> HDKoreScraper.searchVideos(query)
                else -> {
                    val encodedQuery = URLEncoder.encode(query, "UTF-8")
                    val url = String.format(config.searchUrlTemplate, encodedQuery)
                    Log.d(TAG, "[${config.id}] Searching: $url")
                    val html = executeGet(url)
                    val doc = Jsoup.parse(html)
                    parseVideoGrid(doc)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "[${config.id}] Error searching: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            when (config.id) {
                "Doeda" -> doedaScraper.getVideoDetails(videoUrl)?.let { d ->
                    ProviderDetail(d.title, d.url, d.posterUrl, d.description, d.year, d.tags, d.sources.map { ProviderSource(it.name, it.url, it.quality) })
                }
                "Pornhub" -> pornhubScraper.getVideoDetails(videoUrl)?.let { d ->
                    ProviderDetail(d.title, d.url, d.posterUrl, d.description, null, d.tags, d.sources.map { ProviderSource(it.name, it.url, it.quality) })
                }
                "Turkifsahub" -> turkifsahubScraper.getVideoDetails(videoUrl)?.let { d ->
                    ProviderDetail(d.title, d.url, d.posterUrl, d.description, null, d.tags, d.sources.map { ProviderSource(it.name, it.url, it.quality) })
                }
                "Turkifsalar" -> turkifsalarScraper.getVideoDetails(videoUrl)?.let { d ->
                    ProviderDetail(d.title, d.url, d.posterUrl, d.description, null, emptyList(), d.sources.map { ProviderSource(it.name, it.url, it.quality) })
                }
                "TurkPorno" -> turkpornoScraper.getVideoDetails(videoUrl)?.let { d ->
                    ProviderDetail(d.title, d.url, d.posterUrl, d.description, d.year, d.tags, d.sources.map { ProviderSource(it.name, it.url, it.quality) })
                }
                "Dizipal" -> DizipalScraper.getVideoDetails(videoUrl)
                "HDFilmCehennemi" -> HDFilmCehennemiScraper.getVideoDetails(videoUrl)
                "FullHDFilm" -> FullHDFilmScraper.getVideoDetails(videoUrl)
                "FilmMakinesi" -> FilmMakinesiScraper.getVideoDetails(videoUrl)
                "SezonlukDizi" -> SezonlukDiziScraper.getVideoDetails(videoUrl)
                "YabanciDizi" -> YabanciDiziScraper.getVideoDetails(videoUrl)
                "FilmModu" -> FilmModuScraper.getVideoDetails(videoUrl)
                "HDKore" -> HDKoreScraper.getVideoDetails(videoUrl)
                else -> {
                    Log.d(TAG, "[${config.id}] Getting details for: $videoUrl")
                    val html = executeGet(videoUrl)
                    val doc = Jsoup.parse(html)

                    val title = doc.selectFirst(config.detailTitleSelector)?.text()?.trim()
                        ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                        ?: "Video"

                    var poster = doc.selectFirst(config.detailPosterSelector)?.let {
                        if (it.tagName() == "video") it.attr("poster") else it.attr("src")
                    } ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
                    
                    val posterUrl = fixUrl(poster)

                    val description = doc.selectFirst(config.detailPlotSelector)?.text()?.trim()
                        ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

                    val tags = doc.select("a[href*='/tag/'], a[href*='/category/'], .tags a").map { it.text().trim() }.distinct()

                    val sources = mutableListOf<ProviderSource>()

                    if (config.id == "JavGuru") {
                        try {
                            val iframeRegex = Regex("\"iframe_url\":\"([^\"]*)\"", RegexOption.IGNORE_CASE)
                            val matches = iframeRegex.findAll(html).toList()
                            val buttonNames = doc.select("a.wp-btn-iframe__shortcode[data-localize]").map { it.text().trim() }
                            
                            matches.forEachIndexed { index, match ->
                                try {
                                    val encodedUrl = match.groupValues[1]
                                    val decodedUrl = String(android.util.Base64.decode(encodedUrl, android.util.Base64.DEFAULT))
                                    if (decodedUrl.isNotBlank()) {
                                        val name = if (index < buttonNames.size) buttonNames[index] else "Source ${index + 1}"
                                        sources.add(
                                            ProviderSource(
                                                name = name,
                                                url = fixUrl(decodedUrl),
                                                quality = "Direct"
                                            )
                                        )
                                    }
                                } catch (e: Exception) {
                                    // Ignore
                                }
                            }
                        } catch (e: Exception) {
                            Log.e("ProviderScraper", "JavGuru parsing error", e)
                        }
                    }

                    // Try to find direct source elements
                    doc.select("video source").forEach { source ->
                        val src = source.attr("src")
                        val label = source.attr("label").takeIf { it.isNotBlank() }
                            ?: source.attr("res").takeIf { it.isNotBlank() }
                            ?: source.attr("size").takeIf { it.isNotBlank() }
                            ?: "Direct Source"
                        if (src.isNotEmpty()) {
                            sources.add(
                                ProviderSource(
                                    name = "${config.name} ($label)",
                                    url = fixUrl(src),
                                    quality = label
                                )
                            )
                        }
                    }

                    // Fallback: look for iframes
                    if (sources.isEmpty()) {
                        doc.select("iframe").forEach { iframe ->
                            val src = iframe.attr("src")
                            if (src.isNotEmpty() && (src.contains("player") || src.contains("embed") || src.endsWith(".mp4") || src.contains("video"))) {
                                sources.add(
                                    ProviderSource(
                                        name = "Embed Player",
                                        url = fixUrl(src),
                                        quality = "Embed"
                                    )
                                )
                            }
                        }
                    }

                    // Fallback 2: if it's rule34video or xhamster, and no video sources found, check if video tag has src
                    if (sources.isEmpty()) {
                        doc.select("video").forEach { video ->
                            val src = video.attr("src")
                            if (src.isNotEmpty()) {
                                sources.add(
                                    ProviderSource(
                                        name = "${config.name} Direct",
                                        url = fixUrl(src),
                                        quality = "Direct"
                                    )
                                )
                            }
                        }
                    }

                    // If absolutely no sources found, use the page URL as fallback (sometimes player sniffing helps)
                    if (sources.isEmpty()) {
                        sources.add(
                            ProviderSource(
                                name = "Web Player",
                                url = videoUrl,
                                quality = "Web"
                            )
                        )
                    }

                    ProviderDetail(
                        title = title,
                        url = videoUrl,
                        posterUrl = posterUrl,
                        description = description,
                        year = null,
                        tags = tags,
                        sources = sources
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "[${config.id}] Error getting details: ${e.message}", e)
            null
        }
    }

    suspend fun getEpisodeSources(videoUrl: String): List<ProviderSource> = withContext(Dispatchers.IO) {
        when (config.id) {
            "HDFilmCehennemi" -> HDFilmCehennemiScraper.getEpisodeSources(videoUrl)
            "Dizipal" -> DizipalScraper.getEpisodeSources(videoUrl)
            "FullHDFilm" -> FullHDFilmScraper.getEpisodeSources(videoUrl)
            "FilmMakinesi" -> FilmMakinesiScraper.getEpisodeSources(videoUrl)
            "SezonlukDizi" -> SezonlukDiziScraper.getEpisodeSources(videoUrl)
            "YabanciDizi" -> YabanciDiziScraper.getEpisodeSources(videoUrl)
            "FilmModu" -> FilmModuScraper.getEpisodeSources(videoUrl)
            "HDKore" -> HDKoreScraper.getEpisodeSources(videoUrl)
            else -> getVideoDetails(videoUrl)?.sources ?: emptyList()
        }
    }

    private fun parseVideoGrid(doc: Document): List<ProviderVideo> {
        val list = mutableListOf<ProviderVideo>()
        doc.select(config.gridSelector).forEach { element ->
            try {
                val link = element.selectFirst(config.titleSelector) ?: element.selectFirst("a")
                val href = link?.attr("href") ?: return@forEach
                val finalUrl = fixUrl(href)

                val title = link.text().trim().ifBlank { link.attr("title").trim() }.ifBlank { "Video" }
                val img = element.selectFirst(config.posterSelector)
                val posterUrl = fixUrl(
                    img?.attr("data-rd-jpg")?.takeIf { it.isNotBlank() }
                        ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                        ?: img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                        ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                )

                if (title.isNotBlank()) {
                    list.add(
                        ProviderVideo(
                            title = title,
                            url = finalUrl,
                            posterUrl = posterUrl
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "[${config.id}] Error parsing element: ${e.message}")
            }
        }
        return list.distinctBy { it.url }
    }
}

