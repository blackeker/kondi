package com.myanim.kondi.data.gizlikeyif

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

class GizliKeyifRepository private constructor(private val context: Context) {

    companion object {
        const val PLUGINS_URL =
            "https://raw.githubusercontent.com/Kraptor123/Cs-GizliKeyif/refs/heads/builds/plugins.json"

        private const val PREFS_NAME = "gizlikeyif_prefs"
        private const val KEY_CACHED_PLUGINS = "cached_plugins_json"

        @Volatile
        private var instance: GizliKeyifRepository? = null

        fun getInstance(context: Context): GizliKeyifRepository {
            return instance ?: synchronized(this) {
                instance ?: GizliKeyifRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private var inMemoryPlugins: List<GizliKeyifPlugin> = emptyList()

    /**
     * 110 eklentinin tamamını çeker (önce canlı ağ, başarısız olursa yerel cache).
     */
    suspend fun getAllPlugins(forceRefresh: Boolean = false): List<GizliKeyifPlugin> = withContext(Dispatchers.IO) {
        if (!forceRefresh && inMemoryPlugins.isNotEmpty()) {
            return@withContext inMemoryPlugins
        }

        var fetchedList: List<GizliKeyifPlugin>? = null

        try {
            val request = Request.Builder()
                .url(PLUGINS_URL)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) KondiApp/1.0")
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        fetchedList = parsePluginsJson(body)
                        // Önbelleğe kaydet
                        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        prefs.edit().putString(KEY_CACHED_PLUGINS, body).apply()
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Cs-GizliKeyif plugins.json ağı üzerinden çekilemedi, cache deneniyor")
        }

        if (fetchedList.isNullOrEmpty()) {
            // Önbellekten oku
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cachedJson = prefs.getString(KEY_CACHED_PLUGINS, null)
            if (!cachedJson.isNullOrBlank()) {
                fetchedList = parsePluginsJson(cachedJson)
            }
        }

        // Eğer hala boşsa temel gömülü listeyi sağla
        val finalList = fetchedList?.takeIf { it.isNotEmpty() } ?: getFallbackPlugins()
        inMemoryPlugins = finalList
        finalList
    }

    private fun parsePluginsJson(jsonStr: String): List<GizliKeyifPlugin> {
        val list = mutableListOf<GizliKeyifPlugin>()
        try {
            val jsonArray = JSONArray(jsonStr)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val name = obj.optString("name")
                val internalName = obj.optString("internalName", name)
                val description = obj.optString("description", "")
                val url = obj.optString("url")
                val iconUrl = obj.optString("iconUrl").ifBlank { null }
                val language = obj.optString("language", "en")
                val version = obj.optInt("version", 1)

                val authorsList = mutableListOf<String>()
                val authorsArr = obj.optJSONArray("authors")
                if (authorsArr != null) {
                    for (a in 0 until authorsArr.length()) {
                        authorsList.add(authorsArr.getString(a))
                    }
                }

                val category = determineCategory(name, language)

                list.add(
                    GizliKeyifPlugin(
                        name = name,
                        internalName = internalName,
                        description = description,
                        url = url,
                        iconUrl = iconUrl,
                        language = language,
                        authors = authorsList,
                        version = version,
                        category = category
                    )
                )
            }
        } catch (e: Exception) {
            Timber.e(e, "Cs-GizliKeyif parsePluginsJson error")
        }
        return list
    }

    private fun determineCategory(name: String, language: String): String {
        val lower = name.lowercase()
        return when {
            language.equals("tr", ignoreCase = true) ||
            lower.contains("turk") || lower.contains("doeda") || lower.contains("hdabla") ||
            lower.contains("kopeda") || lower.contains("kalite18") || lower.contains("maheir") ||
            lower.contains("ifsa") -> "Yerli"

            lower.contains("hentai") || lower.contains("hanime") || lower.contains("oppai") ||
            lower.contains("watchhentai") || lower.contains("aki") || lower.contains("cosxplay") -> "Anime"

            lower.contains("jav") || lower.contains("korean") || lower.contains("korea") ||
            lower.contains("china") || lower.contains("missav") || lower.contains("thai") -> "JAV / Asya"

            lower.contains("rule34") || lower.contains("coomer") || lower.contains("deepfake") ||
            lower.contains("erome") || lower.contains("thot") || lower.contains("redgif") ||
            lower.contains("pmv") -> "3D / CGI"

            else -> "Global"
        }
    }

    private fun getFallbackPlugins(): List<GizliKeyifPlugin> {
        val baseNames = listOf(
            "Doeda" to "Yerli", "TurkPorno" to "Yerli", "Turkifsahub" to "Yerli",
            "TurkIfsalar" to "Yerli", "TurkHub" to "Yerli", "Kalite18" to "Yerli",
            "HdAbla" to "Yerli", "Kopeda" to "Yerli", "PornHub" to "Global",
            "xVideos" to "Global", "Xhamster" to "Global", "SpankBang" to "Global",
            "HanimeTV" to "Anime", "Hentaila" to "Anime", "HentaiCity" to "Anime",
            "JavGuru" to "JAV / Asya", "MissAV" to "JAV / Asya", "Rule34video" to "3D / CGI"
        )
        return baseNames.map { (n, cat) ->
            GizliKeyifPlugin(
                name = n,
                internalName = n,
                description = "$n video ve içerik akışı",
                url = "https://raw.githubusercontent.com/Kraptor123/Cs-GizliKeyif/builds/$n.cs3",
                iconUrl = "https://t0.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=https://$n.com&size=64",
                category = cat
            )
        }
    }
}
