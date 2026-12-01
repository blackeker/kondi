package com.myanim.kondi.data.download.resolve

import android.net.Uri
import android.util.Log
import com.myanim.kondi.data.turkifsalar.TurkIfsalarRepository
import java.net.URLDecoder

class TurkIfsalarResolver(
    private val repository: TurkIfsalarRepository = TurkIfsalarRepository()
) : StreamResolver {

    override val id: String = "turkifsalar"

    override fun canHandle(url: String): Boolean {
        if (url.startsWith("turkifsalar://resolve")) return true
        val lower = url.lowercase()
        return lower.contains("turkifsalar") && (lower.contains("/video/") || lower.contains("/izle/"))
    }

    override suspend fun resolve(targetUrl: String, context: ResolveContext): ResolvedStream {
        val rawVideoUrl = extractRawUrl(targetUrl)
        Log.d(TAG, "Resolving TurkIfsalar URL: $rawVideoUrl")

        val details = repository.getVideoDetails(rawVideoUrl)
        val sources = details?.sources ?: emptyList()
        if (sources.isEmpty()) {
            throw IllegalStateException("TurkIfsalar iÃ§in video kaynaÄŸÄ± bulunamadÄ±!")
        }

        val selected = sources.firstOrNull()
            ?: throw IllegalStateException("TurkIfsalar kaynak seÃ§ilemedi!")

        val streamUrl = selected.url
        val kind = HeaderPolicy.detectKind(streamUrl)
        val headers = HeaderPolicy.getHeadersForUrl(streamUrl)

        return ResolvedStream(
            streamUrl = streamUrl,
            headers = headers,
            kind = kind,
            sourceName = selected.quality ?: ""
        )
    }

    private fun extractRawUrl(targetUrl: String): String {
        if (targetUrl.startsWith("turkifsalar://resolve")) {
            val uri = try { Uri.parse(targetUrl) } catch (_: Exception) { null }
            val queryUrl = uri?.getQueryParameter("url")
            if (!queryUrl.isNullOrBlank()) {
                return URLDecoder.decode(queryUrl, "UTF-8")
            }
        }
        return targetUrl
    }

    companion object {
        private const val TAG = "TurkIfsalarResolver"
    }
}

