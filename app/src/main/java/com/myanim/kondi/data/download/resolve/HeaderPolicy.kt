package com.myanim.kondi.data.download.resolve

import java.net.URI

object HeaderPolicy {
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

    fun getHeadersForUrl(url: String, customReferer: String? = null): MutableMap<String, String> {
        val headers = mutableMapOf<String, String>()
        headers["User-Agent"] = USER_AGENT

        val uri = try { URI(url) } catch (_: Exception) { null }
        val host = uri?.host?.lowercase() ?: ""
        val lowerUrl = url.lowercase()

        val referer = when {
            customReferer != null -> customReferer
            lowerUrl.contains("doodstream") || lowerUrl.contains("dood.") -> "https://doodstream.com/"
            lowerUrl.contains("uqload") -> "https://uqload.io/"
            lowerUrl.contains("cloud.mail.ru") || lowerUrl.contains("cloclo") -> "https://cloud.mail.ru/"
            lowerUrl.contains("tau-video") || host.contains("tau-video") || lowerUrl.contains(".cfd") || lowerUrl.contains("alwine") -> "https://tau-video.xyz/"
            lowerUrl.contains("animecix") || host.contains("animecix") -> "https://animecix.net/"
            lowerUrl.contains("sibnet") -> "https://video.sibnet.ru/"
            lowerUrl.contains("ok.ru") || lowerUrl.contains("odnoklassniki") -> "https://ok.ru/"
            lowerUrl.contains("pornhub.com") || host.contains("pornhub") || host.contains("phncdn") -> "https://www.pornhub.com/"
            lowerUrl.contains("doeda") || host.contains("doeda") -> "https://www.doeda.one/"
            lowerUrl.contains("jetplayer") || host.contains("jetplayer") -> "https://www.doeda.one/"
            lowerUrl.contains("turkifsahub") || host.contains("turkifsahub") -> "https://turkifsahub.com/"
            lowerUrl.contains("veev.to") -> "https://veev.to/"
            lowerUrl.contains("upns.live") -> "https://plyr.upns.live/"
            lowerUrl.contains("vidmoly") || host.contains("vidmoly") -> "https://vidmoly.net/"
            lowerUrl.contains("vmeas.cloud") || host.contains("vmeas.cloud") -> "https://vidmoly.net/"
            lowerUrl.contains("videa.hu") || host.contains("videa") -> "https://videa.hu/"
            lowerUrl.contains("asyaturk") || host.contains("asyaturk") -> "https://oynat.asyaturk.org/"
            lowerUrl.contains("abyss.to") || host.contains("abyss.to") -> "https://abyss.to/"
            lowerUrl.contains("turkporno") || host.contains("turkporno") -> "https://turkporno129.cfd/"
            host.contains("hentaizm") -> "https://${host}/"
            host.isNotBlank() -> "https://$host/"
            else -> "https://www.google.com/"
        }
        headers["Referer"] = referer

        if (lowerUrl.contains("pornhub") || host.contains("pornhub") || host.contains("phncdn")) {
            headers["Cookie"] = "hasVisited=1; accessAgeDisclaimerPH=1; platform=pc; bs=1; cookiesBannerSeen=1"
        }

        if (lowerUrl.contains("cloud.mail.ru") || lowerUrl.contains("cloclo")) {
            headers["Origin"] = "https://cloud.mail.ru"
            headers["Accept"] = "*/*"
            headers["Sec-Fetch-Dest"] = "empty"
            headers["Sec-Fetch-Mode"] = "cors"
            headers["Sec-Fetch-Site"] = "cross-site"
        }

        return headers
    }

    fun detectKind(url: String): StreamKind {
        val lower = url.lowercase()
        return when {
            lower.contains("uqload") ||
            lower.contains("dood") ||
            lower.contains("sibnet") ||
            lower.contains("ok.ru") ||
            lower.contains("odnoklassniki") ||
            lower.contains("streamtape") ||
            lower.contains("voe.sx") ||
            lower.contains("/voe/") -> StreamKind.YTDLP

            lower.contains(".m3u8") -> StreamKind.HLS
            else -> StreamKind.DIRECT
        }
    }
}

