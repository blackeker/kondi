package com.myanim.kondi.data.doeda

import android.util.Log
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

class DoedaScraper {
    companion object {
        private const val TAG = "DoedaScraper"
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
    }

    private suspend fun executeGet(url: String, referer: String = "https://www.doeda.one/"): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    private suspend fun executePost(url: String, formBody: FormBody, referer: String): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .post(formBody)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<DoedaVideo> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = categoryUrl ?: "https://www.doeda.one"
            val url = if (baseUrl == "https://www.doeda.one" || baseUrl == "https://www.doeda.one/") {
                "https://www.doeda.one/page/$page/"
            } else {
                val cleanedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
                "${cleanedBase}page/$page/"
            }
            Log.d(TAG, "Fetching Doeda videos from: $url")
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching Doeda videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<DoedaVideo> = withContext(Dispatchers.IO) {
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = "https://www.doeda.one/page/$page/?s=$encodedQuery"
            Log.d(TAG, "Searching Doeda: $url")
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error searching Doeda: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): DoedaDetail? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Fetching Doeda video details from: $videoUrl")
            val html = executeGet(videoUrl)
            val doc = Jsoup.parse(html)

            val title = doc.selectFirst("h1.entry-title")?.text()?.trim()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: "Doeda Video"

            val postRegex = Regex(pattern = "\\{\"@type\":\"ImageObject\",\"url\":\"([^\"]*)\",", options = setOf(RegexOption.IGNORE_CASE))
            val posterUrl = postRegex.find(html)?.groupValues?.get(1)
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")

            val description = doc.selectFirst("div.entry-content.rich-content p")?.text()?.trim()
            val yearText = doc.selectFirst("span.time")?.text()?.substringAfterLast(" ")?.trim()
            val year = yearText?.toIntOrNull()
            val tags = doc.select("#extras a").map { it.text().trim() }

            val sources = mutableListOf<DoedaSource>()

            // Find JetPlayer iframe - check both src and og:video meta
            val iframeEl = doc.selectFirst("iframe")
            val iframeUrl = iframeEl?.attr("src")?.takeIf { it.isNotBlank() && it != "about:blank" }
                ?: iframeEl?.attr("data-litespeed-src")?.takeIf { it.isNotBlank() }
                ?: iframeEl?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("meta[property=og:video]")?.attr("content")

            if (!iframeUrl.isNullOrBlank()) {
                Log.d(TAG, "Found JetPlayer iframe URL: $iframeUrl")
                try {
                    // Extract vid hash directly from URL param - avoids domain whitelist fetch
                    val vidFromUrl = Regex("[?&]vid=([a-f0-9]+)").find(iframeUrl)?.groupValues?.get(1)
                    
                    if (vidFromUrl != null) {
                        Log.d(TAG, "Extracted vid from URL: $vidFromUrl")
                        // POST directly with vid hash and doeda referer
                        val form = FormBody.Builder()
                            .add("vid", vidFromUrl)
                            .add("alternative", "mp4")
                            .add("ord", "0")
                            .build()
                        
                        val ajaxResponse = executePost(
                            "https://jetplayer.net/jet/ajax_sources.php",
                            form,
                            referer = "https://www.doeda.one/"
                        )
                        Log.d(TAG, "Ajax Response: $ajaxResponse")
                        
                        val json = JSONObject(ajaxResponse)
                        val isSuccess = json.optString("status") == "true" || json.optBoolean("status", false)
                        if (isSuccess) {
                            val sourcesArray = json.optJSONArray("source")
                            if (sourcesArray != null) {
                                for (i in 0 until sourcesArray.length()) {
                                    val item = sourcesArray.getJSONObject(i)
                                    val file = item.optString("file")
                                    val label = item.optString("label", "Default")
                                    if (file.isNotBlank()) {
                                        sources.add(
                                            DoedaSource(
                                                name = "JetPlayer ($label)",
                                                url = file,
                                                quality = label
                                            )
                                        )
                                    }
                                }
                            }
                        } else {
                            // Fallback: try fetching iframe page with doeda referer
                            val iframeHtml = executeGet(iframeUrl, referer = "https://www.doeda.one/")
                            val hash = Regex("var hash = '([a-f0-9]+)'").find(iframeHtml)?.groupValues?.get(1)
                            val alt = Regex("id=\"alternative\" value=\"(\\d+)\"").find(iframeHtml)?.groupValues?.get(1) ?: "0"
                            val ord = Regex("id=\"order\" value=\"(\\d+)\"").find(iframeHtml)?.groupValues?.get(1) ?: "0"
                            if (hash != null) {
                                val form2 = FormBody.Builder()
                                    .add("vid", hash)
                                    .add("alternative", alt)
                                    .add("ord", ord)
                                    .build()
                                val resp2 = executePost("https://jetplayer.net/jet/ajax_sources.php", form2, referer = "https://www.doeda.one/")
                                val json2 = JSONObject(resp2)
                                if (json2.optBoolean("status", false)) {
                                    json2.optJSONArray("source")?.let { arr ->
                                        for (i in 0 until arr.length()) {
                                            val item = arr.getJSONObject(i)
                                            val file = item.optString("file")
                                            val label = item.optString("label", "Default")
                                            if (file.isNotBlank()) {
                                                sources.add(DoedaSource("JetPlayer ($label)", file, label))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (iframeEx: Exception) {
                    Log.e(TAG, "Error resolving iframe links: ${iframeEx.message}", iframeEx)
                }
            }

            DoedaDetail(
                title = title,
                url = videoUrl,
                posterUrl = posterUrl,
                description = description,
                year = year,
                tags = tags,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error getting Doeda video details: ${e.message}", e)
            null
        }
    }

    private fun parseVideoGrid(doc: Document): List<DoedaVideo> {
        val list = mutableListOf<DoedaVideo>()
        doc.select("div.thumb").forEach { element ->
            try {
                val link = element.selectFirst("a")
                val href = link?.attr("href") ?: return@forEach
                val finalUrl = if (href.startsWith("/")) "https://www.doeda.one$href" else href

                val title = link.attr("title").trim()
                val img = element.selectFirst("img")
                val posterUrl = img?.attr("data-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                    ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }

                // Extracted duration and other badges if they exist (Doeda sometimes puts overlays)
                val duration = element.selectFirst("span.duration")?.text()?.trim()

                if (title.isNotBlank()) {
                    list.add(
                        DoedaVideo(
                            title = title,
                            url = finalUrl,
                            posterUrl = posterUrl,
                            duration = duration
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing single Doeda element: ${e.message}")
            }
        }
        return list.distinctBy { it.url }
    }
}

