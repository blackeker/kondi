package com.myanim.kondi.data.pornhub

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.net.URLEncoder

class PornhubScraper {
    companion object {
        private const val TAG = "PornhubScraper"
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
    }

    private val cookies = mapOf(
        "hasVisited" to "1",
        "accessAgeDisclaimerPH" to "1",
        "platform" to "pc",
        "bs" to "1",
        "cookiesBannerSeen" to "1"
    )

    private fun getCookiesString(): String {
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private suspend fun executeGet(url: String, referer: String = "https://www.pornhub.com/"): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)
            .header("Cookie", getCookiesString())
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.5")
            .header("Connection", "keep-alive")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "same-origin")

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<PornhubVideo> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = categoryUrl ?: "https://www.pornhub.com/video"
            val connector = if (baseUrl.contains("?")) "&" else "?"
            val url = "$baseUrl${connector}page=$page"
            Log.d(TAG, "Fetching popular videos from: $url")
            
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching popular videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<PornhubVideo> = withContext(Dispatchers.IO) {
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = "https://www.pornhub.com/video/search?search=$encodedQuery&page=$page"
            Log.d(TAG, "Searching videos: $url")
            
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error searching videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): PornhubDetail? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Fetching video details from: $videoUrl")
            val html = executeGet(videoUrl)
            val doc = Jsoup.parse(html)
            
            val title = doc.selectFirst("h1")?.text()?.trim()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: "Pornhub Video"

            val noscriptTag = doc.selectFirst("noscript:has(img.videoElementPoster)")
            val posterUrl = if (noscriptTag != null) {
                Jsoup.parse(noscriptTag.html()).selectFirst("img")?.attr("src")
            } else {
                doc.selectFirst("img.videoElementPoster")?.attr("src")
            } ?: doc.selectFirst("meta[property=og:image]")?.attr("content")

            val description = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()
            val tags = doc.select("div.tagsWrapper a").map { it.text().trim() }
            val durationText = doc.selectFirst("var.duration")?.text()?.trim()

            // Resolve sources from flashvars
            val sources = mutableListOf<PornhubSource>()
            try {
                // Try to find flashvars script - Pornhub uses different variable names
                val scriptElements = doc.select("script")
                var scriptData = ""
                for (el in scriptElements) {
                    val data = el.data()
                    if (data.contains("flashvars") || data.contains("mediaDefinitions") || data.contains("videoUrl")) {
                        scriptData = data
                        break
                    }
                }
                
                if (scriptData.isNotBlank()) {
                    // Try multiple regex patterns
                    val match = Regex("""flashvars_\d+\s*=\s*(\{.*?\});""").find(scriptData)
                        ?: Regex("""flashvars\s*=\s*(\{.*?\});""").find(scriptData)
                        ?: Regex("""var\s+flashvars\s*=\s*(\{.*?\});""").find(scriptData)
                        ?: Regex("""var\s+flashvars_[\w]+\s*=\s*(\{.+?\})\s*;""", RegexOption.DOT_MATCHES_ALL).find(scriptData)
                    
                    val jsonStr = match?.groupValues?.get(1)
                    if (!jsonStr.isNullOrBlank()) {
                        Log.d(TAG, "Found flashvars JSON, length=${jsonStr.length}")
                        val flashvarsObj = JSONObject(jsonStr)
                        if (flashvarsObj.has("mediaDefinitions")) {
                            val mediaDefinitions = flashvarsObj.getJSONArray("mediaDefinitions")
                            for (i in 0 until mediaDefinitions.length()) {
                                val media = mediaDefinitions.getJSONObject(i)
                                val format = media.optString("format", "")
                                val streamUrl = media.optString("videoUrl", "")
                                val quality = media.opt("quality")?.toString() ?: "Auto"
                                
                                if (streamUrl.isNotBlank()) {
                                    val label = when (format) {
                                        "hls" -> "HLS Stream ($quality)"
                                        "mp4" -> "Direct MP4 ($quality)"
                                        else -> "Pornhub Source ($quality)"
                                    }
                                    sources.add(
                                        PornhubSource(
                                            name = label,
                                            url = streamUrl,
                                            quality = quality
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        Log.w(TAG, "flashvars found in script but JSON extraction failed")
                    }
                } else {
                    Log.w(TAG, "No flashvars script found - page may be bot-challenged")
                }
            } catch (jsonEx: Exception) {
                Log.e(TAG, "Failed parsing player flashvars: ${jsonEx.message}", jsonEx)
            }
            
            if (sources.isEmpty()) {
                try {
                    Log.d(TAG, "Scraping failed or bot-challenged. Trying yt-dlp fallback...")
                    val ytdl = com.yausername.youtubedl_android.YoutubeDL.getInstance()
                    
                    val request = com.yausername.youtubedl_android.YoutubeDLRequest(videoUrl)
                    request.addOption("--add-header", "Referer:https://www.pornhub.com/")
                    request.addOption("--add-header", "Cookie:${getCookiesString()}")
                    request.addOption("--dump-json")
                    request.addOption("--no-check-certificate")
                    
                    val info = ytdl.getInfo(request)
                    
                    val infoUrl = info.url
                    if (!infoUrl.isNullOrBlank()) {
                        val quality = if (info.height > 0) "${info.height}p" else "Auto"
                        val ext = info.ext ?: "mp4"
                        val label = if (ext.contains("m3u8") || infoUrl.contains(".m3u8")) "HLS Stream ($quality)" else "Direct MP4 ($quality)"
                        sources.add(
                            PornhubSource(
                                name = "$label (yt-dlp)",
                                url = infoUrl,
                                quality = quality
                            )
                        )
                    }
                    
                    info.formats?.forEach { format ->
                        val formatUrl = format.url
                        if (!formatUrl.isNullOrBlank()) {
                            val fHeight = format.height
                            val fExt = format.ext ?: "mp4"
                            val fQuality = if (fHeight > 0) "${fHeight}p" else "Auto"
                            val label = if (fExt.contains("m3u8") || formatUrl.contains(".m3u8")) "HLS Stream ($fQuality)" else "Direct MP4 ($fQuality)"
                            if (sources.none { it.url == formatUrl }) {
                                sources.add(
                                    PornhubSource(
                                        name = "$label (yt-dlp)",
                                        url = formatUrl,
                                        quality = fQuality
                                    )
                                )
                            }
                        }
                    }
                } catch (ytEx: Exception) {
                    Log.e(TAG, "yt-dlp fallback failed: ${ytEx.message}", ytEx)
                }
            }
            
            // Sort sources: direct MP4 first, HLS second, highest quality first
            sources.sortWith(compareBy({ it.name.contains("HLS") }, {
                val qNumber = it.quality?.replace(Regex("[^0-9]"), "")?.toIntOrNull() ?: 0
                -qNumber
            }))

            PornhubDetail(
                title = title,
                url = videoUrl,
                posterUrl = posterUrl,
                views = doc.selectFirst("span.views var")?.text()?.trim(),
                rating = doc.selectFirst("span.rating var")?.text()?.trim(),
                duration = durationText,
                tags = tags,
                description = description,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error getting video details: ${e.message}", e)
            null
        }
    }

    private fun parseVideoGrid(doc: Document): List<PornhubVideo> {
        val list = mutableListOf<PornhubVideo>()
        doc.select("li.pcVideoListItem, li.videoBox, div.videoBox, li[data-video-vkey], li.videoblock").forEach { element ->
            try {
                val linkElement = element.selectFirst("a[href*='view_video.php']")
                    ?: element.selectFirst("a")
                val href = linkElement?.attr("href") ?: return@forEach
                val finalUrl = if (href.startsWith("/")) "https://www.pornhub.com$href" else href
                
                val img = element.selectFirst("img")
                val title = img?.attr("alt") 
                    ?: element.selectFirst("span.title a")?.text()?.trim()
                    ?: linkElement?.attr("title")?.trim()
                    ?: "Pornhub Video"
                
                val posterUrl = img?.attr("data-image")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-mediumthumb")?.takeIf { it.isNotBlank() } 
                    ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-thumb")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                
                val duration = element.selectFirst("span.duration, var.duration")?.text()?.trim()
                val views = element.selectFirst("span.views, .views var")?.text()?.trim()
                val rating = element.selectFirst("span.rating, .rating var, div.value")?.text()?.trim()
                
                if (title.isNotBlank() && !title.matches(Regex("""\d+:\d+"""))) {
                    list.add(
                        PornhubVideo(
                            title = title,
                            url = finalUrl,
                            posterUrl = posterUrl,
                            duration = duration,
                            views = views,
                            rating = rating
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing single video element: ${e.message}")
            }
        }
        return list.distinctBy { it.url }
    }
}

