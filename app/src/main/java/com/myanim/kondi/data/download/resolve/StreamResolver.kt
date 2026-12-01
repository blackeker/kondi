package com.myanim.kondi.data.download.resolve

enum class StreamKind {
    HLS,
    DIRECT,
    YTDLP
}

data class ResolvedStream(
    val streamUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val kind: StreamKind = StreamKind.DIRECT,
    val sourceName: String = "",
    val expiresHintMs: Long? = null
)

data class ResolveContext(
    val preferredHost: String? = null,
    val quality: String? = null,
    val sessionCookies: Map<String, String> = emptyMap()
)

interface StreamResolver {
    val id: String
    fun canHandle(url: String): Boolean
    suspend fun resolve(targetUrl: String, context: ResolveContext): ResolvedStream
}

object StreamResolverRegistry {
    private val resolvers = mutableListOf<StreamResolver>()

    init {
        // Register in order: more specific first, fallback direct resolver last
        register(HentaizmResolver())
        register(TurkPornoResolver())
        register(TurkIfsalarResolver())
        register(DirectStreamResolver())
    }

    @Synchronized
    fun register(resolver: StreamResolver) {
        resolvers.removeAll { it.id == resolver.id }
        // Insert specific resolvers before the direct fallback
        val directIndex = resolvers.indexOfFirst { it.id == "direct" }
        if (directIndex >= 0 && resolver.id != "direct") {
            resolvers.add(directIndex, resolver)
        } else {
            resolvers.add(resolver)
        }
    }

    fun findResolver(url: String): StreamResolver? {
        return resolvers.firstOrNull { it.canHandle(url) }
    }

    suspend fun resolve(url: String, context: ResolveContext = ResolveContext()): ResolvedStream {
        val resolver = findResolver(url)
            ?: throw IllegalArgumentException("Desteklenmeyen URL iÃ§in Ã§Ã¶zÃ¼cÃ¼ bulunamadÄ±: $url")
        return resolver.resolve(url, context)
    }
}

