package com.myanim.kondi.data.download.resolve

import android.net.Uri
import android.util.Log
import com.myanim.kondi.data.hentaizm.HentaizmRepository
import java.net.URLDecoder

class HentaizmResolver(
    private val repository: HentaizmRepository = HentaizmRepository()
) : StreamResolver {

    override val id: String = "hentaizm"

    override fun canHandle(url: String): Boolean {
        if (url.startsWith("hentaizm://resolve")) return true
        val lower = url.lowercase()
        return lower.contains("hentaizm") && (lower.contains("/izle/") || lower.contains("/anime/") || lower.contains("bolum"))
    }

    override suspend fun resolve(targetUrl: String, context: ResolveContext): ResolvedStream {
        val rawEpisodeUrl = extractRawEpisodeUrl(targetUrl)
        Log.d(TAG, "Resolving episode URL: $rawEpisodeUrl (original target: $targetUrl)")

        val sources = repository.getVideoSources(rawEpisodeUrl)
        if (sources.isEmpty()) {
            throw IllegalStateException("BÃ¶lÃ¼m iÃ§in hiÃ§bir video kaynaÄŸÄ± bulunamadÄ±! Oturumunuz sona ermiÅŸ olabilir.")
        }

        val preferredHost = context.preferredHost?.lowercase()
        val prioritized = sources.sortedByDescending { src ->
            val u = src.url.lowercase()
            var score = 0
            when {
                u.contains("videa") || u.contains("videa.hu") -> score = 4
                u.contains("cloud.mail.ru") || u.contains("cloclo") -> score = 3
                u.contains(".m3u8") -> score = 2
                u.contains(".mp4") -> score = 1
            }
            if (preferredHost != null && u.contains(preferredHost)) {
                score += 10
            }
            score
        }

        val selected = prioritized.firstOrNull()
            ?: throw IllegalStateException("Kaynaklar arasÄ±ndan uygun akÄ±ÅŸ seÃ§ilemedi!")

        val streamUrl = selected.url
        val kind = HeaderPolicy.detectKind(streamUrl)
        val headers = HeaderPolicy.getHeadersForUrl(streamUrl)

        // Ensure active Hentaizm domain as referer if needed by embedder
        if (!streamUrl.contains("cloud.mail.ru") && !streamUrl.contains("cloclo")) {
            val activeBase = repository.getActiveDomain()
            headers["Referer"] = "$activeBase/"
        }

        Log.d(TAG, "Resolved stream: ${selected.name} -> $streamUrl (Kind: $kind)")

        return ResolvedStream(
            streamUrl = streamUrl,
            headers = headers,
            kind = kind,
            sourceName = selected.name
        )
    }

    private fun extractRawEpisodeUrl(targetUrl: String): String {
        if (targetUrl.startsWith("hentaizm://resolve")) {
            val uri = try { Uri.parse(targetUrl) } catch (_: Exception) { null }
            val queryUrl = uri?.getQueryParameter("url")
            if (!queryUrl.isNullOrBlank()) {
                return URLDecoder.decode(queryUrl, "UTF-8")
            }
        }
        return targetUrl
    }

    companion object {
        private const val TAG = "HentaizmResolver"
    }
}

