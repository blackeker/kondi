package com.myanim.kondi.data.youtube

import android.util.Log
import com.myanim.kondi.data.download.YtDlpDownloader
import com.myanim.kondi.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class YouTubeRepository {

    companion object {
        private const val TAG = "YouTubeRepository"
        private const val INNERTUBE_SEARCH_URL = "https://www.youtube.com/youtubei/v1/search"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

        private val YOUTUBE_ID_REGEX = Regex(
            """(?:youtube\.com\/(?:[^\/]+\/.+\/|(?:v|e(?:mbed)?)\/|.*[?&]v=)|youtu\.be\/|youtube\.com\/shorts\/)([^"&?/\s]{11})"""
        )
    }

    private val client = NetworkUtils.sharedClient
    private val ytDlpDownloader = YtDlpDownloader()

    /**
     * Extracts an 11-character YouTube video ID from various URL formats.
     */
    fun extractVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.length == 11 && trimmed.matches(Regex("^[a-zA-Z0-9_-]{11}$"))) {
            return trimmed
        }
        val match = YOUTUBE_ID_REGEX.find(trimmed)
        return match?.groupValues?.get(1)
    }

    fun isYouTubeUrl(input: String): Boolean {
        val lower = input.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be")
    }

    /**
     * Searches YouTube using InnerTube API (no API key required).
     */
    suspend fun searchVideos(query: String): List<YouTubeVideo> = withContext(Dispatchers.IO) {
        val results = mutableListOf<YouTubeVideo>()
        try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20240101.00.00")
                        put("hl", "tr")
                        put("gl", "TR")
                    })
                })
                put("query", query)
            }

            val request = Request.Builder()
                .url(INNERTUBE_SEARCH_URL)
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            val response = client.newCall(request).execute()
            val bodyString = response.body?.string() ?: return@withContext emptyList()
            if (!response.isSuccessful) {
                Log.e(TAG, "Search request failed with code: ${response.code}")
                return@withContext emptyList()
            }

            val root = JSONObject(bodyString)
            val sections = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnSearchResultsRenderer")
                ?.optJSONObject("primaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return@withContext emptyList()

            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i)?.optJSONObject("itemSectionRenderer") ?: continue
                val items = sec.optJSONArray("contents") ?: continue
                for (j in 0 until items.length()) {
                    val v = items.optJSONObject(j)?.optJSONObject("videoRenderer") ?: continue
                    val vid = v.optString("videoId")
                    if (vid.isNullOrBlank()) continue

                    val title = v.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: v.optJSONObject("title")?.optString("simpleText") ?: "YouTube Video"

                    val owner = v.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: v.optJSONObject("longBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: "YouTube"

                    val duration = v.optJSONObject("lengthText")?.optString("simpleText")
                    val views = v.optJSONObject("shortViewCountText")?.optString("simpleText")
                        ?: v.optJSONObject("viewCountText")?.optString("simpleText")
                    val pub = v.optJSONObject("publishedTimeText")?.optString("simpleText")

                    val thumbs = v.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
                        thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
                    } else {
                        "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                    }

                    val avatarThumbs = v.optJSONObject("channelThumbnailSupportedRenderers")
                        ?.optJSONObject("channelThumbnailWithLinkRenderer")
                        ?.optJSONObject("thumbnail")
                        ?.optJSONArray("thumbnails")
                    val avatarUrl = if (avatarThumbs != null && avatarThumbs.length() > 0) {
                        avatarThumbs.optJSONObject(avatarThumbs.length() - 1)?.optString("url")
                    } else null

                    results.add(
                        YouTubeVideo(
                            id = vid,
                            title = title,
                            channelTitle = owner,
                            channelAvatarUrl = avatarUrl,
                            duration = duration,
                            viewCount = views,
                            uploadDate = pub,
                            thumbnailUrl = thumbUrl ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Search error for query '$query': ${e.message}", e)
        }
        return@withContext results
    }

    /**
     * Gets fast autocomplete suggestions from Google's suggestion service.
     */
    suspend fun getSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=$encoded"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                val arr = JSONArray(body)
                if (arr.length() > 1) {
                    val items = arr.optJSONArray(1) ?: return@withContext emptyList()
                    val list = mutableListOf<String>()
                    for (i in 0 until items.length()) {
                        list.add(items.getString(i))
                    }
                    return@withContext list
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get suggestions: ${e.message}")
        }
        return@withContext emptyList()
    }

    /**
     * Resolves a direct playable stream URL for player playback.
     */
    suspend fun resolveStreamUrl(watchUrl: String): String? = withContext(Dispatchers.IO) {
        return@withContext ytDlpDownloader.getStreamUrl(watchUrl)
    }

    /**
     * Fetches dynamic download quality options directly from YouTube using yt-dlp metadata.
     */
    suspend fun fetchDynamicDownloadOptions(watchUrl: String): List<YouTubeDownloadOption> = withContext(Dispatchers.IO) {
        try {
            val info = ytDlpDownloader.getInfo(watchUrl)
            if (info != null && !info.formats.isNullOrEmpty()) {
                val dynamic = parseDynamicFormats(info)
                if (dynamic.isNotEmpty()) {
                    return@withContext dynamic
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Dynamic options fetch failed: ${e.message}")
        }
        return@withContext getDownloadOptions()
    }

    private fun parseDynamicFormats(info: com.yausername.youtubedl_android.mapper.VideoInfo): List<YouTubeDownloadOption> {
        val result = mutableListOf<YouTubeDownloadOption>()
        val formats = info.formats ?: return emptyList()

        // 1. Calculate best audio size for merging
        val bestAudio = formats.filter { it.vcodec == "none" || it.height <= 0 }
            .maxByOrNull { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate }
        val audioBytes = bestAudio?.let { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate } ?: 0L

        // Audio options
        val mp3SizeStr = if (audioBytes > 0) " • ~${formatFileSize(audioBytes)}" else ""
        result.add(
            YouTubeDownloadOption(
                id = "mp3_high",
                title = "MP3 Müzik",
                subtitle = "320 kbps • En Yüksek Ses Kalitesi$mp3SizeStr",
                qualityType = QualityType.AUDIO,
                formatString = "bestaudio[ext=m4a]/bestaudio/best",
                extension = ".mp3",
                badge = "MP3 320K",
                isAudioOnly = true
            )
        )
        result.add(
            YouTubeDownloadOption(
                id = "m4a_fast",
                title = "M4A Ses",
                subtitle = "128 kbps • Hızlı İndirme & Net Ses$mp3SizeStr",
                qualityType = QualityType.AUDIO,
                formatString = "bestaudio[ext=m4a]/bestaudio/best",
                extension = ".m4a",
                badge = "M4A",
                isAudioOnly = true
            )
        )

        // 2. Video formats
        val videoFormats = formats.filter { 
            it.height > 0 && it.vcodec != "none" 
        }

        // Group by distinct heights sorted descending (e.g. 2160, 1440, 1080, 720, 480, 360)
        val heights = videoFormats.map { it.height }
            .distinct()
            .sortedDescending()

        for (h in heights) {
            // Find the best stream for this height
            val stream = videoFormats.filter { it.height == h }
                .maxByOrNull { (it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate) + (it.fps.toLong() * 1000000L) }
            val fps = stream?.fps ?: 30
            val is60fps = fps >= 50
            val vBytes = stream?.let { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate } ?: 0L
            val totalBytes = if (vBytes > 0) vBytes + audioBytes else 0L
            val sizeStr = if (totalBytes > 0) " • ~${formatFileSize(totalBytes)}" else ""

            val (title, badge, resLabel) = when {
                h >= 2160 -> Triple("4K Ultra HD", if (is60fps) "4K 60FPS" else "4K UHD", "3840x2160")
                h >= 1440 -> Triple("2K Quad HD", if (is60fps) "2K 60FPS" else "2K QHD", "2560x1440")
                h >= 1080 -> Triple(if (is60fps) "1080p60 Full HD" else "1080p Full HD", if (is60fps) "1080P 60FPS" else "1080P FHD", "1920x1080")
                h >= 720 -> Triple(if (is60fps) "720p60 HD" else "720p HD", if (is60fps) "720P 60FPS" else "720P HD", "1280x720")
                h >= 480 -> Triple("480p Standart", "480P", "854x480")
                h >= 360 -> Triple("360p Hızlı", "360P", "640x360")
                h >= 240 -> Triple("240p Tasarruf", "240P", "426x240")
                else -> Triple("${h}p", "${h}P", "${h}p")
            }

            val formatString = "bv*[height=$h]+ba/bv*[height<=$h]+ba/b[height<=$h]/b"

            result.add(
                YouTubeDownloadOption(
                    id = "${h}p",
                    title = title,
                    subtitle = "$resLabel • Kristal Netliğinde$sizeStr",
                    qualityType = QualityType.VIDEO,
                    formatString = formatString,
                    extension = ".mp4",
                    badge = badge
                )
            )
        }

        return result
    }

    private fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return ""
        val mb = bytes.toDouble() / (1024 * 1024)
        return if (mb >= 1024) {
            String.format(java.util.Locale.US, "%.1f GB", mb / 1024)
        } else {
            String.format(java.util.Locale.US, "%.0f MB", mb)
        }
    }

    /**
     * Standard Kondi download quality presets.
     */
    fun getDownloadOptions(): List<YouTubeDownloadOption> = listOf(
        // --- SES / MÜZİK ---
        YouTubeDownloadOption(
            id = "mp3_high",
            title = "MP3 Müzik",
            subtitle = "320 kbps • En Yüksek Ses Kalitesi",
            qualityType = QualityType.AUDIO,
            formatString = "bestaudio[ext=m4a]/bestaudio/best",
            extension = ".mp3",
            badge = "MP3 320K",
            isAudioOnly = true
        ),
        YouTubeDownloadOption(
            id = "m4a_fast",
            title = "M4A Ses",
            subtitle = "128 kbps • Hızlı İndirme & Net Ses",
            qualityType = QualityType.AUDIO,
            formatString = "bestaudio[ext=m4a]/bestaudio/best",
            extension = ".m4a",
            badge = "M4A",
            isAudioOnly = true
        ),
        // --- VİDEO ---
        YouTubeDownloadOption(
            id = "1080p",
            title = "1080p Full HD",
            subtitle = "1920x1080 • Kristal Netliğinde Görüntü",
            qualityType = QualityType.VIDEO,
            formatString = "bv*[height=1080]+ba/bv*[height<=1080]+ba/b[height<=1080]/b",
            extension = ".mp4",
            badge = "1080P FHD"
        ),
        YouTubeDownloadOption(
            id = "720p",
            title = "720p HD",
            subtitle = "1280x720 • Önerilen Standart HD",
            qualityType = QualityType.VIDEO,
            formatString = "bv*[height=720]+ba/bv*[height<=720]+ba/b[height<=720]/b",
            extension = ".mp4",
            badge = "720P HD"
        ),
        YouTubeDownloadOption(
            id = "480p",
            title = "480p Standart",
            subtitle = "854x480 • Dengeli Dosya Boyutu",
            qualityType = QualityType.VIDEO,
            formatString = "bv*[height=480]+ba/bv*[height<=480]+ba/b[height<=480]/b",
            extension = ".mp4",
            badge = "480P"
        ),
        YouTubeDownloadOption(
            id = "360p",
            title = "360p Hızlı",
            subtitle = "640x360 • Düşük Veri & Çok Hızlı",
            qualityType = QualityType.VIDEO,
            formatString = "bv*[height=360]+ba/bv*[height<=360]+ba/b[height<=360]/b",
            extension = ".mp4",
            badge = "360P"
        )
    )
}
