package com.myanim.kondi.data.turkifsalar

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

class TurkIfsalarScraper {
    companion object {
        private const val TAG = "TurkIfsalarScraper"
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient
        private const val USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0.1 Safari/605.1.15"
        private const val MAIN_URL = "https://turkifsalar2.site"
    }

    private suspend fun executeGet(url: String, referer: String = MAIN_URL, asJson: Boolean = false): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)

        if (asJson) {
            builder.header("Accept", "application/json")
        }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    private fun fixUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return if (url.startsWith("/")) "$MAIN_URL$url" else url
    }

    suspend fun getPopularVideos(page: Int = 1, categoryUrl: String? = null): List<TurkIfsalarVideo> = withContext(Dispatchers.IO) {
        try {
            val base = categoryUrl ?: "$MAIN_URL/kategori/turk-ifsa"
            val url = if (page == 1) {
                base
            } else {
                val cleanBase = if (base.endsWith("/")) base else "$base/"
                "${cleanBase}page/$page/"
            }
            Log.d(TAG, "Fetching TurkIfsalar category videos: $url")
            val html = executeGet(url)
            val doc = Jsoup.parse(html)
            parseVideoGrid(doc)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching TurkIfsalar popular videos: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun searchVideos(query: String, page: Int = 1): List<TurkIfsalarVideo> = withContext(Dispatchers.IO) {
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            // 1. Önce doğrudan video arama API'sini çağır
            val videoApiUrl = "$MAIN_URL/api/videos?page=$page&query=$encodedQuery"
            Log.d(TAG, "Searching TurkIfsalar via video API: $videoApiUrl")
            val jsonResponse = executeGet(videoApiUrl, asJson = true)

            val parsedVideos = try {
                val jsonObject = org.json.JSONObject(jsonResponse)
                val jsonArray = jsonObject.optJSONArray("videos") ?: org.json.JSONArray()
                val list = mutableListOf<TurkIfsalarVideo>()
                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    val title = item.optString("title", "Video")
                    val slug = item.optString("slug", "")
                    val thumb = item.optString("thumbnail_url", "").replace("\\/", "/")
                    if (slug.isNotBlank()) {
                        list.add(
                            TurkIfsalarVideo(
                                title = title,
                                url = "$MAIN_URL/shorts/$slug",
                                posterUrl = fixUrl(thumb)
                            )
                        )
                    }
                }
                list
            } catch (_: Exception) {
                emptyList()
            }

            if (parsedVideos.isNotEmpty()) return@withContext parsedVideos

            // 2. Yedek: /api/search endpoint'ini dene
            val apiUrl = "$MAIN_URL/api/search?q=$encodedQuery&sort=relevant"
            Log.d(TAG, "Searching TurkIfsalar via API: $apiUrl")
            val searchResponse = executeGet(apiUrl, asJson = true)

            val videoRegex = Regex("""\{"id":"[^"]+","title":"([^"]+)","slug":"([^"]+)"[^}]+?"thumbnail_url":"([^"]+)"""")
            val aramaCevap = videoRegex.findAll(searchResponse).map { match ->
                val title = match.groupValues[1]
                val slug = match.groupValues[2]
                val posterUrl = match.groupValues[3].replace("\\/", "/")
                val videoHref = "$MAIN_URL/shorts/$slug"

                TurkIfsalarVideo(
                    title = title,
                    url = videoHref,
                    posterUrl = fixUrl(posterUrl)
                )
            }.toList()
            aramaCevap
        } catch (e: Exception) {
            Log.e(TAG, "Error searching TurkIfsalar: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getVideoDetails(videoUrl: String): TurkIfsalarDetail? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Fetching TurkIfsalar details from: $videoUrl")
            val htmlText = executeGet(videoUrl)
            val doc = Jsoup.parse(htmlText)

            val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?: doc.selectFirst("h1")?.text()?.trim()
                ?: "TurkIfsalar Video"

            val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            val description = doc.selectFirst("meta[property=og:description]")?.attr("content")

            // Parse recommendations using regex in HTML script content
            val videoRegex = Regex("""\\\"title\\\":\\\"([^\\\"]+)\\\",\\\"slug\\\":\\\"([^\\\"]+)\\\"(?:,\\\"description\\\":\\\"([^\\\"]*)\\\")?.*?\\\"thumbnail_url\\\":\\\"([^\\\"]+)\\\"""")
            val recommendations = videoRegex.findAll(htmlText).mapNotNull { match ->
                val recTitle = match.groupValues[1]
                val recSlug  = match.groupValues[2]
                val recThumb = match.groupValues[4].replace("\\u0026", "&").replace("\\/", "/")

                if (videoUrl.contains(recSlug)) return@mapNotNull null

                val recVideoUrl = "$MAIN_URL/shorts/$recSlug"
                TurkIfsalarVideo(
                    title = recTitle,
                    url = recVideoUrl,
                    posterUrl = fixUrl(recThumb)
                )
            }.toList().distinctBy { it.url }

            val sources = mutableListOf<TurkIfsalarSource>()
            val directVideoUrl = doc.selectFirst("meta[property=og:video]")?.attr("content")
            if (!directVideoUrl.isNullOrBlank()) {
                sources.add(
                    TurkIfsalarSource(
                        name = "TurkIfsalar M3U8 Stream",
                        url = fixUrl(directVideoUrl),
                        quality = "720p"
                    )
                )
            }

            TurkIfsalarDetail(
                title = title,
                url = videoUrl,
                posterUrl = poster,
                description = description,
                recommendations = recommendations,
                sources = sources
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error getting TurkIfsalar video details: ${e.message}", e)
            null
        }
    }

    private fun parseVideoGrid(doc: Document): List<TurkIfsalarVideo> {
        val list = mutableListOf<TurkIfsalarVideo>()
        doc.select("a.video-card-hover, article a, div.video-card a").forEach { element ->
            try {
                val href = element.attr("href").takeIf { it.isNotBlank() }
                    ?: element.selectFirst("a")?.attr("href")
                    ?: return@forEach
                val finalUrl = fixUrl(href)

                val title = element.selectFirst("h3")?.text()?.trim()
                    ?: element.selectFirst("h2")?.text()?.trim()
                    ?: element.attr("title").trim().takeIf { it.isNotBlank() }
                    ?: "TurkIfsalar Video"

                val poster = element.selectFirst("img")?.attr("src")
                    ?: element.selectFirst("img")?.attr("data-src")

                if (title.isNotBlank()) {
                    list.add(
                        TurkIfsalarVideo(
                            title = title,
                            url = finalUrl,
                            posterUrl = fixUrl(poster)
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing single TurkIfsalar element: ${e.message}")
            }
        }
        return list.distinctBy { it.url }
    }
}

