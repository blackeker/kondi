package com.myanim.kondi.data.download.resolve

class DirectStreamResolver : StreamResolver {

    override val id: String = "direct"

    override fun canHandle(url: String): Boolean {
        // Fallback resolver for any HTTP/HTTPS URL
        return url.startsWith("http://") || url.startsWith("https://")
    }

    override suspend fun resolve(targetUrl: String, context: ResolveContext): ResolvedStream {
        val kind = HeaderPolicy.detectKind(targetUrl)
        val headers = HeaderPolicy.getHeadersForUrl(targetUrl)

        return ResolvedStream(
            streamUrl = targetUrl,
            headers = headers,
            kind = kind,
            sourceName = "Direct"
        )
    }
}

