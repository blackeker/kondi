package com.myanim.kondi.data.turkporno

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
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class TurkPornoScraper {
    companion object {
        private const val TAG = "TurkPornoScraper"
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        private const val MAIN_URL = "https://turkporno.com"
    }

    private suspend fun executeGet(url: String, referer: String = MAIN_URL): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    private fun fixUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return if (url.startsWith("/")) "$MAIN_URL$url" else url
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<TurkPornoVideo> = withContext(Dispatchers.IO) {
        try {
            val base = categoryUrl ?: "$MAIN_URL/videos/"
            val url = if (page == 1) {
                base
            } else {
                val cleanBase = if (base.endsWith("/")) base else "$base/"
                "${cleanBase}$page/"
            }
            Log.d(TAG, "Fetching TurkPorno popular videos: $url")
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching TurkPorno videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<TurkPornoVideo> = withContext(Dispatchers.IO) {
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = if (page == 1) {
                "$MAIN_URL/search/$encodedQuery/"
            } else {
                "$MAIN_URL/search/$encodedQuery/$page/"
            }
            Log.d(TAG, "Searching TurkPorno: $url")
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error searching TurkPorno: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): TurkPornoDetail? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Fetching TurkPorno video details: $videoUrl")
            val html = executeGet(videoUrl)
            val doc = Jsoup.parse(html)

            val title = doc.selectFirst("h1.entry-title")?.text()?.trim()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: "TurkPorno Video"

            val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            
            val description = doc.selectFirst("meta[property=og:description]")?.attr("content")
                ?.substringAfter("HD izle. ")?.trim()

            val yearText = doc.selectFirst("div#video-date")?.text()?.substringAfter(", ")?.trim()
            val year = yearText?.toIntOrNull()

            val tags = doc.select("div.tags a").map { it.text().trim() }
            
            val scoreText = doc.selectFirst("div.percentage")?.text()?.replace("%", "")?.trim()
            val score = scoreText

            val durationText = doc.selectFirst("span.runtime")?.text()?.split(" ")?.firstOrNull()?.trim()
            val duration = durationText?.toIntOrNull()

            val recommendations = doc.select("div.under-video-block article, article.loop-video").mapNotNull { element ->
                try {
                    val rLink = element.selectFirst("a")
                    val rHref = rLink?.attr("href") ?: return@mapNotNull null
                    val rTitle = element.selectFirst("header span")?.text() ?: rLink.attr("title") ?: "Video"
                    val rPoster = element.attr("data-main-thumb").takeIf { it.isNotBlank() }
                        ?: element.selectFirst("img")?.attr("data-lazy-src")
                        ?: element.selectFirst("img")?.attr("src")
                    
                    val rScoreText = element.selectFirst("div.rating-bar span")?.text()?.replace("%", "")
                    
                    TurkPornoVideo(
                        title = rTitle,
                        url = fixUrl(rHref),
                        posterUrl = fixUrl(rPoster),
                        score = rScoreText
                    )
                } catch (e: Exception) {
                    null
                }
            }

            val actors = doc.select("div#video-actors a").map { it.text().trim() }

            val sources = mutableListOf<TurkPornoSource>()

            // 1. Direct flashvars check (Kernel Video Sharing / kt_player embedded in TurkPorno)
            try {
                val flashvarsRegex = Regex("""video_url:\s*['"]([^'"]+)['"]""")
                val flashvarsAltRegex = Regex("""video_alt_url:\s*['"]([^'"]+)['"]""")
                val flashvarsAlt2Regex = Regex("""video_alt_url2:\s*['"]([^'"]+)['"]""")

                val mainVideo = flashvarsRegex.find(html)?.groupValues?.get(1)
                val altVideo = flashvarsAltRegex.find(html)?.groupValues?.get(1)
                val alt2Video = flashvarsAlt2Regex.find(html)?.groupValues?.get(1)

                if (!mainVideo.isNullOrBlank()) {
                    sources.add(TurkPornoSource(name = "Varsayılan (480p)", url = fixUrl(mainVideo), quality = "480p"))
                }
                if (!altVideo.isNullOrBlank()) {
                    sources.add(TurkPornoSource(name = "HD (720p)", url = fixUrl(altVideo), quality = "720p"))
                }
                if (!alt2Video.isNullOrBlank()) {
                    sources.add(TurkPornoSource(name = "Full HD (1080p)", url = fixUrl(alt2Video), quality = "1080p"))
                }
            } catch (e: Exception) {
                Log.d(TAG, "Flashvars extraction failed: ${e.message}")
            }

            // Extract embed URL
            // Real URL is in data-litespeed-src, data-src, or meta[itemprop=embedURL]
            val iframeEl = doc.selectFirst("iframe")
            val iframeUrl = iframeEl?.let { el ->
                // Try data-litespeed-src first (LiteSpeed lazy load)
                el.attr("data-litespeed-src").takeIf { it.isNotBlank() && it != "about:blank" }
                    ?: el.attr("data-src").takeIf { it.isNotBlank() && it != "about:blank" }
                    ?: el.attr("data-lazy-src").takeIf { it.isNotBlank() && it != "about:blank" }
                    ?: el.attr("src").takeIf { it.isNotBlank() && it != "about:blank" }
            } ?: doc.selectFirst("meta[itemprop=embedURL]")?.attr("content")

            if (!iframeUrl.isNullOrBlank()) {
                Log.d(TAG, "Found main iframe URL: $iframeUrl")
                if (iframeUrl.contains("player.php")) {
                    val video1 = iframeUrl.substringAfter("url1=").substringBefore("&")
                    val video2 = iframeUrl.substringAfter("url2=")
                    
                    resolveExtractorSource(video1, sources)
                    resolveExtractorSource(video2, sources)
                } else {
                    resolveExtractorSource(iframeUrl, sources)
                }
            } else {
                Log.w(TAG, "No iframe URL found on page")
            }

            TurkPornoDetail(
                title = title,
                url = videoUrl,
                posterUrl = poster,
                description = description,
                year = year,
                score = score,
                duration = duration,
                tags = tags,
                actors = actors,
                recommendations = recommendations,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error getting TurkPorno details: ${e.message}", e)
            null
        }
    }

    private suspend fun resolveExtractorSource(url: String, sourcesList: MutableList<TurkPornoSource>) {
        if (url.isBlank()) return
        Log.d(TAG, "Resolving source URL: $url")
        
        if (url.contains("plyr.upns.live")) {
            try {
                val id = when {
                    url.contains("#") -> url.substringAfter("#")
                    url.contains("id=") -> url.substringAfter("id=").substringBefore("&")
                    else -> url.substringAfterLast("/")
                }
                val apiRes = executeGet("https://plyr.upns.live/api/v1/video?id=$id", referer = "https://plyr.upns.live/")
                val cleanRes = apiRes.trim()
                
                val key = "kiemtienmua911ca"
                val iv = "1234567890oiuytr"
                val hexData = if (cleanRes.length % 2 != 0) cleanRes.dropLast(1) else cleanRes
                
                val decrypted = decryptAES(hexData, key, iv)
                Log.d(TAG, "Upns decrypted: $decrypted")
                
                val json = JSONObject(decrypted)
                val videoUrl = json.optString("cf", "").takeIf { it.isNotBlank() } ?: json.optString("source", "")
                
                if (videoUrl.isNotBlank()) {
                    sourcesList.add(
                        TurkPornoSource(
                            name = "UpnsLive HLS",
                            url = videoUrl,
                            quality = "720p"
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error resolving UpnsLive source: ${e.message}")
            }
        } else if (url.contains("veev.to")) {
            try {
                // Fetch page
                val pageHtml = executeGet(url, referer = "https://veev.to/")
                val mediaId = url.split("/").lastOrNull { it.isNotEmpty() }?.substringBefore("?") ?: ""
                
                // Find encrypted string
                val regex = Regex("""[\.\s'](?:fc|_vvto\[[^\]]*)(?:['\]]*)?\s*[:=]\s*['"]([^'"]+)""")
                val encodedStrings = regex.findAll(pageHtml).map { it.groupValues[1] }.toList()
                
                var ch: String? = null
                for (f in encodedStrings.reversed()) {
                    val decoded = veevDecode(f)
                    if (decoded != f) {
                        ch = decoded
                        break
                    }
                }
                
                if (ch != null) {
                    val tArrays = buildArray(ch)
                    if (tArrays.isNotEmpty()) {
                        val tArray = tArrays[0]
                        val apiUrl = "https://veev.to/dl?op=player_api&cmd=gi&file_code=${URLEncoder.encode(mediaId, "UTF-8")}&ch=${URLEncoder.encode(ch, "UTF-8")}&ie=1"
                        
                        val apiResponse = executeGet(apiUrl, referer = url)
                        val jsonResponse = JSONObject(apiResponse)
                        
                        if (jsonResponse.optString("status") == "success") {
                            val fileObj = jsonResponse.optJSONObject("file")
                            if (fileObj != null && fileObj.optString("file_status") == "OK") {
                                val dvArray = fileObj.optJSONArray("dv")
                                if (dvArray != null) {
                                    for (i in 0 until dvArray.length()) {
                                        val source = dvArray.getJSONObject(i)
                                        val encodedUrl = source.optString("s")
                                        if (encodedUrl.isNotEmpty()) {
                                            val firstDecode = veevDecode(encodedUrl)
                                            val finalUrl = decodeUrl(firstDecode, tArray)
                                            if (finalUrl.startsWith("http")) {
                                                val quality = source.optString("vid_title", "720p")
                                                sourcesList.add(
                                                    TurkPornoSource(
                                                        name = "VeevTo ($quality)",
                                                        url = finalUrl,
                                                        quality = quality
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error resolving VeevTo source: ${e.message}")
            }
        }
    }

    private fun decryptAES(hexData: String, keyStr: String, ivStr: String): String {
        val key = SecretKeySpec(keyStr.toByteArray(Charsets.UTF_8), "AES")
        val iv = IvParameterSpec(ivStr.toByteArray(Charsets.UTF_8))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, key, iv)
        val encryptedBytes = hexData.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val decryptedBytes = cipher.doFinal(encryptedBytes)
        return String(decryptedBytes, Charsets.UTF_8)
    }

    private fun veevDecode(encoded: String): String {
        val result = mutableListOf<String>()
        val lut = mutableMapOf<Int, String>()
        var n = 256
        var c = encoded[0].toString()
        result.add(c)

        for (char in encoded.substring(1)) {
            val code = char.code
            val nc = if (code < 256) {
                char.toString()
            } else {
                lut[code] ?: (c + c[0])
            }
            result.add(nc)
            lut[n] = c + nc[0]
            n++
            c = nc
        }
        return result.joinToString("")
    }

    private fun buildArray(encoded: String): List<List<Int>> {
        val d = mutableListOf<List<Int>>()
        val chars = encoded.toCharArray().toMutableList()
        if (chars.isEmpty()) return d

        var count = chars.removeAt(0).toString().toIntOrNull() ?: 0
        while (count > 0) {
            val currentArray = mutableListOf<Int>()
            for (i in 0 until count) {
                if (chars.isEmpty()) break
                val charValue = chars.removeAt(0).toString()
                val intValue = charValue.toIntOrNull() ?: 0
                currentArray.add(0, intValue)
            }
            d.add(currentArray)
            if (chars.isEmpty()) break
            count = chars.removeAt(0).toString().toIntOrNull() ?: 0
        }
        return d
    }

    private fun hexToString(hex: String): String {
        val cleanHex = hex.trim()
        val paddedHex = if (cleanHex.length % 2 != 0) "0$cleanHex" else cleanHex
        val bytes = paddedHex.chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun decodeUrl(encoded: String, tArray: List<Int>): String {
        var ds = encoded
        for (t in tArray) {
            if (t == 1) {
                ds = ds.reversed()
            }
            ds = hexToString(ds)
            ds = ds.replace("dXRmOA==", "")
        }
        return ds
    }

    private fun parseVideoGrid(doc: Document): List<TurkPornoVideo> {
        val list = mutableListOf<TurkPornoVideo>()
        doc.select("div.thumb.item, div.item, div.videos-list article, article.loop-video, div.loop-video").forEach { element ->
            try {
                val link = element.selectFirst("a[href*='/video/']") ?: element.selectFirst("a")
                val href = link?.attr("href") ?: return@forEach
                val finalUrl = fixUrl(href)
                if (!finalUrl.contains("/video/")) return@forEach

                val img = link.selectFirst("img") ?: element.selectFirst("img")
                val title = link.attr("title").takeIf { it.isNotBlank() }
                    ?: element.selectFirst("div.title, header span, h3")?.text()?.trim()
                    ?: img?.attr("alt")?.takeIf { it.isNotBlank() }
                    ?: "TurkPorno Video"

                val poster = img?.attr("data-webp")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-original")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                    ?: element.attr("data-main-thumb").takeIf { it.isNotBlank() }

                val scoreText = element.selectFirst("div.rating-bar span, div.qualtiy")?.text()?.replace("%", "")?.trim()
                val durationText = element.selectFirst("div.time, span.runtime")?.text()?.trim()

                if (title.isNotBlank()) {
                    list.add(
                        TurkPornoVideo(
                            title = title,
                            url = finalUrl,
                            posterUrl = fixUrl(poster),
                            score = scoreText,
                            duration = durationText
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing TurkPorno element: ${e.message}")
            }
        }
        return list.distinctBy { it.url }
    }
}

