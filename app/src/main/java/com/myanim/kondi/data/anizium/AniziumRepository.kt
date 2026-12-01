package com.myanim.kondi.data.anizium

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class AniziumRepository private constructor() {

    companion object {
        const val BASE_URL = "https://api.anizium.co"
        const val ASSET_BASE = "https://x.anizium.co"
        private const val TOKEN_KEY = "hlxjl1c2w281ax473rt1ofgrvhyjvi"
        private const val CLIENT_KEY = "16ghkdz5qnwinkyebwopbd94b49xhs"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"

        @Volatile
        private var instance: AniziumRepository? = null

        fun getInstance(): AniziumRepository {
            return instance ?: synchronized(this) {
                instance ?: AniziumRepository().also { instance = it }
            }
        }

        fun fixAssetUrl(url: String?): String? {
            if (url.isNullOrBlank()) return null
            if (url.startsWith("http://") || url.startsWith("https://")) return url
            val clean = if (url.startsWith("/")) url else "/$url"
            return "$ASSET_BASE$clean"
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /**
     * Anizium API güvenlik doğrulaması (Cloudflare / API gate).
     * Gün adı (Europe/Istanbul saati) + rastgele 6 karakter + epoch ms JSON yükü
     * TOKEN_KEY ile XOR şifrelenerek hex string olarak gönderilir.
     */
    private fun generateCfControl(): String {
        return try {
            val tz = TimeZone.getTimeZone("Europe/Istanbul")
            val cal = Calendar.getInstance(tz)
            val sdf = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = tz }
            val dayName = sdf.format(cal.time).lowercase()
            val fullKey = "${TOKEN_KEY}_$dayName"

            val allowedChars = ('a'..'z') + ('0'..'9')
            val randomStr = (1..6).map { allowedChars.random() }.joinToString("")
            val payload = """{"$randomStr":${System.currentTimeMillis()}}"""

            val keyBytes = fullKey.toByteArray(Charsets.UTF_8)
            val payloadBytes = payload.toByteArray(Charsets.UTF_8)

            val xorResult = ByteArray(payloadBytes.size) { i ->
                (payloadBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte()
            }

            xorResult.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            Timber.e(e, "Anizium cf-control generation failed")
            ""
        }
    }

    private fun newRequestBuilder(url: String): Request.Builder {
        val cfToken = generateCfControl()
        return Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("device", "browser")
            .header("site", "main")
            .header("language", "tr")
            .header("Referer", "https://anizium.co/")
            .header("Origin", "https://anizium.co")
            .apply {
                if (cfToken.isNotEmpty()) {
                    header("cf-control", cfToken)
                }
            }
    }

    /**
     * Son eklenen bölümler listesi
     */
    suspend fun getLatestEpisodes(page: Int = 1): List<AniziumLatestEpisode> = withContext(Dispatchers.IO) {
        val url = "$BASE_URL/page/last-added-episodes?page=$page"
        try {
            val request = newRequestBuilder(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string() ?: return@withContext emptyList()
                val json = JSONObject(body)
                if (!json.optBoolean("success", false)) return@withContext emptyList()

                val pageObj = json.optJSONObject("page") ?: return@withContext emptyList()
                val dataArray = pageObj.optJSONArray("data") ?: return@withContext emptyList()

                val list = mutableListOf<AniziumLatestEpisode>()
                for (i in 0 until dataArray.length()) {
                    val item = dataArray.getJSONObject(i)
                    list.add(
                        AniziumLatestEpisode(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            poster = fixAssetUrl(item.optString("poster")),
                            season = item.optInt("season", 1),
                            episode = item.optInt("episode", 1)
                        )
                    )
                }
                list
            }
        } catch (e: Exception) {
            Timber.e(e, "Anizium getLatestEpisodes error")
            emptyList()
        }
    }

    /**
     * Katalog listesi:
     * - series: Tüm Animeler
     * - movie: Anime Filmleri
     * - trdub: Türkçe Dublajlı Animeler
     */
    suspend fun getCatalog(category: String = "series", page: Int = 1): List<AniziumAnime> = withContext(Dispatchers.IO) {
        val url = when (category) {
            "trdub" -> "$BASE_URL/page/catalog?id=trdub&type=sound_group&page=$page"
            "movie" -> "$BASE_URL/page/catalog?id=movie&type=type&page=$page"
            else -> "$BASE_URL/page/catalog?id=series&type=type&page=$page"
        }
        fetchAnimeList(url)
    }

    /**
     * Arama
     */
    suspend fun search(query: String): List<AniziumAnime> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$BASE_URL/page/search?value=$encoded"
        fetchAnimeList(url)
    }

    private fun fetchAnimeList(url: String): List<AniziumAnime> {
        return try {
            val request = newRequestBuilder(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string() ?: return emptyList()
                val json = JSONObject(body)
                if (!json.optBoolean("success", false)) return emptyList()

                val pageObj = json.optJSONObject("page") ?: return emptyList()
                val dataArray = pageObj.optJSONArray("data") ?: return emptyList()

                val list = mutableListOf<AniziumAnime>()
                for (i in 0 until dataArray.length()) {
                    val item = dataArray.getJSONObject(i)
                    val genreArr = item.optJSONArray("genre")
                    val genres = mutableListOf<String>()
                    if (genreArr != null) {
                        for (g in 0 until genreArr.length()) {
                            val gObj = genreArr.optJSONObject(g)
                            if (gObj != null) {
                                genres.add(gObj.optString("name"))
                            } else {
                                val gStr = genreArr.optString(g)
                                if (gStr.isNotBlank()) genres.add(gStr)
                            }
                        }
                    }

                    list.add(
                        AniziumAnime(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            poster = fixAssetUrl(item.optString("poster")),
                            type = item.optString("type", "series"),
                            overview = item.optString("overview", "").ifBlank { null },
                            genres = genres,
                            imdbPoint = if (item.has("imdbPoint") && !item.isNull("imdbPoint")) item.optDouble("imdbPoint") else null
                        )
                    )
                }
                list
            }
        } catch (e: Exception) {
            Timber.e(e, "Anizium fetchAnimeList error for url: $url")
            emptyList()
        }
    }

    /**
     * Anime detayları ve sezon/bölüm listesi
     */
    suspend fun getAnimeDetails(animeIdOrSlug: String): AniziumDetail? = withContext(Dispatchers.IO) {
        val cleanId = animeIdOrSlug.trim().trimEnd('/')
        val url = "$BASE_URL/anime/get?id=$cleanId"
        try {
            val request = newRequestBuilder(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                if (!json.optBoolean("success", false)) return@withContext null

                val data = json.optJSONObject("data") ?: return@withContext null

                val genreArr = data.optJSONArray("genre")
                val genres = mutableListOf<String>()
                if (genreArr != null) {
                    for (g in 0 until genreArr.length()) {
                        val gObj = genreArr.optJSONObject(g)
                        if (gObj != null) {
                            genres.add(gObj.optString("name"))
                        } else {
                            val gStr = genreArr.optString(g)
                            if (gStr.isNotBlank()) genres.add(gStr)
                        }
                    }
                }

                val seasonsList = mutableListOf<AniziumSeason>()
                val seasonsArr = data.optJSONArray("seasons")
                if (seasonsArr != null) {
                    for (s in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.getJSONObject(s)
                        val seasonNum = sObj.optInt("number", s + 1)
                        val epArr = sObj.optJSONArray("episodes")
                        val episodesList = mutableListOf<AniziumEpisode>()
                        if (epArr != null) {
                            for (e in 0 until epArr.length()) {
                                val eObj = epArr.getJSONObject(e)
                                episodesList.add(
                                    AniziumEpisode(
                                        id = eObj.optString("id"),
                                        name = eObj.optString("name").ifBlank { "${eObj.optInt("number", e + 1)}. Bölüm" },
                                        number = eObj.optInt("number", e + 1),
                                        overview = eObj.optString("overview", "").ifBlank { null },
                                        bannerLink = fixAssetUrl(eObj.optString("bannerLink")),
                                        seasonNumber = seasonNum
                                    )
                                )
                            }
                        }
                        seasonsList.add(
                            AniziumSeason(
                                id = sObj.optString("id"),
                                name = sObj.optString("name").ifBlank { "$seasonNum. Sezon" },
                                number = seasonNum,
                                episodes = episodesList
                            )
                        )
                    }
                }

                AniziumDetail(
                    id = data.optString("id"),
                    name = data.optString("name"),
                    detailsBanner = fixAssetUrl(data.optString("detailsBanner")),
                    poster = fixAssetUrl(data.optString("poster")),
                    overview = data.optString("overview", "").ifBlank { null },
                    genres = genres,
                    releaseYear = if (data.has("releaseYear") && !data.isNull("releaseYear")) data.optInt("releaseYear") else null,
                    type = data.optString("type", "series"),
                    imdbPoint = if (data.has("imdbPoint") && !data.isNull("imdbPoint")) data.optDouble("imdbPoint") else null,
                    seasons = seasonsList
                )
            }
        } catch (e: Exception) {
            Timber.e(e, "Anizium getAnimeDetails error for id: $animeIdOrSlug")
            null
        }
    }

    /**
     * Bölüm için video kaynaklarını ve altyazılarını çeker.
     * Sunucuları (1, 2, 4) sırayla dener.
     */
    suspend fun getVideoSources(
        animeId: String,
        season: Int = 1,
        episode: Int = 1
    ): AniziumStreamResult = withContext(Dispatchers.IO) {
        val serversToTry = listOf(1, 2, 4)
        val sources = mutableListOf<AniziumSource>()
        val subtitles = mutableListOf<AniziumSubtitle>()

        for (server in serversToTry) {
            val url = "$BASE_URL/anime/source?id=$animeId&plan=premium&season=$season&episode=$episode&server=$server"
            try {
                val request = newRequestBuilder(url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string() ?: return@use
                    val json = JSONObject(body)
                    if (!json.optBoolean("success", false)) return@use

                    // Subtitles parse
                    val subsArr = json.optJSONArray("subtitles")
                    if (subsArr != null && subtitles.isEmpty()) {
                        for (i in 0 until subsArr.length()) {
                            val subObj = subsArr.getJSONObject(i)
                            val link = subObj.optString("link")
                            val name = subObj.optString("name", "Türkçe")
                            if (link.isNotBlank()) {
                                subtitles.add(AniziumSubtitle(label = name, url = link))
                            }
                        }
                    }

                    // Groups (backblaze, trdub, etc.)
                    val groupsArr = json.optJSONArray("groups")
                    if (groupsArr != null && groupsArr.length() > 0) {
                        for (g in 0 until groupsArr.length()) {
                            val groupObj = groupsArr.getJSONObject(g)
                            val groupName = groupObj.optString("name", "Sunucu $server")
                            val platform = groupObj.optString("platform", "backblaze")
                            val itemsArr = groupObj.optJSONArray("items")
                            if (itemsArr != null) {
                                for (itIndex in 0 until itemsArr.length()) {
                                    val itemObj = itemsArr.getJSONObject(itIndex)
                                    val link = itemObj.optString("link")
                                    val quality = itemObj.optString("quality", "HD")
                                    val type = itemObj.optString("type", "mp4")
                                    if (link.isNotBlank() && sources.none { it.url == link }) {
                                        val label = "$groupName ($quality)"
                                        sources.add(
                                            AniziumSource(
                                                label = label,
                                                quality = quality,
                                                url = link,
                                                type = type,
                                                platform = platform
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "Anizium error fetching server $server for $animeId s$season e$episode")
            }

            // Kaynak bulunduysa diğer sunucuları bekletmeden devam edebiliriz veya hepsini toplayabiliriz
            if (sources.isNotEmpty()) {
                break
            }
        }

        AniziumStreamResult(sources = sources, subtitles = subtitles)
    }
}
