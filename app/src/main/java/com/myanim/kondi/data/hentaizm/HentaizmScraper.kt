package com.myanim.kondi.data.hentaizm

import android.util.Log
import org.json.JSONObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class HentaizmScraper {
    companion object {
        private const val TAG = "HentaizmScraper"
        
        private val client = com.myanim.kondi.util.NetworkUtils.sharedClient

        private var activeBaseUrl = "https://hentaizm.fun"
        private var domainFetched = false
        private val domainMutex = Mutex()

        private var cachedCookies = ConcurrentHashMap<String, String>()
        private val loginMutex = Mutex()
        
        // Cache to prevent multiple redundant parses
        private val detailsCache = ConcurrentHashMap<String, HentaizmAnime>()
    }

    private val extractors = HentaizmExtractors(client)
    private val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

    val categories = listOf(
        "Tümü" to "all",
        "Live Action" to "Live Action",
        "JAV" to "JAV",
        "Sansürsüz" to "Sansürsüz",
        "Sansürlü" to "Sansürlü",
        "Ahegao" to "Ahegao",
        "Aldatma" to "Aldatma",
        "Anal" to "Anal",
        "Ayak Fetişi" to "Ayak Fetişi",
        "Asansör" to "Asansör",
        "Bakire" to "Bakire",
        "BDSM" to "BDSM",
        "Bondage" to "Bondage",
        "Büyük Memeler" to "Büyük Memeler",
        "Canavar" to "Canavar",
        "Cosplay" to "Cosplay",
        "Creampie" to "Creampie",
        "Dark Skin" to "Dark Skin",
        "Ecchi" to "Ecchi",
        "Elf" to "Elf",
        "Ensest" to "Ensest",
        "Ev Hanımı" to "Ev Hanımı",
        "Fantastik" to "Fantastik",
        "Fetiş" to "Fetiş",
        "Futanari" to "Futanari",
        "Gang Bang" to "Gang Bang",
        "Genç" to "Genç",
        "Gerilim" to "Gerilim",
        "Hamile" to "Hamile",
        "Harem" to "Harem",
        "Hastane" to "Hastane",
        "Hemşire" to "Hemşire",
        "Hentai" to "Hentai",
        "Hizmetçi" to "Hizmetçi",
        "İsekai" to "İsekai",
        "Jartiyer" to "Jartiyer",
        "Korku" to "Korku",
        "Köle" to "Köle",
        "Küçük Memeler" to "Küçük Memeler",
        "Loli" to "Loli",
        "Mastürbasyon" to "Mastürbasyon",
        "Manipülasyon" to "Manipülasyon",
        "Milf" to "Milf",
        "Netorare" to "Netorare",
        "Psikolojik" to "Psikolojik",
        "Ofis" to "Ofis",
        "Okul" to "Okul",
        "Oral" to "Oral",
        "Oyun" to "Oyun",
        "Öğrenci" to "Öğrenci",
        "Öğretmen" to "Öğretmen",
        "Romantizm" to "Romantizm",
        "Sekreter" to "Sekreter",
        "Shota" to "Shota",
        "Succubus" to "Succubus",
        "Süper Güç" to "Süper Güç",
        "Şantaj" to "Şantaj",
        "Şeytanlar" to "Şeytanlar",
        "Tecavüz" to "Tecavüz",
        "Tentacle" to "Tentacle",
        "Tren" to "Tren",
        "Vahşet" to "Vahşet",
        "Vampir" to "Vampir",
        "Yaoi" to "Yaoi",
        "Yuri" to "Yuri",
        "Yüze Oturma" to "Yüze Oturma"
    )

    suspend fun getActiveDomain(): String = ensureDomain()

    private suspend fun ensureDomain(): String = withContext(Dispatchers.IO) {
        if (domainFetched) return@withContext activeBaseUrl
        domainMutex.withLock {
            if (domainFetched) return@withLock activeBaseUrl
            val candidates = listOf(
                "https://hentaizm.fun",
                "https://www.hentaizm6.online",
                "https://www.hentaizm2.com",
                "https://www.hentaizm.com",
                "https://www.hentaizm1.com",
                "https://www.hentaizm3.com",
                "https://www.hentaizm4.com"
            )
            for (candidate in candidates) {
                try {
                    Log.d(TAG, "Probing Hentaizm candidate: $candidate")
                    val request = Request.Builder()
                        .url(candidate)
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val probeClient = client.newBuilder()
                        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                        .build()
                    probeClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful || response.code in 300..399) {
                            val host = response.request.url.host
                            val scheme = response.request.url.scheme
                            activeBaseUrl = "$scheme://$host"
                            Log.d(TAG, "Active Hentaizm Domain Detected: $activeBaseUrl (from $candidate)")
                            domainFetched = true
                            return@withLock activeBaseUrl
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Candidate $candidate failed: ${e.message}")
                }
            }
            activeBaseUrl = "https://www.hentaizm2.com"
            domainFetched = true
            activeBaseUrl
        }
    }

    private suspend fun login(): Map<String, String> = withContext(Dispatchers.IO) {
        val base = ensureDomain()
        
        val cookiesMap = mutableMapOf<String, String>()
        val prefs = try {
            val context = com.myanim.kondi.KondiApplication.getContext()
            com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context)
        } catch (_: Throwable) {
            null
        }
        if (prefs != null) {
            if (prefs.hentaizmSessionId.isNotBlank()) {
                cookiesMap["PHPSESSID"] = prefs.hentaizmSessionId
            }
            if (prefs.hentaizmRememberMe.isNotBlank()) {
                cookiesMap["remember_me"] = prefs.hentaizmRememberMe
            }
        }

        // Fallback auto-login with default session if user didn't provide custom cookies
        if (cookiesMap.isEmpty() && prefs == null) {
            if (cachedCookies.isNotEmpty()) {
                return@withContext cachedCookies
            }
            loginMutex.withLock {
                if (cachedCookies.isNotEmpty()) return@withLock cachedCookies
                try {
                    val loginUrls = listOf(
                        "$base/giris",
                        "https://www.hentaizm6.online/giris",
                        "https://www.hentaizm2.com/giris"
                    )
                    for (loginUrl in loginUrls) {
                        try {
                            val formBody = FormBody.Builder()
                                .add("user", "igtbyprzkxtigpoqbj@enotj.com")
                                .add("pass", "AU#@d4524$>yv#V")
                                .add("redirect_to", base)
                                .build()
                            val req = Request.Builder()
                                .url(loginUrl)
                                .header("User-Agent", USER_AGENT)
                                .header("Referer", base)
                                .post(formBody)
                                .build()
                            client.newCall(req).execute().use { resp ->
                                val setCookies = resp.headers("Set-Cookie")
                                for (cookie in setCookies) {
                                    val parts = cookie.split(";")[0].split("=")
                                    if (parts.size >= 2) {
                                        cookiesMap[parts[0].trim()] = parts.subList(1, parts.size).joinToString("=").trim()
                                    }
                                }
                            }
                            if (cookiesMap.isNotEmpty()) break
                        } catch (e: Exception) {
                            Log.d(TAG, "Login attempt failed at $loginUrl: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Auto-login failed: ${e.message}")
                }
            }
        }
        
        // Inject user preferences session cookies into OkHttp CookieJar for all Hentaizm domains
        val domains = listOf(
            "hentaizm.fun", "hentaizm.com", "hentaizm.org", "hentaizm1.com", "hentaizm2.com", "hentaizm3.com", "hentaizm4.com", "hentaizm6.online"
        )
        domains.forEach { dom ->
            com.myanim.kondi.util.NetworkUtils.cookieJar.removeSessionCookies(
                dom,
                setOf("PHPSESSID", "remember_me")
            )
            com.myanim.kondi.util.NetworkUtils.cookieJar.addSessionCookies(dom, cookiesMap)
        }
        com.myanim.kondi.util.NetworkUtils.cookieJar.removeSessionCookies(
            base,
            setOf("PHPSESSID", "remember_me")
        )
        com.myanim.kondi.util.NetworkUtils.cookieJar.addSessionCookies(base, cookiesMap)
        
        cachedCookies.clear()
        cachedCookies.putAll(cookiesMap)
        cachedCookies
    }

    private fun getCookiesString(cookies: Map<String, String>): String {
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private suspend fun executeGet(url: String, referer: String? = null): String = withContext(Dispatchers.IO) {
        val cookies = login()
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer ?: ensureDomain())
            
        if (cookies.isNotEmpty()) {
            builder.header("Cookie", getCookiesString(cookies))
        }
        
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} at $url")
            response.body?.string() ?: ""
        }
    }

    private val genreNameToIdMap = mapOf(
        "Aksiyon" to 1, "Macera" to 2, "Dram" to 3, "Komedi" to 4, "Hentai" to 5,
        "Live Action" to 7, "JAV" to 8, "Sansürsüz" to 9, "Sansürlü" to 10,
        "Ahegao" to 11, "Aldatma" to 12, "Anal" to 13, "Ayak Fetişi" to 14,
        "Asansör" to 15, "Bakire" to 16, "BDSM" to 17, "Bondage" to 18,
        "Büyük Memeler" to 19, "Canavar" to 20, "Cosplay" to 21, "Creampie" to 22,
        "Dark Skin" to 23, "Ecchi" to 24, "Elf" to 25, "Ensest" to 26,
        "Ev Hanımı" to 27, "Fantastik" to 28, "Fetiş" to 29, "Futanari" to 30,
        "Gang Bang" to 31, "Genç" to 32, "Gerilim" to 33, "Hamile" to 34,
        "Harem" to 35, "Hastane" to 36, "Hemşire" to 37, "Hizmetçi" to 39,
        "İsekai" to 40, "Jartiyer" to 41, "Korku" to 42, "Köle" to 43,
        "Küçük Memeler" to 44, "Loli" to 45, "Mastürbasyon" to 46,
        "Manipülasyon" to 47, "Milf" to 48, "Netorare" to 49, "Psikolojik" to 50,
        "Ofis" to 51, "Okul" to 52, "Oral" to 53, "Oyun" to 54,
        "Öğrenci" to 55, "Öğretmen" to 56, "Romantizm" to 57, "Sekreter" to 58,
        "Shota" to 59, "Succubus" to 60, "Süper Güç" to 61, "Şantaj" to 62,
        "Şeytanlar" to 63, "Tecavüz" to 64, "Tentacle" to 65, "Tren" to 66,
        "Vahşet" to 67, "Vampir" to 68, "Yaoi" to 69, "Yuri" to 70,
        "Yüze Oturma" to 71
    )

    suspend fun getLatestEpisodes(page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        try {
            val base = ensureDomain()
            
            // 1. Primary: Use Hentaizm's dynamic AJAX episodes endpoint (ordered by release date / son çıkanlar)
            try {
                val apiUrl = "$base/api/episodes_list.php?page=$page"
                Log.d(TAG, "Fetching latest episodes from API: $apiUrl")
                val jsonResponse = executeGet(apiUrl)
                val jsonObject = org.json.JSONObject(jsonResponse)
                val html = jsonObject.optString("html", "")
                if (html.isNotBlank()) {
                    val doc = Jsoup.parse(html)
                    val items = doc.select("div.video-list-item, div.col-md-6, div.moviefilm").mapNotNull { parseVideoCard(it) }
                    if (items.isNotEmpty()) return@withContext items
                }
            } catch (e: Exception) {
                Log.d(TAG, "api/episodes_list.php failed: ${e.message}")
            }

            // 2. Fallback: Parse SSR HTML on base domain for initial page
            if (page <= 1) {
                try {
                    val html = executeGet(base)
                    val doc = Jsoup.parse(html)
                    val list = doc.select("div.video-list-item, div.moviefilm").mapNotNull { parseVideoCard(it) }
                    if (list.isNotEmpty()) return@withContext list
                } catch (e: Exception) {
                    Log.d(TAG, "Base SSR HTML fallback failed: ${e.message}")
                }
            }
            
            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching latest episodes: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getCategoryItems(categoryName: String, page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        try {
            val base = ensureDomain()
            if (categoryName == "all") return@withContext getLatestEpisodes(page)

            val encodedCategory = URLEncoder.encode(categoryName, "UTF-8")
            
            // 1. Primary: Filter episodes by genre on episodes_list.php (chronological release order / son çıkanlar)
            try {
                val url = "$base/api/episodes_list.php?genre=$encodedCategory&page=$page"
                Log.d(TAG, "Fetching category '$categoryName' from episodes_list.php: $url")
                val jsonResponse = executeGet(url)
                val jsonObject = org.json.JSONObject(jsonResponse)
                val html = jsonObject.optString("html", "")
                
                if (html.isNotBlank()) {
                    val doc = Jsoup.parse(html)
                    val items = doc.select("div.video-list-item, div.col-md-6, div.moviefilm").mapNotNull { parseVideoCard(it) }
                    if (items.isNotEmpty()) return@withContext items
                }
            } catch (e: Exception) {
                Log.d(TAG, "episodes_list.php?genre=$categoryName failed: ${e.message}")
            }

            // 2. Try normalized category name (without Turkish characters, e.g. Sansursuz, Isekai)
            val normalizedCategory = categoryName
                .replace("ç", "c").replace("Ç", "C")
                .replace("ğ", "g").replace("Ğ", "G")
                .replace("ı", "i").replace("I", "I").replace("İ", "I")
                .replace("ö", "o").replace("Ö", "O")
                .replace("ş", "s").replace("Ş", "S")
                .replace("ü", "u").replace("Ü", "U")
            if (normalizedCategory != categoryName) {
                try {
                    val encNorm = URLEncoder.encode(normalizedCategory, "UTF-8")
                    val urlNorm = "$base/api/episodes_list.php?genre=$encNorm&page=$page"
                    val jsonResponse = executeGet(urlNorm)
                    val jsonObject = org.json.JSONObject(jsonResponse)
                    val html = jsonObject.optString("html", "")
                    if (html.isNotBlank()) {
                        val doc = Jsoup.parse(html)
                        val items = doc.select("div.video-list-item, div.col-md-6, div.moviefilm").mapNotNull { parseVideoCard(it) }
                        if (items.isNotEmpty()) return@withContext items
                    }
                } catch (_: Exception) {}
            }

            // 3. Fallback: Query recommendations API by genre ID
            val genreId = genreNameToIdMap[categoryName] ?: genreNameToIdMap[normalizedCategory]
            if (genreId != null) {
                try {
                    val recUrl = "$base/api/recommendations.php?genres[]=$genreId&page=$page"
                    Log.d(TAG, "Fetching category '$categoryName' from recommendations API: $recUrl")
                    val jsonResponse = executeGet(recUrl)
                    val jsonObject = org.json.JSONObject(jsonResponse)
                    val animeArray = jsonObject.optJSONArray("anime")
                    if (animeArray != null && animeArray.length() > 0) {
                        val list = mutableListOf<HentaizmVideo>()
                        for (i in 0 until animeArray.length()) {
                            val obj = animeArray.getJSONObject(i)
                            val title = obj.optString("title", "")
                            val slug = obj.optString("slug", "")
                            if (title.isNotBlank() && slug.isNotBlank()) {
                                val url = "$base/anime/$slug"
                                val cover = obj.optString("cover", "")
                                val posterUrl = if (cover.isNotBlank() && !cover.equals("null", ignoreCase = true)) {
                                    if (cover.startsWith("/")) base + cover else cover
                                } else {
                                    "$base/uploads/afis/$slug.jpg"
                                }
                                list.add(HentaizmVideo(title = title, url = url, posterUrl = posterUrl))
                            }
                        }
                        if (list.isNotEmpty()) return@withContext list
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "recommendations.php fallback failed: ${e.message}")
                }
            }

            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching category items: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun search(query: String, page: Int = 1): List<HentaizmVideo> = withContext(Dispatchers.IO) {
        try {
            val base = ensureDomain()
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            
            // 1. Primary: Search episodes matching query (chronological latest release order)
            try {
                val url = "$base/api/episodes_list.php?q=$encodedQuery&page=$page"
                Log.d(TAG, "Searching Hentaizm episodes_list: $url")
                val jsonResponse = executeGet(url)
                val jsonObject = org.json.JSONObject(jsonResponse)
                val html = jsonObject.optString("html", "")
                if (html.isNotBlank()) {
                    val doc = Jsoup.parse(html)
                    val items = doc.select("div.video-list-item, div.col-md-6, div.moviefilm").mapNotNull { parseVideoCard(it) }
                    if (items.isNotEmpty()) return@withContext items
                }
            } catch (e: Exception) {
                Log.d(TAG, "Search via episodes_list failed: ${e.message}")
            }

            // 2. Fallback: Search series cards via sidebar_anime_list.php
            try {
                val url = "$base/api/sidebar_anime_list.php?view_type=card&q=$encodedQuery"
                Log.d(TAG, "Searching Hentaizm sidebar_anime_list: $url")
                val jsonResponse = executeGet(url)
                val jsonObject = org.json.JSONObject(jsonResponse)
                val html = jsonObject.optString("html", "")
                if (html.isNotBlank()) {
                    val doc = Jsoup.parse(html)
                    // Hentaizm sidebar cards can be inside plain div containers with an <a> to /anime/
                    val cardElements = doc.select("a[href*='/anime/']").mapNotNull { aTag ->
                        val linkHref = aTag.attr("href")
                        val linkTitle = aTag.text().trim()
                        if (linkHref.isNotBlank() && linkTitle.isNotBlank() && !linkTitle.equals("18+", ignoreCase = true)) {
                            val fullHref = if (linkHref.startsWith("/")) base + linkHref else linkHref
                            val slug = extractSlug(fullHref)
                            val poster = if (slug.isNotBlank()) "$base/uploads/afis/$slug.jpg" else null
                            HentaizmVideo(title = linkTitle, url = fullHref, posterUrl = poster)
                        } else null
                    }.distinctBy { it.url }

                    if (cardElements.isNotEmpty()) return@withContext cardElements

                    val items = doc.select("div.col-md-6, div.video-list-item, div.moviefilm").mapNotNull { parseVideoCard(it) }
                    if (items.isNotEmpty()) return@withContext items
                }
            } catch (e: Exception) {
                Log.d(TAG, "Search via sidebar_anime_list failed: ${e.message}")
            }

            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Search failed: ${e.message}", e)
            emptyList()
        }
    }

    private fun extractSlug(url: String): String {
        return when {
            url.contains("/anime/") -> url.substringAfter("/anime/").substringBefore("/").trim('/')
            url.contains("/izle/") -> url.substringAfter("/izle/").substringBefore("/").trim('/')
            else -> ""
        }
    }

    private fun parseVideoCard(element: Element): HentaizmVideo? {
        if (element.hasClass("video-list-item")) {
            var href = element.select("a").map { it.attr("href") }.firstOrNull { it.contains("/anime/") }
                ?: element.selectFirst("a.video-name")?.attr("href")
                
            if (href == null) {
                href = element.selectFirst("a")?.attr("href") ?: return null
            }
            
            if (href.startsWith("/")) {
                href = activeBaseUrl + href
            }
            
            val rawEpisodeTitle = element.selectFirst("div.title a")?.text()?.trim() ?: ""
            val seriesName = element.selectFirst("a.video-name")?.text()?.trim() ?: ""
            val title = rawEpisodeTitle.ifBlank { seriesName }.ifBlank { "Hentai Anime" }
            
            var posterUrl = element.selectFirst("div.img img")?.attr("src")
                ?: element.selectFirst("img")?.attr("src")
                
            // Hentaizm fallback poster hack for logged out users!
            val rawText = element.text()
            if (posterUrl.isNullOrBlank() || posterUrl.contains("logo.png") || posterUrl.contains("flag.png") || rawText.contains("afişi görebilirsiniz", ignoreCase = true) || rawText.contains("giriş yap", ignoreCase = true)) {
                val slug = extractSlug(href)
                if (slug.isNotBlank()) {
                    posterUrl = "$activeBaseUrl/uploads/afis/$slug.jpg"
                }
            }
            
            if (posterUrl != null) {
                posterUrl = when {
                    posterUrl.startsWith("//") -> "https:$posterUrl"
                    posterUrl.startsWith("/") -> activeBaseUrl + posterUrl
                    else -> posterUrl
                }
            }
            
            return HentaizmVideo(title = title, url = href, posterUrl = posterUrl)
        }
        
        val title = element.selectFirst("div.movief")?.text()?.trim() ?: return null
        var href = element.selectFirst("a")?.attr("href")?.replace("../..", "") ?: return null
        if (href.startsWith("/")) {
            href = activeBaseUrl + href
        }
        var posterUrl = element.selectFirst("img")?.attr("src")
        
        // Hentaizm fallback poster hack for logged out users!
        if (posterUrl.isNullOrBlank() || posterUrl.contains("logo.png") || posterUrl.contains("flag.png") || element.text().contains("afiÅŸi gÃ¶rebilirsiniz")) {
            val slug = extractSlug(href)
            if (slug.isNotBlank()) {
                posterUrl = "$activeBaseUrl/uploads/afis/$slug.jpg"
            }
        }
        
        if (posterUrl != null) {
            posterUrl = when {
                posterUrl.startsWith("//") -> "https:$posterUrl"
                posterUrl.startsWith("/") -> activeBaseUrl + posterUrl
                else -> posterUrl
            }
        }
        
        return HentaizmVideo(title = title, url = href, posterUrl = posterUrl)
    }

    suspend fun getAnimeDetails(url: String): HentaizmAnime? = withContext(Dispatchers.IO) {
        val base = ensureDomain()
        val slug = extractSlug(url)
        val cleanUrl = if (slug.isNotBlank()) {
            "$base/anime/$slug"
        } else if (url.startsWith("/")) {
            "$base$url"
        } else {
            val uriRegex = Regex("""^https?://[^/]+(/.*)?$""")
            val match = uriRegex.find(url)
            val path = match?.groupValues?.getOrNull(1) ?: ""
            "$base$path"
        }

        detailsCache[cleanUrl]?.let { return@withContext it }
        try {
            Log.d(TAG, "Loading details from: $cleanUrl")
            val html = executeGet(cleanUrl)
            val doc = Jsoup.parse(html)

            var rawTitle = doc.select("p.anime-detail-item").find { it.text().contains("Anime Adı", ignoreCase = true) }
                ?.text()?.substringAfter(":")?.trim()
            if (rawTitle.isNullOrBlank()) {
                rawTitle = doc.selectFirst("div.filmcontent h1, h1.title, h1")?.text()?.trim()
                    ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                    ?: doc.title().trim()
            }
                
            var title = cleanHentaizmTitle(rawTitle)
            if (title.isBlank()) {
                title = slug.replace("-", " ").split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            }
                
            var poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst("div.filmcontent img")?.attr("src")
                ?: doc.selectFirst("img[src*=/uploads/afis/]")?.attr("src")
                ?: doc.selectFirst("img.poster")?.attr("src")
                
            if (poster.isNullOrBlank() || poster.contains("logo.png") || poster.contains("flag.png")) {
                if (slug.isNotBlank()) {
                    poster = "$base/uploads/afis/$slug.jpg"
                }
            }
            
            if (poster != null) {
                poster = when {
                    poster.startsWith("//") -> "https:$poster"
                    poster.startsWith("/") -> base + poster
                    else -> poster
                }
            }
            
            val description = doc.selectFirst("meta[property=og:description]")?.attr("content")
                ?: doc.selectFirst("div.plot, div.anime-description, div.description")?.text()?.trim()
                
            val yearText = doc.select("p.anime-detail-item").find { it.text().contains("Anime Yılı", ignoreCase = true) }
                ?.text()?.substringAfter(":")?.trim()
                ?: doc.selectFirst("p:contains(Anime Yılı)")?.text()?.substringAfter("Yılı:")?.trim()
            val year = yearText?.toIntOrNull()

            val tags = doc.select("a.bahtima-tag, div.filmborder td a, span.genre a").map { it.text().trim() }
                .filter { it.isNotBlank() }

            val episodesList = mutableListOf<HentaizmEpisode>()
            val overviewList = doc.select("div.episode-list-container a.episode-list-item, div.episode-list-container a, div.overview li, a.episode-list-item")
            
            if (overviewList.isNotEmpty()) {
                overviewList.forEach { element ->
                    val linkElement = if (element.tagName() == "a") element else element.selectFirst("a")
                    if (linkElement != null) {
                        val textElement = linkElement.selectFirst("div.text") ?: linkElement
                        val name = textElement.text().trim()
                        var episodeUrl = linkElement.attr("href")
                        if (episodeUrl.startsWith("/")) {
                            episodeUrl = base + episodeUrl
                        } else if (episodeUrl.startsWith("//")) {
                            episodeUrl = "https:$episodeUrl"
                        }
                        
                        val epNumMatch = Regex("""(?:(\d+)\.\s*[Bb]ölüm|[Bb]ölüm\s*(\d+)|\bsezon-\d+-bolum-(\d+)\b|/bolum-(\d+))""", RegexOption.IGNORE_CASE).find(name)
                            ?: Regex("""(\d+)""").findAll(name).lastOrNull()
                        val episodeNumber = epNumMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toIntOrNull()
                            ?: epNumMatch?.value?.toIntOrNull()
                            ?: 1
                            
                        val episodeName = if (name.contains(".")) name.substringAfter(".").trim() else name
                        episodesList.add(
                            HentaizmEpisode(
                                name = episodeName.ifBlank { name },
                                url = episodeUrl,
                                episodeNumber = episodeNumber
                            )
                        )
                    }
                }
                episodesList.sortBy { it.episodeNumber }
            } else {
                // Single-episode movie / standalone video! 
                episodesList.add(HentaizmEpisode(name = title, url = cleanUrl, episodeNumber = 1))
            }

            val anime = HentaizmAnime(
                title = title,
                url = cleanUrl,
                poster = poster,
                description = description,
                year = year,
                tags = tags,
                episodes = episodesList
            )
            detailsCache[cleanUrl] = anime
            anime
        } catch (e: Exception) {
            Log.e(TAG, "Error loading anime details: ${e.message}", e)
            null
        }
    }

    /**
     * Resolves the list of active direct streaming sources for an episode page URL in parallel.
     */
    suspend fun getVideoSources(episodeUrl: String): List<HentaizmSource> = withContext(Dispatchers.IO) {
        val results = mutableListOf<HentaizmSource>()
        val startTime = System.currentTimeMillis()
        try {
            val base = ensureDomain()
            val requestUrl = try {
                val uri = java.net.URI(episodeUrl)
                val baseUri = java.net.URI(base)
                java.net.URI(baseUri.scheme, baseUri.authority, uri.path, uri.query, uri.fragment).toString()
            } catch (e: Exception) {
                episodeUrl
            }
            Log.d(TAG, "getVideoSources: Starting extraction for $requestUrl")
            val getPageStart = System.currentTimeMillis()
            val html = executeGet(requestUrl)
            Log.d(TAG, "getVideoSources: Main page HTML loaded in ${System.currentTimeMillis() - getPageStart} ms")
            val doc = Jsoup.parse(html)
            
            // Extract the encrypted providers template JSON if present
            val taProvidersEncMatch = Regex("""window\.__TA_PROVIDERS_ENC\s*=\s*'([^']+)'""").find(html)
            val taProvidersJson = if (taProvidersEncMatch != null) {
                decryptHentaizmString(taProvidersEncMatch.groupValues[1])
            } else {
                ""
            }
            Log.d(TAG, "getVideoSources: Decrypted __TA_PROVIDERS_ENC: $taProvidersJson")
            
            // 1. Check if there is already a direct iframe player on the page!
            val iframeElement = doc.selectFirst("div#player-area iframe, div.player-area iframe, div.iframe-player iframe, iframe")
            val iframeSrc = iframeElement?.attr("src")
            if (!iframeSrc.isNullOrBlank()) {
                Log.d(TAG, "getVideoSources: Found direct player iframe src: $iframeSrc")
                val primarySources = resolveAndReturnSource(iframeSrc, "Birincil Kaynak")
                results.addAll(primarySources)
            }
            
            // 2. Parse all alternative server anchors / buttons in parallel (.alt-btn, div.filmicerik a)
            val anchors = doc.select("div.filmicerik a, a.alt-btn, button.alt-btn, div.player-alternatives a")
            Log.d(TAG, "getVideoSources: Found ${anchors.size} alternative server buttons. Starting parallel extraction...")
            
            coroutineScope {
                val deferreds = anchors.mapIndexed { index, element ->
                    async {
                        val sourceName = element.text().trim().ifBlank { "Alternatif ${index + 1}" }
                        try {
                            resolveAnchor(element, index, base, iframeSrc, sourceName, taProvidersJson)
                        } catch (e: Exception) {
                            Log.e(TAG, "getVideoSources: Error resolving anchor $index ($sourceName): ${e.message}")
                            emptyList<HentaizmSource>()
                        }
                    }
                }
                val alternativeResults = deferreds.awaitAll().flatten()
                results.addAll(alternativeResults)
            }
            
            if (results.isEmpty() && html.contains("giriÅŸ yapmanÄ±z gerekiyor")) {
                Log.w(TAG, "getVideoSources: No video sources found. Login required detected on the page!")
            }
        } catch (e: Exception) {
            Log.e(TAG, "getVideoSources: Failed: ${e.message}", e)
        }
        
        Log.d(TAG, "getVideoSources: Total extraction completed in ${System.currentTimeMillis() - startTime} ms. Found ${results.size} total distinct sources.")
        results.distinctBy { it.url }
    }
    
    /**
     * Extracts the iframe template for [provider] from the decrypted __TA_PROVIDERS_ENC payload.
     *
     * The payload is a JSON object like: {"abyss":"<iframe ... src=\"https://...?v=%VIDEOID%\">"}.
     * Keys are already plain text after decryption, so lookup must be exact (no reversal).
     * Falls back to a tolerant regex scan when the payload is not valid JSON.
     */
    private fun extractProviderTemplate(taProvidersJson: String, provider: String): String? {
        if (provider.isBlank()) return null
        try {
            val obj = JSONObject(taProvidersJson)
            val direct = obj.optString(provider, "")
            if (direct.isNotBlank()) return direct
        } catch (_: Exception) {
            Log.d(TAG, "extractProviderTemplate: TA providers payload is not valid JSON, using regex fallback")
        }
        val escaped = Regex.escape(provider)
        val match = Regex("\"$escaped\"\\s*:\\s*\"([^\"]+)\"").find(taProvidersJson)
        return match?.groupValues?.get(1)
    }
    
    private suspend fun resolveAnchor(
        element: Element,
        index: Int,
        base: String,
        iframeSrc: String?,
        sourceName: String,
        taProvidersJson: String
    ): List<HentaizmSource> {
        val anchorStart = System.currentTimeMillis()
        var streamUrl: String? = null
        
        val href = element.attr("href")
        val onclick = element.attr("onclick")
        val dataUrl = element.attr("data-url")
        val dataProvider = element.attr("data-provider")
        val dataVideoId = element.attr("data-videoid")
        
        when {
            // Extract from data-provider and data-videoid (New Hentaizm Dynamic Format!)
            !dataProvider.isNullOrBlank() && !dataVideoId.isNullOrBlank() -> {
                val provider = decryptHentaizmString(dataProvider)
                val videoId = decryptHentaizmString(dataVideoId)
                Log.d(TAG, "resolveAnchor ($index - $sourceName): Decrypted provider: $provider, videoId: $videoId")
                
                if (provider.isNotBlank() && videoId.isNotBlank()) {
                    var resolvedUrl: String? = null
                    if (taProvidersJson.isNotBlank()) {
                        // __TA_PROVIDERS_ENC is base64(url-safe) -> base64 -> REVERSED string.
                        // After decryptHentaizmString() the JSON keys are ALREADY in plain form
                        // (e.g. "abyss"), so they must NOT be reversed again.
                        val template = extractProviderTemplate(taProvidersJson, provider)
                        if (template != null) {
                            val iframeTemplate = template.replace("\\\"", "\"").replace("\\/", "/")
                            val srcMatch = Regex("""src=\\?\"([^\\"]+)\\?\"""").find(iframeTemplate)
                            val srcUrl = srcMatch?.groupValues?.get(1)
                            if (!srcUrl.isNullOrBlank()) {
                                resolvedUrl = srcUrl.replace("%VIDEOID%", videoId)
                                Log.d(TAG, "resolveAnchor ($index - $sourceName): Dynamic template matched: $resolvedUrl")
                            }
                        } else {
                            Log.d(TAG, "resolveAnchor ($index - $sourceName): No template for provider '$provider'")
                        }
                    }
                    
                    if (resolvedUrl.isNullOrBlank()) {
                        resolvedUrl = when (provider) {
                            "cloudmailru" -> "https://cloud.mail.ru/public/$videoId"
                            "videa" -> "https://videa.hu/player?v=$videoId"
                            "abyss" -> "https://abyss.to/v/$videoId"
                            "vidmoly" -> "https://vidmoly.net/embed-$videoId.html"
                            "odnoklassniki", "okru" -> "https://ok.ru/videoembed/$videoId"
                            else -> null
                        }
                        Log.d(TAG, "resolveAnchor ($index - $sourceName): Fallback to static mapping: $resolvedUrl")
                    }
                    
                    streamUrl = resolvedUrl
                }
            }
            // Extract from data-url
            !dataUrl.isNullOrBlank() -> {
                streamUrl = if (dataUrl.contains("url=")) URLDecoder.decode(dataUrl.substringAfter("url="), "UTF-8") else dataUrl
            }
            // Extract from onclick ajxget
            !onclick.isNullOrBlank() && onclick.contains("ajxget('") -> {
                val rawUrl = onclick.substringAfter("ajxget('").substringBefore("'").replace("../../", "")
                val ajxUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else "$base/$rawUrl"
                
                val ajxStart = System.currentTimeMillis()
                val ajxHtml = executeGet(ajxUrl)
                Log.d(TAG, "resolveAnchor ($index - $sourceName): AJAX request completed in ${System.currentTimeMillis() - ajxStart} ms")
                
                val ajxDoc = Jsoup.parse(ajxHtml)
                val vidUrl = ajxDoc.selectFirst("a")?.attr("href")?.replace("../../", "")
                streamUrl = if (vidUrl != null && vidUrl.contains("ay.live")) {
                    URLDecoder.decode(vidUrl.substringAfter("url="), "UTF-8")
                } else {
                    ajxDoc.selectFirst("iframe")?.attr("src")
                }
            }
            // Extract from href
            !href.isNullOrBlank() && (href.contains("url=") || href.contains("izle/") || href.contains("watch")) -> {
                streamUrl = if (href.contains("url=")) {
                    URLDecoder.decode(href.substringAfter("url="), "UTF-8")
                } else {
                    href
                }
            }
        }
        
        return if (!streamUrl.isNullOrBlank() && streamUrl != iframeSrc) {
            val sources = resolveAndReturnSource(streamUrl, sourceName)
            Log.d(TAG, "resolveAnchor ($index - $sourceName): Completed in ${System.currentTimeMillis() - anchorStart} ms. Found ${sources.size} sources.")
            sources
        } else {
            emptyList()
        }
    }

    private fun decryptHentaizmString(encoded: String): String {
        try {
            if (encoded.isBlank()) return ""
            var cleaned = encoded.replace('-', '+').replace('_', '/')
            val mod = cleaned.length % 4
            if (mod > 0) {
                cleaned += "=".repeat(4 - mod)
            }
            val decodedBytes = android.util.Base64.decode(cleaned, android.util.Base64.DEFAULT)
            val decodedStr = String(decodedBytes, Charsets.UTF_8)
            return decodedStr.reversed()
        } catch (e: Exception) {
            Log.e(TAG, "Error decrypting Hentaizm string: ${e.message}", e)
            return ""
        }
    }
    
    private suspend fun resolveAndReturnSource(streamUrl: String, sourceName: String): List<HentaizmSource> {
        val resolveStart = System.currentTimeMillis()
        var resolvedIframeUrl = streamUrl
        if (streamUrl.contains("short.icu")) {
            val redirectStart = System.currentTimeMillis()
            resolvedIframeUrl = getFinalRedirectUrl(streamUrl)
            Log.d(TAG, "resolveAndReturnSource: Redirect for short.icu resolved in ${System.currentTimeMillis() - redirectStart} ms")
        }
        
        if (resolvedIframeUrl.startsWith("//")) {
            resolvedIframeUrl = "https:$resolvedIframeUrl"
        }
        
        Log.d(TAG, "resolveAndReturnSource: Found target iframe stream URL: $resolvedIframeUrl")
        
        val sources = when {
            resolvedIframeUrl.contains("asyazin") || resolvedIframeUrl.contains("rcdn.") -> {
                val rcdnStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveRcdnAsyazin(resolvedIframeUrl)
                Log.d(TAG, "resolveAndReturnSource: rcdn sources resolved in ${System.currentTimeMillis() - rcdnStart} ms. Found ${resolvedSources.size} streams")
                resolvedSources
            }
            resolvedIframeUrl.contains("videa.hu") -> {
                val videaStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveVidea(resolvedIframeUrl)
                Log.d(TAG, "resolveAndReturnSource: Videa sources resolved in ${System.currentTimeMillis() - videaStart} ms. Found ${resolvedSources.size} streams: ${resolvedSources.map { it.name + " -> " + it.url }}")
                resolvedSources
            }
            resolvedIframeUrl.contains("vidmoly.net") || resolvedIframeUrl.contains("vmeas.cloud") -> {
                val vidmolyStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveVidMoly(resolvedIframeUrl)
                Log.d(TAG, "resolveAndReturnSource: VidMoly sources resolved in ${System.currentTimeMillis() - vidmolyStart} ms. Found ${resolvedSources.size} streams.")
                resolvedSources
            }
            resolvedIframeUrl.contains("ok.ru") -> {
                val okruStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveOkRu(resolvedIframeUrl)
                Log.d(TAG, "resolveAndReturnSource: OK.ru sources resolved in ${System.currentTimeMillis() - okruStart} ms. Found ${resolvedSources.size} streams.")
                resolvedSources
            }
            resolvedIframeUrl.contains("abyss.to") || resolvedIframeUrl.contains("asyaturk.org") -> {
                val abyssStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveAbyss(resolvedIframeUrl, sourceName)
                Log.d(TAG, "resolveAndReturnSource: Abyss sources resolved in ${System.currentTimeMillis() - abyssStart} ms. Found ${resolvedSources.size} streams.")
                resolvedSources
            }
            resolvedIframeUrl.contains("cloud.mail.ru") -> {
                val mailRuStart = System.currentTimeMillis()
                val resolvedSources = extractors.resolveCloudMailRu(resolvedIframeUrl)
                Log.d(TAG, "resolveAndReturnSource: CloudMailRu sources resolved in ${System.currentTimeMillis() - mailRuStart} ms. Found ${resolvedSources.size} streams: ${resolvedSources.map { it.name + " -> " + it.url }}")
                resolvedSources
            }
            else -> {
                Log.d(TAG, "resolveAndReturnSource: Using fallback direct source URL for $sourceName -> $resolvedIframeUrl")
                listOf(HentaizmSource(name = sourceName, url = resolvedIframeUrl, quality = "Bilinmeyen"))
            }
        }
        
        Log.d(TAG, "resolveAndReturnSource: Completed total resolution in ${System.currentTimeMillis() - resolveStart} ms. Final sources: ${sources.map { it.name + " -> " + it.url }}")
        return sources
    }

    private fun getFinalRedirectUrl(url: String): String {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                return response.request.url.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve redirect for $url: ${e.message}")
            return url
        }
    }

    private fun cleanHentaizmTitle(rawTitle: String): String {
        var title = rawTitle.trim()
        val suffixes = listOf(
            "Türkçe Altyazılı Hentai İzle",
            "Türkçe Altyazılı Hentai Izle",
            "Turkce Altyazili Hentai Izle",
            "Türkçe Altyazılı",
            "Türkçe Dublaj",
            "Hentai İzle",
            "Hentai Izle",
            "İzle",
            "Izle",
            "| Hentaizm",
            "TÃ¼rkÃ§e AltyazÄ±lÄ± Hentai Ä°zle",
            "TÃ¼rkÃ§e AltyazÄ±lÄ± Hentai Izle",
            "Turkce Altyazili Hentai Izle",
            "TÃ¼rkÃ§e AltyazÄ±lÄ±",
            "TÃ¼rkÃ§e Dublaj",
            "Hentai Ä°zle",
            "Hentai Izle",
            "Ä°zle",
            "Izle"
        )
        for (suffix in suffixes) {
            if (title.endsWith(suffix, ignoreCase = true)) {
                title = title.substring(0, title.length - suffix.length).trim()
            }
        }
        return title.trim().trim('-', '|', '_').trim()
    }
}



