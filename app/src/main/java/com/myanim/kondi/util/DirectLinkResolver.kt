package com.myanim.kondi.util

import android.net.Uri

sealed class ResolvedLink {
    data class Animecix(val animeId: Int, val rawUrl: String) : ResolvedLink()
    data class Hentaizm(val detailUrl: String) : ResolvedLink()
    data class Provider(val providerId: String, val detailUrl: String, val isSeries: Boolean) : ResolvedLink()
    data class DirectVideo(val videoUrl: String, val title: String) : ResolvedLink()
    data class YouTube(val videoId: String, val rawUrl: String) : ResolvedLink()
    data class Unknown(val rawUrl: String) : ResolvedLink()

    fun getDisplayName(): String {
        return when (this) {
            is YouTube -> "YouTube Video ($videoId)"
            is Animecix -> "AnimeciX (Anime #$animeId)"
            is Hentaizm -> "Hentaizm"
            is Provider -> {
                val pName = when (providerId.lowercase()) {
                    "hdfilmcehennemi" -> "HDFilmCehennemi"
                    "dizipal" -> "Dizipal"
                    "sezonlukdizi" -> "SezonlukDizi"
                    "hdkore" -> "HDKore"
                    "jetfilmizle" -> "JetFilm"
                    "pornhub" -> "Pornhub"
                    "turkporno" -> "TurkPorno"
                    else -> providerId.replaceFirstChar { it.uppercase() }
                }
                if (isSeries) "$pName (Dizi)" else "$pName (Film / Video)"
            }
            is DirectVideo -> "Doğrudan Video Akışı"
            is Unknown -> "Bilinmeyen Bağlantı"
        }
    }
}

object DirectLinkResolver {
    fun resolve(inputUrl: String): ResolvedLink {
        val url = inputUrl.trim()
        if (url.isBlank()) return ResolvedLink.Unknown(url)

        val lower = url.lowercase()

        // 0. YouTube
        if (lower.contains("youtube.com") || lower.contains("youtu.be")) {
            val vid = com.myanim.kondi.data.youtube.YouTubeRepository().extractVideoId(url)
            if (vid != null) {
                return ResolvedLink.YouTube(vid, url)
            }
        }

        // 1. AnimeciX (e.g. https://animecix.tv/titles/123-naruto or /titles/123)
        if (lower.contains("animecix")) {
            val titleMatch = Regex("""/titles/(\d+)""").find(url)
            val id = titleMatch?.groupValues?.get(1)?.toIntOrNull()
            if (id != null) {
                return ResolvedLink.Animecix(id, url)
            }
        }

        // 2. Hentaizm
        if (lower.contains("hentaizm")) {
            return ResolvedLink.Hentaizm(url)
        }

        // 3. HDFilmCehennemi (e.g. https://www.hdfilmcehennemi.nl/dizi/the-mentalist-izle-8/)
        if (lower.contains("hdfilmcehennemi") || lower.contains("hdcehennemi")) {
            val isSeries = lower.contains("/dizi/") || lower.contains("sezon") || lower.contains("bolum")
            return ResolvedLink.Provider("HDFilmCehennemi", url, isSeries)
        }

        // 4. Dizipal
        if (lower.contains("dizipal")) {
            val isSeries = lower.contains("/dizi/") || lower.contains("sezon") || lower.contains("bolum")
            return ResolvedLink.Provider("Dizipal", url, isSeries)
        }

        // 5. SezonlukDizi
        if (lower.contains("sezonlukdizi")) {
            val isSeries = true
            return ResolvedLink.Provider("SezonlukDizi", url, isSeries)
        }

        // 6. HDKore
        if (lower.contains("hdkore")) {
            val isSeries = lower.contains("/dizi/") || lower.contains("bolum") || lower.contains("ep=")
            return ResolvedLink.Provider("HDKore", url, isSeries)
        }

        // 7. JetFilm / Film Makinesi / FullHDFilm
        if (lower.contains("filmmakinesi")) {
            return ResolvedLink.Provider("FilmMakinesi", url, false)
        }
        if (lower.contains("fullhdfilmizlesene")) {
            return ResolvedLink.Provider("FullHDFilm", url, false)
        }
        if (lower.contains("filmmodu")) {
            return ResolvedLink.Provider("FilmModu", url, false)
        }

        // 8. Adult providers if applicable
        if (lower.contains("pornhub.com")) {
            return ResolvedLink.Provider("Pornhub", url, false)
        }
        if (lower.contains("turkporno")) {
            return ResolvedLink.Provider("TurkPorno", url, false)
        }

        // 9. Direct video stream (.mp4 / .m3u8)
        if (lower.endsWith(".mp4") || lower.endsWith(".m3u8") || lower.contains(".m3u8?")) {
            val fileName = try {
                Uri.parse(url).lastPathSegment ?: "Video"
            } catch (_: Exception) { "Video" }
            return ResolvedLink.DirectVideo(url, fileName)
        }

        // Fallback: Default to HDFilmCehennemi provider
        val isSeries = lower.contains("/dizi/") || lower.contains("sezon") || lower.contains("bolum") || lower.contains("episode")
        return ResolvedLink.Provider("HDFilmCehennemi", url, isSeries)
    }
}
