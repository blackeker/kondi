package com.myanim.kondi.data.hentaizm

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HentaizmExtractors(private val client: OkHttpClient) {
    private val TAG = "HentaizmExtractors"
    private val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

    companion object {
        private const val VIDEA_STATIC_SECRET = "xHb0ZvME5q8CBcoQi6AngerDu3FGO9fkUlwPmLVY_RTzj2hJIS4NasXWKy1td7p"

        fun rc4(cipher: ByteArray, key: String): String {
            val S = ByteArray(256) { it.toByte() }
            val K = key.toByteArray(Charsets.UTF_8)
            var j = 0
            for (i in 0 until 256) {
                j = (j + S[i] + K[i % K.size]) and 0xFF
                S[i] = S[j].also { S[j] = S[i] }
            }
            val result = ByteArray(cipher.size)
            var i = 0
            j = 0
            for (n in cipher.indices) {
                i = (i + 1) and 0xFF
                j = (j + S[i]) and 0xFF
                S[i] = S[j].also { S[j] = S[i] }
                val Kbyte = S[(S[i] + S[j]) and 0xFF]
                result[n] = (cipher[n].toInt() xor Kbyte.toInt()).toByte()
            }
            return result.toString(Charsets.UTF_8)
        }
    }

    /**
     * Resolves and extracts direct stream URLs from Videa (videa.hu)
     */
    /**
     * Resolves rcdn.asyazin.com (New Hentaizm Primary Video Delivery System)
     */
    suspend fun resolveRcdnAsyazin(url: String): List<HentaizmSource> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Resolving rcdn.asyazin URL: $url")
            val uri = java.net.URI(url)
            val queryParams = uri.query?.split("&")?.associate {
                val parts = it.split("=")
                parts[0] to (if (parts.size > 1) parts[1] else "")
            } ?: emptyMap()
            val id = queryParams["id"] ?: ""
            val source = queryParams["source"] ?: "videa"
            val resolverUrl = "https://rcdn.asyazin.com/resolver.php?id=$id&source=$source"

            val jsonStr = executeGet(
                resolverUrl,
                referer = url,
                headers = mapOf("X-Requested-With" to "XMLHttpRequest")
            )
            val json = org.json.JSONObject(jsonStr)
            val results = mutableListOf<HentaizmSource>()
            if (json.optString("status") == "success") {
                val sourcesArray = json.optJSONArray("sources")
                if (sourcesArray != null && sourcesArray.length() > 0) {
                    for (i in 0 until sourcesArray.length()) {
                        val obj = sourcesArray.getJSONObject(i)
                        var src = obj.optString("src")
                        val quality = obj.optString("quality", "1080p")
                        if (src.startsWith("//")) src = "https:$src"
                        if (src.isNotBlank()) {
                            results.add(HentaizmSource(name = "Hentaizm ($quality)", url = src, quality = quality))
                        }
                    }
                } else {
                    var singleSrc = json.optString("src")
                    if (singleSrc.startsWith("//")) singleSrc = "https:$singleSrc"
                    if (singleSrc.isNotBlank()) {
                        results.add(HentaizmSource(name = "Hentaizm (1080p)", url = singleSrc, quality = "1080p"))
                    }
                }
            }
            Log.d(TAG, "rcdn.asyazin resolved ${results.size} streams")
            results
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving rcdn.asyazin: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun resolveVidea(url: String): List<HentaizmSource> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Resolving Videa URL: $url")
            
            // Get player page
            val playerUrl = if (url.contains("videa.hu/player")) {
                url
            } else {
                val pageContent = executeGet(url)
                val iframeRegex = Regex("<iframe.*?src=\\\"(/player\\?[^\\\"]+)\\\"")
                val matchedPath = iframeRegex.find(pageContent)?.groupValues?.get(1)
                if (matchedPath != null) {
                    url.substringBefore("/videa.hu") + matchedPath
                } else {
                    url
                }
            }

            val playerHtml = executeGet(playerUrl, referer = url)
            
            // Extract Nonce
            val nonceRegex = Regex("_xt\\s*=\\s*\\\"([^\\\"]+)\\\"")
            val nonce = nonceRegex.find(playerHtml)?.groupValues?.get(1)
                ?: throw Exception("Videa nonce not found")
                
            val l = nonce.substring(0, 32)
            val s = nonce.substring(32)
            var result = ""
            for (i in 0 until 32) {
                val idx = VIDEA_STATIC_SECRET.indexOf(l[i])
                result += s[i - (idx - 31)]
            }

            val randomSeed = (1..8).map { ('A'..'Z') + ('a'..'z') + ('0'..'9') }
                .joinToString("") { it[(0 until 62).random()].toString() }
                
            val tParam = result.substring(0, 16)
            val vId = url.substringAfterLast("v=")
            val xmlApiUrl = "https://videa.hu/player/xml?v=$vId&_s=$randomSeed&_t=$tParam"
            
            // Fetch configuration XML
            val xmlResponse = executeGetWithHeaders(xmlApiUrl, playerUrl)
            val xmlBody = xmlResponse.body ?: ""
            
            val xmlString = if (xmlBody.trimStart().startsWith("<?xml")) {
                xmlBody
            } else {
                val b64 = Base64.decode(xmlBody, Base64.DEFAULT)
                val key = result.substring(16) + randomSeed + xmlResponse.headers["x-videa-xs"]
                rc4(b64, key)
            }

            val db = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            val doc = db.parse(ByteArrayInputStream(xmlString.toByteArray(Charsets.UTF_8)))
            
            val videoNodes = doc.getElementsByTagName("video")
            if (videoNodes.length == 0) {
                Log.w(TAG, "resolveVidea: XML parsed successfully but no '<video>' element found. Decrypted XML contents: $xmlString")
                throw Exception("Video element not found in XML response")
            }
            
            val video = videoNodes.item(0) as? Element
                ?: throw Exception("Failed to cast video node to Element")
                
            val titleNodes = video.getElementsByTagName("title")
            val title = if (titleNodes.length > 0) titleNodes.item(0).textContent else "Hentai Video"

            val sources = doc.getElementsByTagName("video_source")
            val hashValuesList = doc.getElementsByTagName("hash_values")
            val hashValues = if (hashValuesList.length > 0) hashValuesList.item(0) as? Element else null
            
            val results = mutableListOf<HentaizmSource>()
            for (i in 0 until sources.length) {
                val src = sources.item(i) as Element
                var videoUrl = src.textContent
                val name = src.getAttribute("name")
                val exp = src.getAttribute("exp")
                
                if (hashValues != null && hashValues.getElementsByTagName("hash_value_$name").length > 0) {
                    val hash = hashValues.getElementsByTagName("hash_value_$name").item(0)?.textContent
                    videoUrl = videoUrl + (if (videoUrl.contains("?")) "&" else "?") + "md5=$hash&expires=$exp"
                }
                
                val finalUrl = if (videoUrl.startsWith("//")) "https:$videoUrl" else videoUrl
                results.add(HentaizmSource(name = "$title ($name)", url = finalUrl, quality = name))
            }
            results
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving Videa: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Resolves and extracts direct stream URLs from CloudMailRu (cloud.mail.ru)
     */
    suspend fun resolveCloudMailRu(url: String): List<HentaizmSource> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Resolving CloudMailRu URL: $url")
            val headers = mapOf(
                "Accept" to "*/*",
                "Connection" to "keep-alive",
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "cross-site",
                "Origin" to "https://cloud.mail.ru",
                "User-Agent" to USER_AGENT,
            )
            
            val publicId = url.substringAfter("public/")
            val vidIdEnc = Base64.encodeToString(publicId.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            
            val pageContent = executeGet(url, headers = headers)
            val regex = Regex("videowl_view\":\\{\"count\":\"1\",\"url\":\"([^\"]*)\"\\}", RegexOption.IGNORE_CASE)
            val videoMatch = regex.find(pageContent)?.groupValues?.get(1) 
                ?: throw Exception("CloudMailRu stream matcher failed")
                
            val masterPlaylistUrl = "$videoMatch/0p/$vidIdEnc.m3u8?double_encode=1"
            
            val sourcesList = mutableListOf<HentaizmSource>()
            
            // 1. Try to extract original direct download link
            try {
                val weblinkGetRegex = Regex("\"weblink_get\"\\s*:\\s*\\{\\s*\"count\"\\s*:\\s*\"\\d+\"\\s*,\\s*\"url\"\\s*:\\s*\"([^\"]+)\"")
                val weblinkRegex = Regex("\"weblink\"\\s*:\\s*\"([^\"]+)\"")
                
                val weblinkGetUrl = weblinkGetRegex.find(pageContent)?.groupValues?.get(1)
                val weblinkId = weblinkRegex.find(pageContent)?.groupValues?.get(1)
                
                if (!weblinkGetUrl.isNullOrBlank() && !weblinkId.isNullOrBlank()) {
                    val directDownloadUrl = if (weblinkGetUrl.endsWith("/")) "$weblinkGetUrl$weblinkId" else "$weblinkGetUrl/$weblinkId"
                    
                    val escapedId = java.util.regex.Pattern.quote(weblinkId)
                    val sizeRegex = Regex("\"name\"\\s*:\\s*\"[^\"]+\"\\s*,\\s*\"weblink\"\\s*:\\s*\"$escapedId\"\\s*,\\s*\"size\"\\s*:\\s*(\\d+)")
                    val sizeMatch = sizeRegex.find(pageContent)
                    val sizeBytes = sizeMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    
                    val sizeLabel = if (sizeBytes > 0) {
                        " (~${(sizeBytes / (1024.0 * 1024.0)).toInt()}MB)"
                    } else {
                        ""
                    }
                    
                    sourcesList.add(
                        HentaizmSource(
                            name = "CloudMailRu - Orijinal MP4$sizeLabel",
                            url = directDownloadUrl,
                            quality = "Orijinal"
                        )
                    )
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Failed to resolve direct original MP4: ${ex.message}")
            }
            
            // 2. Resolve sub-qualities from HLS master playlist
            try {
                val playlistContent = executeGet(masterPlaylistUrl, headers = headers)
                val lines = playlistContent.lines().map { it.trim() }
                if (lines.any { it.contains("#EXT-X-STREAM-INF") }) {
                    var i = 0
                    while (i < lines.size) {
                        val line = lines[i]
                        if (line.contains("#EXT-X-STREAM-INF")) {
                            val bandwidth = Regex("BANDWIDTH=(\\d+)")
                                .find(line)
                                ?.groupValues?.get(1)
                                ?.toIntOrNull() ?: 0
                                
                            val resolution = Regex("RESOLUTION=([\\dx]+)")
                                .find(line)
                                ?.groupValues?.get(1) ?: "Bilinmiyor"
                                
                            var nextUrlIndex = i + 1
                            var foundUrl: String? = null
                            while (nextUrlIndex < lines.size) {
                                val nextLine = lines[nextUrlIndex].trim()
                                if (nextLine.isNotEmpty()) {
                                    if (!nextLine.startsWith("#")) {
                                        foundUrl = nextLine
                                        break
                                    }
                                }
                                nextUrlIndex++
                            }
                            
                            if (foundUrl != null) {
                                val resolvedUrl = resolveRelativeUrl(foundUrl, masterPlaylistUrl)
                                
                                val qualityLabel = when {
                                    resolution.contains("1920") || resolution.contains("1080") -> "1080p"
                                    resolution.contains("1280") || resolution.contains("720") -> "720p"
                                    resolution.contains("854") || resolution.contains("480") -> "480p"
                                    resolution.contains("640") || resolution.contains("360") -> "360p"
                                    resolution.contains("426") || resolution.contains("240") -> "240p"
                                    else -> if (bandwidth >= 3000000) "1080p" else if (bandwidth >= 1500000) "720p" else if (bandwidth >= 800000) "480p" else "360p"
                                }
                                
                                val sizeEstimate = when (qualityLabel) {
                                    "1080p" -> " (~1.5GB)"
                                    "720p" -> " (~700MB)"
                                    "480p" -> " (~400MB)"
                                    "360p" -> " (~250MB)"
                                    else -> ""
                                }
                                
                                val cleanUrl = if (resolvedUrl.contains("double_encode")) {
                                    val queryStart = resolvedUrl.indexOf('?')
                                    if (queryStart != -1) {
                                        val basePart = resolvedUrl.substring(0, queryStart)
                                        val queryPart = resolvedUrl.substring(queryStart + 1)
                                        val cleanQuery = queryPart.split("&")
                                            .filter { !it.startsWith("double_encode") }
                                            .joinToString("&")
                                        if (cleanQuery.isNotEmpty()) "$basePart?$cleanQuery" else basePart
                                    } else resolvedUrl
                                } else {
                                    resolvedUrl
                                }
                                
                                sourcesList.add(
                                    HentaizmSource(
                                        name = "CloudMailRu - HLS Stream $qualityLabel$sizeEstimate",
                                        url = resolvedUrl,
                                        quality = qualityLabel
                                    )
                                )
                            }
                        }
                        i++
                    }
                }
            } catch (playlistEx: Exception) {
                Log.e(TAG, "Failed to resolve sub-qualities, fallback to auto: ${playlistEx.message}")
            }
            
            if (sourcesList.isEmpty()) {
                sourcesList.add(HentaizmSource(name = "CloudMailRu - Auto", url = masterPlaylistUrl, quality = "Auto"))
            }
            
            sourcesList
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving CloudMailRu: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Resolves VidMoly embeds (vidmoly.net / vmeas.cloud).
     *
     * The embed page exposes a JW Player `sources: [{ file: 'https://.../master.m3u8' }]`
     * entry. The m3u8 is the actual playable/downloadable stream.
     */
    suspend fun resolveVidMoly(streamUrl: String, referer: String? = null): List<HentaizmSource> {
        return try {
            val url = if (streamUrl.startsWith("//")) "https:$streamUrl" else streamUrl
            val activeReferer = referer ?: com.myanim.kondi.data.download.resolve.HeaderPolicy.getHeadersForUrl(url)["Referer"]
            val html = executeGet(url, referer = activeReferer)

            val fileMatch = Regex("""sources\s*:\s*\[\s*\{[^}]*?file\s*:\s*['"]([^'"]+)['"]""").find(html)
                ?: Regex("""file\s*:\s*['"]([^'"]+\.m3u8[^'"]*)['"]""").find(html)

            val rawFile = fileMatch?.groupValues?.get(1)
            if (rawFile.isNullOrBlank()) {
                Log.w(TAG, "resolveVidMoly: no source found in $url")
                return emptyList()
            }

            val resolved = resolveRelativeUrl(rawFile.replace("&amp;", "&"), url)
            Log.d(TAG, "resolveVidMoly: resolved -> $resolved")
            listOf(HentaizmSource(name = "VidMoly - HLS", url = resolved, quality = "Auto"))
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving VidMoly: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Resolves OK.ru (odnoklassniki) embeds.
     *
     * The embed page embeds a JSON blob in a `data-options` attribute that carries the
     * direct mp4 URLs. Newer builds expose them under "videos"/"movie" metadata.
     */
    suspend fun resolveOkRu(streamUrl: String, referer: String? = null): List<HentaizmSource> {
        return try {
            val url = if (streamUrl.startsWith("//")) "https:$streamUrl" else streamUrl
            val activeReferer = referer ?: com.myanim.kondi.data.download.resolve.HeaderPolicy.getHeadersForUrl(url)["Referer"]
            val html = executeGet(url, referer = activeReferer)

            val sources = mutableListOf<HentaizmSource>()

            // Preferred: JSON metadata inside data-options / options attributes.
            Regex("""data-options\s*=\s*["']([^"']+)["']""").findAll(html).forEach { m ->
                val json = m.groupValues[1]
                    .replace("&quot;", "\"")
                    .replace("&amp;", "&")
                    .replace("&#39;", "'")
                Regex("""https?://[^"'\\]+\.mp4[^"'\\]*""").findAll(json).forEach { v ->
                    val link = v.value.replace("\\/", "/")
                    if (link.isNotBlank() && sources.none { it.url == link }) {
                        sources.add(HentaizmSource(name = "OK.ru - MP4", url = link, quality = "Auto"))
                    }
                }
            }

            // Fallback: raw mp4 links present directly in the page.
            if (sources.isEmpty()) {
                Regex("""https?://[^"'\\\s<>]+\.mp4[^"'\\\s<>]*""").findAll(html).forEach { v ->
                    val link = v.value.replace("\\/", "/").replace("&amp;", "&")
                    if (link.isNotBlank() && sources.none { it.url == link }) {
                        sources.add(HentaizmSource(name = "OK.ru - MP4", url = link, quality = "Auto"))
                    }
                }
            }

            Log.d(TAG, "resolveOkRu: found ${sources.size} source(s)")
            sources
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving OK.ru: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Resolves Abyss (abyss.to / oynat.asyaturk.org) embeds.
     *
     * The player page is a thin wrapper that ultimately serves an HLS master playlist.
     */
    suspend fun resolveAbyss(streamUrl: String, videoId: String? = null, referer: String? = null): List<HentaizmSource> {
        return try {
            val url = if (streamUrl.startsWith("//")) "https:$streamUrl" else streamUrl
            val activeReferer = referer ?: com.myanim.kondi.data.download.resolve.HeaderPolicy.getHeadersForUrl(url)["Referer"]
            val html = executeGet(url, referer = activeReferer)

            val candidates = mutableListOf<String>()
            Regex("""https?://[^"'\\\s<>]+\.m3u8[^"'\\\s<>]*""").findAll(html).forEach {
                candidates.add(it.value.replace("\\/", "/").replace("&amp;", "&"))
            }
            Regex("""file\s*[:=]\s*['"]([^'"]+\.m3u8[^'"]*)['"]""").findAll(html).forEach {
                candidates.add(resolveRelativeUrl(it.groupValues[1].replace("&amp;", "&"), url))
            }

            if (candidates.isEmpty() && !videoId.isNullOrBlank()) {
                // Abyss embeds route through /v/<id>; try that as a last resort.
                try {
                    val abyssHtml = executeGet("https://abyss.to/v/$videoId", referer = activeReferer)
                    Regex("""https?://[^"'\\\s<>]+\.m3u8[^"'\\\s<>]*""").findAll(abyssHtml).forEach {
                        candidates.add(it.value.replace("\\/", "/").replace("&amp;", "&"))
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "resolveAbyss: abyss.to fallback failed: ${e.message}")
                }
            }

            val distinct = candidates.distinct()
            Log.d(TAG, "resolveAbyss: found ${distinct.size} candidate(s)")
            distinct.map { HentaizmSource(name = "Abyss - HLS", url = it, quality = "Auto") }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving Abyss: ${e.message}", e)
            emptyList()
        }
    }

    private fun resolveRelativeUrl(url: String, baseUrl: String): String {
        val resolved = try {
            val baseUri = java.net.URI(baseUrl.substringBefore("?"))
            val resolvedUri = baseUri.resolve(url.substringBefore("?")).normalize()
            resolvedUri.toString()
        } catch (e: Exception) {
            when {
                url.startsWith("http://") || url.startsWith("https://") -> url.substringBefore("?")
                url.startsWith("/") -> {
                    val protocol = baseUrl.substringBefore("://")
                    val domain = baseUrl.substringAfter("://").substringBefore("/")
                    "$protocol://$domain${url.substringBefore("?")}"
                }
                else -> {
                    val cleanBaseUrl = baseUrl.substringBefore("?")
                    val basePath = cleanBaseUrl.substringBeforeLast("/")
                    "$basePath/${url.substringBefore("?")}"
                }
            }
        }
        
        val finalUrl = if (baseUrl.contains("?") && !url.contains("?")) {
            val query = baseUrl.substringAfter("?")
            "$resolved?$query"
        } else if (url.contains("?")) {
            val query = url.substringAfter("?")
            "$resolved?$query"
        } else {
            resolved
        }
        return finalUrl
    }

    private fun executeGet(url: String, referer: String? = null, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        if (referer != null) builder.header("Referer", referer)
        headers.forEach { (k, v) -> builder.header(k, v) }
        
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP Failed: ${response.code}")
            return response.body?.string() ?: ""
        }
    }

    private data class HttpResponse(val body: String?, val headers: Map<String, String>)

    private fun executeGetWithHeaders(url: String, referer: String? = null): HttpResponse {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        if (referer != null) builder.header("Referer", referer)
        
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP Failed: ${response.code}")
            val headersMap = mutableMapOf<String, String>()
            response.headers.forEach { pair ->
                headersMap[pair.first.lowercase()] = pair.second
            }
            return HttpResponse(response.body?.string(), headersMap)
        }
    }
}

