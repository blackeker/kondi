package com.myanim.kondi.data.film

import android.util.Base64
import android.util.Log
import com.myanim.kondi.data.provider.ProviderDetail
import com.myanim.kondi.data.provider.ProviderSource
import com.myanim.kondi.data.provider.ProviderVideo
import com.myanim.kondi.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * JavaScript Dean Edwards packer unpacker helper.
 */
object JsUnpacker {
    private val PACKER_REGEX = Regex(
        """eval\(function\(p,a,c,k,e,[rd]\)\{.*?return p\}.*?\('(.*?)',\s*(\d+),\s*(\d+),\s*'(.*?)'\.split\('\|'\)""",
        RegexOption.DOT_MATCHES_ALL
    )

    fun unpack(script: String): String {
        val match = PACKER_REGEX.find(script) ?: return script
        return try {
            val (p, aStr, cStr, kStr) = match.destructured
            val a = aStr.toIntOrNull() ?: 36
            val c = cStr.toIntOrNull() ?: 0
            val k = kStr.split("|")

            fun baseN(num: Int, radix: Int): String {
                return if (num < radix) {
                    if (num > 35) ('a'.code + (num - 36) + 26).toChar().toString() else num.toString(radix)
                } else {
                    baseN(num / radix, radix) + baseN(num % radix, radix)
                }
            }

            val dict = HashMap<String, String>()
            for (i in 0 until c) {
                val word = if (i < k.size && k[i].isNotEmpty()) k[i] else baseN(i, a)
                dict[baseN(i, a)] = word
            }

            val wordRegex = Regex("""\b\w+\b""")
            wordRegex.replace(p) { m ->
                dict[m.value] ?: m.value
            }
        } catch (e: Exception) {
            script
        }
    }
}

abstract class BaseFilmScraper(val mainUrl: String, val tag: String) {
    protected val client = NetworkUtils.sharedClient
    protected val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    protected suspend fun fetchHtml(url: String, referer: String = mainUrl): String = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 403 || response.code == 503) {
                        val ctx = try { com.myanim.kondi.KondiApplication.getContext() } catch (_: Exception) { null }
                        if (ctx != null) {
                            val wvHtml = com.myanim.kondi.util.WebHtmlFetcher.fetchHtml(ctx, url)
                            if (!wvHtml.isNullOrBlank()) return@withContext wvHtml
                        }
                    }
                    throw Exception("HTTP ${response.code} at $url")
                }
                response.body?.string() ?: ""
            }
        } catch (e: Exception) {
            val ctx = try { com.myanim.kondi.KondiApplication.getContext() } catch (_: Exception) { null }
            if (ctx != null) {
                val wvHtml = com.myanim.kondi.util.WebHtmlFetcher.fetchHtml(ctx, url)
                if (!wvHtml.isNullOrBlank()) return@withContext wvHtml
            }
            throw e
        }
    }

    protected fun fixUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        if (url.startsWith("//")) return "https:$url"
        return if (url.startsWith("/")) "$mainUrl$url" else url
    }

    abstract suspend fun getPopularVideos(page: Int = 1): List<ProviderVideo>
    abstract suspend fun searchVideos(query: String): List<ProviderVideo>
    abstract suspend fun getVideoDetails(videoUrl: String): ProviderDetail?

    open suspend fun getEpisodeSources(episodeUrl: String): List<ProviderSource> {
        val detail = getVideoDetails(episodeUrl) ?: return emptyList()
        val playable = detail.sources.filter { s ->
            !s.url.contains("/bolum-") && !s.url.contains("/sezon-") && !s.quality.equals("Dizi", ignoreCase = true)
        }
        return playable.ifEmpty { detail.sources }
    }
}

// -------------------------------------------------------------
// 1. DIZIPAL SCRAPER
// -------------------------------------------------------------
object DizipalScraper : BaseFilmScraper("https://dizipal2225.com", "Dizipal") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/diziler?page=$page"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("article, div.content, div.movie-item, div.post, div.item, a[href*='/dizi/'], a[href*='/film/']").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/kategori/") || href.contains("/tur/")) return@forEach

                val img = el.selectFirst("img") ?: linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }

                var title = el.selectFirst("h2, h3, .title, .entry-title")?.text()?.trim()
                    ?: linkEl.attr("title").trim()
                if (title.isBlank() && img != null) {
                    title = img.attr("alt").trim()
                }
                if (title.isBlank()) {
                    title = linkEl.text().trim()
                }
                title = title.replace(Regex("(?i)\\s*izle.*"), "").replace(" - Dizipal", "").trim()
                if (title.isBlank()) return@forEach

                val rating = el.selectFirst(".rating, .imdb, .score")?.text()?.trim()

                results.add(
                    ProviderVideo(
                        title = title,
                        url = href,
                        posterUrl = fixUrl(poster),
                        rating = rating
                    )
                )
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/?s=$encoded"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("article, div.content, div.movie-item, div.post, a[href*='/dizi/'], a[href*='/film/']").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/kategori/")) return@forEach
                val img = el.selectFirst("img") ?: linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                var title = el.selectFirst("h2, h3, .title")?.text()?.trim()
                    ?: linkEl.attr("title").trim().ifBlank { img?.attr("alt")?.trim() ?: linkEl.text().trim() }
                title = title.replace(Regex("(?i)\\s*izle.*"), "").replace(" - Dizipal", "").trim()
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.replace("izle", "", ignoreCase = true)?.trim()
                ?: doc.title().replace(" - Dizipal", "").trim()

            val poster = doc.selectFirst("div.poster img, div.entry-content img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.description, div.overview, div.entry-content p")?.text()?.trim()
            val tags = doc.select("div.genres a, div.tags a").map { it.text().trim() }.filter { it.isNotBlank() }

            val sources = mutableListOf<ProviderSource>()

            // Episode links if series
            doc.select("a[href*='/dizi/'][href*='-sezon/'][href*='-bolum'], a[href*='/sezon-'][href*='/bolum-']").forEach { ep ->
                val epHref = fixUrl(ep.attr("href"))
                val epText = ep.text().trim().replace("\n", " ").replace(Regex("\\s+"), " ")
                if (epHref.isNotBlank() && !epHref.contains("yeni-eklenen") && sources.none { it.url == epHref }) {
                    sources.add(ProviderSource(epText.ifBlank { "Bölüm" }, epHref, "Dizi Bölümü"))
                }
            }

            // Direct iframe or cfg
            val cfgMatch = Regex("""cfg\s*[:=]\s*["']?([^"'\s&>]+)["']?""", RegexOption.IGNORE_CASE).find(html)
            var embedUrl: String? = null
            if (cfgMatch != null) {
                try {
                    val decoded = String(Base64.decode(cfgMatch.groupValues[1], Base64.DEFAULT), Charsets.UTF_8)
                    val json = JSONObject(decoded)
                    if (json.has("v")) embedUrl = json.getString("v")
                } catch (e: Exception) { }
            }
            if (embedUrl == null) {
                val iframe = doc.selectFirst("iframe[src]")
                embedUrl = iframe?.attr("src")
            }
            if (!embedUrl.isNullOrBlank()) {
                sources.add(0, ProviderSource("Dizipal Player", fixUrl(embedUrl), "1080p"))
            }

            if (sources.isEmpty()) {
                sources.add(ProviderSource("Dizipal Web", videoUrl, "1080p"))
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 2. HDFILMCEHENNEMI SCRAPER
// -------------------------------------------------------------
object HDFilmCehennemiScraper : BaseFilmScraper("https://www.hdfilmcehennemi.nl", "HDFilmCehennemi") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/category/film-izle-2/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("div.card-video, div.poster-media, div.col-6, article.poster, div.poster, a[href*='/dizi/'], a.poster-media").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/kategori/") || href.contains("/tur/")) return@forEach

                var title = el.selectFirst("h2.title, h3.title, .card-title, .poster-title, h2, h3")?.text()?.trim()
                    ?: linkEl.attr("title").trim()
                val img = el.selectFirst("img") ?: linkEl.selectFirst("img")
                if (title.isBlank() && img != null) {
                    title = img.attr("alt").trim()
                }
                if (title.isBlank()) {
                    title = linkEl.text().trim()
                }
                title = title.replace(Regex("(?i)\\s*izle.*"), "").trim()
                if (title.isBlank()) return@forEach

                val poster = img?.let {
                    it.attr("data-src").ifBlank { it.attr("src") }
                }
                val rating = el.selectFirst(".rating, .card-rating, .poster-rating, .score")?.text()?.trim()

                results.add(
                    ProviderVideo(
                        title = title,
                        url = href,
                        posterUrl = fixUrl(poster),
                        rating = rating
                    )
                )
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/search?q=$encoded"
            
            // Try direct JSON API with X-Requested-With fetch header
            var jsonBody = try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Referer", mainUrl)
                    .header("X-Requested-With", "fetch")
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() ?: "" else ""
                }
            } catch (_: Exception) { "" }

            // If OkHttp failed or got Cloudflare challenge, use WebHtmlFetcher fallback
            if (jsonBody.isBlank()) {
                val ctx = try { com.myanim.kondi.KondiApplication.getContext() } catch (_: Exception) { null }
                if (ctx != null) {
                    val rawHtml = com.myanim.kondi.util.WebHtmlFetcher.fetchHtml(ctx, url)
                    if (!rawHtml.isNullOrBlank()) {
                        jsonBody = rawHtml
                    }
                }
            }

            val results = mutableListOf<ProviderVideo>()
            if (jsonBody.isNotBlank()) {
                try {
                    val jsonObj = JSONObject(jsonBody)
                    val jsonArr = jsonObj.optJSONArray("results")
                    if (jsonArr != null) {
                        for (i in 0 until jsonArr.length()) {
                            val itemHtml = jsonArr.getString(i)
                            val itemDoc = Jsoup.parse(itemHtml)
                            val a = itemDoc.selectFirst("a[href]") ?: continue
                            val href = fixUrl(a.attr("href"))
                            var title = a.selectFirst(".title, h2, h3, .poster-title")?.text()?.trim()
                                ?: a.text().trim()
                            val poster = a.selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                            val rating = a.selectFirst(".rating, .score")?.text()?.trim()

                            title = title.replace(Regex("(?i)\\s*izle.*"), "").trim()
                            if (href.isNotBlank() && title.isNotBlank()) {
                                results.add(
                                    ProviderVideo(
                                        title = title,
                                        url = href,
                                        posterUrl = fixUrl(poster),
                                        rating = rating
                                    )
                                )
                            }
                        }
                    }
                } catch (_: Exception) {
                    val doc = Jsoup.parse(jsonBody)
                    doc.select("a.search-result, a[href*='/dizi/'], a[href*='/film/'], article.poster").forEach { a ->
                        val href = fixUrl(a.attr("href"))
                        var title = a.selectFirst(".title, h2, h3")?.text()?.trim() ?: a.text().trim()
                        val poster = a.selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                        title = title.replace(Regex("(?i)\\s*izle.*"), "").trim()
                        if (href.isNotBlank() && title.isNotBlank()) {
                            results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                        }
                    }
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    suspend fun resolveVideoEndpoint(url: String): String = withContext(Dispatchers.IO) {
        if (!url.contains("/video/")) return@withContext url
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", "$mainUrl/")
                .header("X-Requested-With", "fetch")
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val jsonStr = response.body?.string() ?: ""
                    val jsonObj = JSONObject(jsonStr)
                    val html = jsonObj.optJSONObject("data")?.optString("html") ?: ""
                    val doc = Jsoup.parse(html)
                    val iframe = doc.selectFirst("iframe[data-src], iframe[src]")
                    val resolvedSrc = iframe?.attr("data-src")?.ifBlank { iframe.attr("src") }
                    if (!resolvedSrc.isNullOrBlank()) {
                        return@withContext fixUrl(resolvedSrc)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error resolving video endpoint: ${e.message}")
        }
        url
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1.section-title, h1")?.text()?.replace("izle", "", ignoreCase = true)?.trim()
                ?: doc.title().split("|")[0].trim()

            val poster = doc.selectFirst("div.poster-media img, div.poster img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("article.article-content, div.movie-story, div.section-text")?.text()?.trim()
            val tags = doc.select("a[href*='/tur/'], a[href*='/kategori/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()

            // 1. Map language buttons: Dublaj, Altyazılı, DUAL
            val langMap = mutableMapOf<String, String>()
            doc.select(".language-tab button, button.language-link, [aria-label='Language tab menu'] button").forEach { btn ->
                val langKey = btn.attr("data-lang").trim().ifBlank { "default" }
                val langText = btn.text().trim().replace("\n", " ").replace(Regex("\\s+"), " ")
                if (langText.isNotBlank()) {
                    langMap[langKey] = langText
                }
            }

            // Default rendered iframe
            val defaultIframeSrc = doc.selectFirst(".video-container iframe[data-src], .video-container iframe[src], iframe[data-src], iframe[src]")?.let {
                fixUrl(it.attr("data-src").ifBlank { it.attr("src") })
            }

            // 2. Extract alternative player options (Dublaj, Altyazı, DUAL, Rapidrame, Close, etc.)
            val altContainers = doc.select(".alternative-tab > div, .alternative-links, [aria-label='Alternative tab content'] > div")
            if (altContainers.isNotEmpty()) {
                altContainers.forEach { container ->
                    val langKey = container.attr("data-lang").trim().ifBlank { "default" }
                    val langTitle = langMap[langKey] ?: when (langKey.lowercase()) {
                        "tr", "dublaj" -> "Türkçe Dublaj"
                        "en", "sub", "altyazi" -> "Türkçe Altyazılı"
                        "dual" -> "DUAL (Dublaj & Altyazılı)"
                        else -> if (langKey != "default") langKey.replaceFirstChar { it.uppercase() } else ""
                    }

                    container.select("button.alternative-link").forEach { btn ->
                        val playerTitle = btn.text().trim().ifBlank { "HD Player" }
                        val videoId = btn.attr("data-video").trim()
                        val isActive = btn.attr("data-active") == "1"

                        val srcName = if (langTitle.isNotBlank()) "$langTitle - $playerTitle" else playerTitle
                        val quality = when {
                            srcName.contains("dublaj", ignoreCase = true) && srcName.contains("altyaz", ignoreCase = true) -> "DUAL"
                            srcName.contains("dublaj", ignoreCase = true) -> "Dublaj"
                            srcName.contains("altyaz", ignoreCase = true) -> "Altyazılı"
                            else -> "1080p"
                        }

                        val srcUrl = if (videoId.isNotBlank()) {
                            "$mainUrl/video/$videoId/"
                        } else if (isActive && !defaultIframeSrc.isNullOrBlank()) {
                            defaultIframeSrc
                        } else {
                            defaultIframeSrc ?: ""
                        }

                        if (srcUrl.isNotBlank() && sources.none { it.url == srcUrl || it.name == srcName }) {
                            sources.add(ProviderSource(name = srcName, url = srcUrl, quality = quality))
                        }
                    }
                }
                sources.sortByDescending { it.name.contains("Rapidrame", ignoreCase = true) }
            }

            // Fallback: direct iframes
            if (sources.none { !it.url.contains("/sezon-") && !it.url.contains("/bolum-") }) {
                doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
                    val src = fixUrl(iframe.attr("data-src").ifBlank { iframe.attr("src") })
                    if (src.isNotBlank() && !src.contains("ads", ignoreCase = true) && !src.contains("about:blank")) {
                        sources.add(ProviderSource("HD Player", src, "1080p"))
                    }
                }
            }

            // Check unpacked scripts for sources
            doc.select("script").forEach { script ->
                val text = script.html()
                if (text.contains("eval(function(p,a,c,k,e,")) {
                    val unpacked = JsUnpacker.unpack(text)
                    val m3u8Match = Regex("""https?://[^"'\\s]+\\.m3u8[^"'\\s]*""").find(unpacked)
                    if (m3u8Match != null) {
                        sources.add(0, ProviderSource("HDF Direct M3U8", m3u8Match.value, "1080p"))
                    }
                }
            }

            // Look for episode links if TV series
            doc.select("a[href*='/sezon-'], a[href*='/bolum-']").forEach { epLink ->
                val epHref = fixUrl(epLink.attr("href"))
                val epMatch = Regex("""/sezon-(\\d+)/bolum-(\\d+)""", RegexOption.IGNORE_CASE).find(epHref)
                val epName = if (epMatch != null) {
                    val s = epMatch.groupValues[1]
                    val e = epMatch.groupValues[2]
                    "Sezon $s Bölüm $e"
                } else {
                    val raw = epLink.text().trim()
                    if (raw.isNotBlank() && raw.contains("Bölüm", ignoreCase = true)) raw else "Bölüm"
                }
                if (epHref.isNotBlank() && sources.none { it.url == epHref }) {
                    sources.add(ProviderSource(epName, epHref, "Dizi"))
                }
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }

    override suspend fun getEpisodeSources(episodeUrl: String): List<ProviderSource> = withContext(Dispatchers.IO) {
        val detail = getVideoDetails(episodeUrl) ?: return@withContext emptyList()
        val playable = detail.sources.filter { s ->
            !s.url.contains("/bolum-") && !s.url.contains("/sezon-") && !s.quality.equals("Dizi", ignoreCase = true)
        }
        playable.ifEmpty { detail.sources }
    }
}

// -------------------------------------------------------------
// 3. FULLHDFILMIZLESENE SCRAPER
// -------------------------------------------------------------
object FullHDFilmScraper : BaseFilmScraper("https://www.fullhdfilmizlesene.store", "FullHDFilm") {
    private fun decodeP8(t: String): String? {
        return try {
            val reversed = t.reversed()
            val e = Base64.decode(reversed, Base64.DEFAULT)
            val sb = java.lang.StringBuilder()
            val key = "K9L"
            for (i in e.indices) {
                val a = key[i % 3].code
                val diff = (e[i].toInt() and 0xFF) - ((a % 5) + 1)
                sb.append(diff.toChar())
            }
            val decodedJson = Base64.decode(sb.toString(), Base64.DEFAULT)
            String(decodedJson, Charsets.UTF_8)
        } catch (ex: Exception) {
            null
        }
    }

    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/page/$page/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("li.film, div.film-list li, div.content-box, a:has(img)").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/category/")) return@forEach

                val img = linkEl.selectFirst("img") ?: el.selectFirst("img")
                val title = el.selectFirst("h2, h3, .film-title, .title")?.text()?.trim()
                    ?: linkEl.attr("title").takeIf { it.isNotBlank() }
                    ?: img?.attr("alt")?.takeIf { it.isNotBlank() }
                    ?: linkEl.text().trim()
                if (title.isBlank()) return@forEach

                val poster = img?.let {
                    it.attr("data-src").ifBlank { it.attr("src") }
                }
                val rating = el.selectFirst(".imdb, .puan, .rate")?.text()?.trim()

                results.add(
                    ProviderVideo(
                        title = title,
                        url = href,
                        posterUrl = fixUrl(poster),
                        rating = rating
                    )
                )
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/ara/$encoded/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("li.film, div.content-box").forEach { el ->
                val linkEl = el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                val title = el.selectFirst("h2, h3, .film-title")?.text()?.trim() ?: linkEl.attr("title").trim()
                val poster = el.selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.replace("izle", "", ignoreCase = true)?.trim()
                ?: doc.title().trim()

            val poster = doc.selectFirst("div.film-poster img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.film-ozeti, div.film-story, div.film-content")?.text()?.trim()
            val tags = doc.select("a[href*='/film-kategori/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()

            // Check iframes
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.contains("rapidvid", ignoreCase = true)) {
                    try {
                        val playerHtml = fetchHtml(src, videoUrl)
                        val p8Match = Regex("""window\._p8\s*=\s*['"]([^'"]+)['"]""").find(playerHtml)
                        if (p8Match != null) {
                            val decoded = decodeP8(p8Match.groupValues[1])
                            if (decoded != null) {
                                val json = JSONObject(decoded)
                                val stream = if (json.has("cm")) json.getString("cm") else if (json.has("tm")) json.getString("tm") else null
                                if (!stream.isNullOrBlank()) {
                                    sources.add(ProviderSource("Rapidvid 1080p", stream, "1080p"))
                                }
                            }
                        }
                    } catch (e: Exception) {
                        sources.add(ProviderSource("Rapidvid Player", src, "HD"))
                    }
                } else if (src.contains("vidmoly", ignoreCase = true)) {
                    sources.add(ProviderSource("Vidmoly Player", src, "1080p"))
                } else if (src.isNotBlank() && !src.contains("ads", ignoreCase = true)) {
                    sources.add(ProviderSource("Sinema Player", src, "HD"))
                }
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 4. FILM MAKINESI SCRAPER
// -------------------------------------------------------------
object FilmMakinesiScraper : BaseFilmScraper("https://filmakinesi.cafe", "FilmMakinesi") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) "$mainUrl/filmler" else "$mainUrl/filmler?page=$page"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a:has(img), div.film-box, article, div.movie-item").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/platform/") || href.contains("/locale/")) return@forEach

                val img = linkEl.selectFirst("img") ?: el.selectFirst("img")
                val title = linkEl.attr("title").ifBlank {
                    el.selectFirst("h2, h3, .film-title, .title")?.text()?.trim() ?: img?.attr("alt") ?: linkEl.text().trim()
                }.replace(Regex("""\s+Film izle$""", RegexOption.IGNORE_CASE), "").trim()
                if (title.isBlank()) return@forEach

                val poster = img?.let { it.attr("src").ifBlank { it.attr("data-src") } }
                val rating = el.selectFirst(".imdb, .puan")?.text()?.trim()

                results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster), rating = rating))
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/ara?q=$encoded"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a:has(img), div.film-box, article").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/platform/") || href.contains("/locale/")) return@forEach

                val img = linkEl.selectFirst("img") ?: el.selectFirst("img")
                val title = linkEl.attr("title").ifBlank {
                    el.selectFirst("h2, h3")?.text()?.trim() ?: img?.attr("alt") ?: linkEl.text().trim()
                }.replace(Regex("""\s+Film izle$""", RegexOption.IGNORE_CASE), "").trim()

                val poster = img?.let { it.attr("src").ifBlank { it.attr("data-src") } }
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.trim() ?: doc.title().trim()
            val poster = doc.selectFirst("div.poster img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.film-story, div.content-desc, article")?.text()?.trim()
            val tags = doc.select("a[href*='/kategori/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.isNotBlank() && !src.contains("ads", ignoreCase = true)) {
                    sources.add(ProviderSource("FilmMakinesi Player", src, "1080p"))
                }
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 5. SEZONLUK DIZI SCRAPER
// -------------------------------------------------------------
object SezonlukDiziScraper : BaseFilmScraper("https://sezonlukdizi.cc", "SezonlukDizi") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) "$mainUrl/diziler" else "$mainUrl/diziler?sayfa=$page"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("div.ui.card, a.column, div.dizi-kutu, a[href*='/diziler/']").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == "$mainUrl/diziler" || !href.endsWith(".html")) return@forEach

                val img = el.selectFirst("img") ?: linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }

                var title = el.selectFirst("div.header, h2, h3, .dizi-adi")?.text()?.trim()
                    ?: linkEl.attr("title").trim()
                if (title.isBlank() && img != null) title = img.attr("alt").trim()
                if (title.isBlank()) {
                    title = linkEl.text().split("\n").lastOrNull()?.trim() ?: ""
                }
                title = title.replace(Regex("(?i)\\s*izle.*"), "").trim()
                if (title.isBlank()) return@forEach

                val rating = el.selectFirst(".extra, .puan, .imdb")?.text()?.trim()

                results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster), rating = rating))
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/arama/$encoded/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("div.ui.card, a.column, div.dizi-kutu, div.search-result li, a[href*='/diziler/']").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href.contains("/arama/")) return@forEach
                val img = el.selectFirst("img") ?: linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                var title = el.selectFirst(".dizi-adi, div.header, h2, h3")?.text()?.trim()
                    ?: linkEl.attr("title").trim().ifBlank { img?.attr("alt")?.trim() ?: linkEl.text().trim() }
                title = title.replace(Regex("(?i)\\s*izle.*"), "").trim()
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.trim()
                ?: doc.title().replace(" izle - Sezonluk Dizi izle", "").replace(" - Sezonluk Dizi", "").trim()
            val poster = doc.selectFirst("div.afis img, meta[property=og:image], div.ui.card img")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.dizi-ozeti, div.ozet, div.description")?.text()?.trim()
            val tags = doc.select("a[href*='/tur/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()

            // Episode links
            doc.select("a[href$='-bolum.html']").forEach { ep ->
                val href = ep.attr("href")
                if (!href.contains("#yorum")) {
                    val epHref = fixUrl(href)
                    val rawText = ep.text().trim().replace("\n", " ").replace(Regex("\\s+"), " ")
                    if (sources.none { it.url == epHref }) {
                        sources.add(ProviderSource(rawText.ifBlank { "Bölüm" }, epHref, "Dizi Bölümü"))
                    }
                }
            }

            // If direct episode page, check iframes or add page URL for sniffer
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.isNotBlank() && !src.contains("ads", ignoreCase = true)) {
                    sources.add(0, ProviderSource("Sezonluk Player", src, "1080p"))
                }
            }

            if (sources.isEmpty()) {
                sources.add(ProviderSource("Sezonluk Web", videoUrl, "1080p"))
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 6. YABANCI DIZI SCRAPER
// -------------------------------------------------------------
object YabanciDiziScraper : BaseFilmScraper("https://yabancidizi.fun", "YabanciDizi") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/diziler?page=$page"
            val html = try { fetchHtml(url) } catch (_: Exception) { "" }
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a[href*='/dizi/'], div.movie-poster, div.media-block, div.item").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || !href.contains("/dizi/")) return@forEach

                val img = linkEl.selectFirst("img") ?: el.selectFirst("img")
                val title = el.selectFirst(".title, h2, h3, h4")?.text()?.trim()
                    ?: linkEl.attr("title").takeIf { it.isNotBlank() }
                    ?: img?.attr("alt")?.takeIf { it.isNotBlank() }
                    ?: linkEl.text().trim()
                if (title.isBlank() || title == "Ziyaretçi") return@forEach

                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                val rating = el.selectFirst(".imdb, .rating, .score")?.text()?.trim()

                results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster), rating = rating))
            }
            val distinct = results.distinctBy { it.url }
            if (distinct.isNotEmpty()) {
                return@withContext distinct
            }
        } catch (_: Exception) {}

        // Fallback to active series provider SezonlukDizi
        SezonlukDiziScraper.getPopularVideos(page)
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/arama?q=$encoded"
            val html = try { fetchHtml(url) } catch (_: Exception) { "" }
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a[href*='/dizi/'], div.movie-poster, div.item").forEach { el ->
                val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                val title = el.selectFirst(".title, h2, h3")?.text()?.trim() ?: linkEl.attr("title").trim()
                val poster = el.selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                if (title.isNotBlank() && title != "Ziyaretçi") {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            val distinct = results.distinctBy { it.url }
            if (distinct.isNotEmpty()) {
                return@withContext distinct
            }
        } catch (_: Exception) {}

        SezonlukDiziScraper.searchVideos(query)
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        if (videoUrl.contains("sezonlukdizi")) {
            return@withContext SezonlukDiziScraper.getVideoDetails(videoUrl)
        }
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.trim() ?: doc.title().trim()
            val poster = doc.selectFirst("div.poster img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.overview, div.description, p.story")?.text()?.trim()
            val tags = doc.select("a[href*='/tur/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.isNotBlank()) {
                    sources.add(ProviderSource(name = "Yabancı Dizi Player", url = src, quality = "Auto"))
                }
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 7. FILM MODU SCRAPER
// -------------------------------------------------------------
object FilmModuScraper : BaseFilmScraper("https://www.filmmodu.one", "FilmModu") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/page/$page/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a[href*='-film-izle']").forEach { linkEl ->
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/film-tur/") || href.contains("/kategori/")) return@forEach

                val img = linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }

                var title = linkEl.attr("title").trim()
                if (title.isBlank() && img != null) title = img.attr("alt").trim()
                if (title.isBlank()) title = linkEl.text().trim()
                title = title.replace(Regex("(?i)\\s*film\\s*izle.*"), "").replace(Regex("(?i)\\s*izle.*"), "").trim()
                if (title.isBlank()) return@forEach

                val rating = linkEl.selectFirst(".imdb, .score")?.text()?.trim()

                results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster), rating = rating))
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/ara?q=$encoded"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("a[href*='-film-izle']").forEach { linkEl ->
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl || href.contains("/film-tur/") || href.contains("/kategori/")) return@forEach

                val img = linkEl.selectFirst("img")
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                var title = linkEl.attr("title").trim()
                if (title.isBlank() && img != null) title = img.attr("alt").trim()
                if (title.isBlank()) title = linkEl.text().trim()
                title = title.replace(Regex("(?i)\\s*film\\s*izle.*"), "").replace(Regex("(?i)\\s*izle.*"), "").trim()
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.trim() ?: doc.title().split("-")[0].trim()
            val poster = doc.selectFirst("div.poster img, meta[property=og:image]")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.description, div.movie-content")?.text()?.trim()
            val tags = doc.select("a[href*='/kategori/'], a[href*='/film-tur/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.isNotBlank() && !src.contains("youtube", ignoreCase = true) && !src.contains("ads", ignoreCase = true)) {
                    sources.add(ProviderSource("FilmModu Player", src, "1080p"))
                }
            }
            // Sniffer target for direct playback and download
            sources.add(ProviderSource("FilmModu 1080p", videoUrl, "1080p"))

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}

// -------------------------------------------------------------
// 8. HD KORE SCRAPER
// -------------------------------------------------------------
object HDKoreScraper : BaseFilmScraper("https://hdkore1.com", "HDKore") {
    override suspend fun getPopularVideos(page: Int): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) mainUrl else "$mainUrl/page/$page/"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("div.iq-card, div.movie-card, article").forEach { el ->
                val linkEl = el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                if (href.isBlank() || href == mainUrl) return@forEach

                var title = el.selectFirst(".title, h2, h3, h5 a, h5")?.text()?.trim()
                    ?: linkEl.attr("title").trim()
                val img = el.selectFirst("img")
                if (title.isBlank() && img != null) title = img.attr("alt").trim()
                title = title.replace(Regex("(?i)\\s*(Full\\s*)?İzle.*"), "").trim()
                if (title.isBlank()) return@forEach

                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                val rating = el.selectFirst(".rating, .score")?.text()?.trim()

                results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster), rating = rating))
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error getPopularVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun searchVideos(query: String): List<ProviderVideo> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$mainUrl/?s=$encoded"
            val html = fetchHtml(url)
            val doc = Jsoup.parse(html)
            val results = mutableListOf<ProviderVideo>()

            doc.select("div.iq-card, div.movie-card, article").forEach { el ->
                val linkEl = el.selectFirst("a[href]") ?: return@forEach
                val href = fixUrl(linkEl.attr("href"))
                var title = el.selectFirst(".title, h2, h3, h5 a, h5")?.text()?.trim()
                    ?: linkEl.attr("title").trim()
                val img = el.selectFirst("img")
                if (title.isBlank() && img != null) title = img.attr("alt").trim()
                title = title.replace(Regex("(?i)\\s*(Full\\s*)?İzle.*"), "").trim()
                val poster = img?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                if (title.isNotBlank()) {
                    results.add(ProviderVideo(title = title, url = href, posterUrl = fixUrl(poster)))
                }
            }
            results.distinctBy { it.url }
        } catch (e: Exception) {
            Log.e(tag, "Error searchVideos: ${e.message}")
            emptyList()
        }
    }

    override suspend fun getVideoDetails(videoUrl: String): ProviderDetail? = withContext(Dispatchers.IO) {
        try {
            val html = fetchHtml(videoUrl)
            val doc = Jsoup.parse(html)
            var title = doc.selectFirst("h1")?.text()?.trim() ?: doc.title().trim()
            title = title.replace(Regex("(?i)\\s*Full\\s*İzle.*"), "").replace(" - HDKore", "").trim()
            val poster = doc.selectFirst("div.poster img, meta[property=og:image], div.iq-card img")?.let {
                it.attr("content").ifBlank { it.attr("data-src").ifBlank { it.attr("src") } }
            }
            val desc = doc.selectFirst("div.story, div.description, div.overview")?.text()?.trim()
            val tags = doc.select("a[href*='/tur/'], a[href*='/kategori/']").map { it.text().trim() }.distinct()

            val sources = mutableListOf<ProviderSource>()

            // 1. Check toggle-api for total episodes
            val toggleApi = doc.selectFirst("#toggle-api")
            val totalEps = toggleApi?.attr("data-total-eps")?.toIntOrNull() ?: 0
            if (totalEps > 0) {
                val baseBolumUrl = if (videoUrl.contains("/dizi/")) videoUrl.replace("/dizi/", "/bolum/") else videoUrl
                for (i in 1..totalEps) {
                    sources.add(ProviderSource("Bölüm $i", "$baseBolumUrl?ep=$i", "Kore Dizisi"))
                }
            } else {
                doc.select("a[href*='/bolum/']").forEach { ep ->
                    val epHref = fixUrl(ep.attr("href"))
                    val epName = ep.text().trim().ifBlank { "Bölüm" }
                    if (sources.none { it.url == epHref }) {
                        sources.add(ProviderSource(epName, epHref, "Kore Dizisi"))
                    }
                }
            }

            // Direct iframe
            doc.select("iframe[src]").forEach { iframe ->
                val src = fixUrl(iframe.attr("src"))
                if (src.isNotBlank() && !src.contains("ads", ignoreCase = true)) {
                    sources.add(0, ProviderSource("Drama Player", src, "HD"))
                }
            }

            if (sources.isEmpty()) {
                sources.add(ProviderSource("HDKore Player", videoUrl, "HD"))
            }

            ProviderDetail(
                title = title,
                url = videoUrl,
                posterUrl = fixUrl(poster),
                description = desc,
                year = null,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(tag, "Error getVideoDetails: ${e.message}")
            null
        }
    }
}
