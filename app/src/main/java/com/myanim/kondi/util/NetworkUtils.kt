package com.myanim.kondi.util

import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.launch

class InMemoryCookieJar : CookieJar {
    private val cookieStore = java.util.concurrent.CopyOnWriteArrayList<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val isHentaizm = url.host.contains("hentaizm")
        for (newCookie in cookies) {
            // Hentaizm sitelerinde sunucudan gelen boş/misafir PHPSESSID, aktif oturum çerezimizin üzerine yazılmamalı
            if (isHentaizm && newCookie.name == "PHPSESSID") {
                continue
            }
            cookieStore.removeAll { 
                it.name == newCookie.name && 
                it.domain == newCookie.domain && 
                it.path == newCookie.path 
            }
            cookieStore.add(newCookie)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookieStore.removeAll { it.expiresAt < now }
        return cookieStore.filter { it.matches(url) }
    }

    fun addSessionCookies(domain: String, cookies: Map<String, String>) {
        val host = if (domain.startsWith("http://") || domain.startsWith("https://")) {
            try { java.net.URL(domain).host } catch (e: Exception) { domain }
        } else {
            domain
        }
        val hostClean = host.removePrefix("www.")
        val farFuture = System.currentTimeMillis() + (10L * 365 * 24 * 60 * 60 * 1000) // 10 years expiration
        cookies.forEach { (name, value) ->
            try {
                cookieStore.removeAll { 
                    it.name == name && it.domain.contains(hostClean)
                }
                val cookie = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(hostClean)
                    .expiresAt(farFuture)
                    .path("/")
                    .build()
                cookieStore.add(cookie)

                val cookieWww = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain("www.$hostClean")
                    .expiresAt(farFuture)
                    .path("/")
                    .build()
                cookieStore.add(cookieWww)
            } catch (_: Exception) {
            }
        }
    }

    fun removeSessionCookies(domain: String, names: Set<String>) {
        val host = if (domain.startsWith("http://") || domain.startsWith("https://")) {
            try { java.net.URL(domain).host } catch (e: Exception) { domain }
        } else {
            domain
        }
        val hostClean = host.removePrefix("www.")
        cookieStore.removeAll { cookie ->
            cookie.name in names &&
                (cookie.domain.removePrefix(".") == hostClean ||
                    cookie.domain.removePrefix(".") == "www.$hostClean")
        }
    }
}

object NetworkUtils {

    private const val CONNECT_TIMEOUT = 15L
    private const val READ_TIMEOUT = 25L
    private const val WRITE_TIMEOUT = 25L

    private val trustAllCerts: Array<javax.net.ssl.TrustManager> = arrayOf(
        object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
        }
    )

    private val sslSocketFactory: javax.net.ssl.SSLSocketFactory by lazy {
        val sslContext = javax.net.ssl.SSLContext.getInstance("TLS")
        sslContext.init(null, trustAllCerts, java.security.SecureRandom())
        sslContext.socketFactory
    }

    private val modernConnectionSpecs = listOf(
        ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_2, TlsVersion.TLS_1_3)
            .build(),
        ConnectionSpec.COMPATIBLE_TLS,
        ConnectionSpec.CLEARTEXT
    )

    val sharedConnectionPool = ConnectionPool(128, 5, TimeUnit.MINUTES)

    val cookieJar = InMemoryCookieJar()

    val sharedClient: OkHttpClient by lazy {
        val builder = getSafeOkHttpClientBuilder()
            .cookieJar(cookieJar)
        try {
            val cacheDir = com.myanim.kondi.KondiApplication.getContext().cacheDir.resolve("http_cache")
            builder.cache(Cache(cacheDir, 20L * 1024 * 1024))
        } catch (_: Exception) {}
        builder.build()
    }

    val sharedDownloadClient: OkHttpClient by lazy {
        getSafeOkHttpClientBuilder()
            .cookieJar(cookieJar)
            .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
            .dispatcher(Dispatcher().apply {
                maxRequests = 256
                maxRequestsPerHost = 64
            })
            .connectionPool(sharedConnectionPool)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun getSafeOkHttpClientBuilder(): OkHttpClient.Builder {
        return OkHttpClient.Builder()
            .sslSocketFactory(sslSocketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT, TimeUnit.SECONDS)
            .connectionPool(sharedConnectionPool)
            .connectionSpecs(modernConnectionSpecs)
    }

    fun sendHdwpDownload(context: android.content.Context, videoUrl: String, callback: (Boolean, String) -> Unit) {
        val prefs = com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context)
        val serverIp = prefs.hdwpServerIp.trim().trimEnd('/')
        val phone = prefs.hdwpTargetPhone.trim()

        if (serverIp.isEmpty() || phone.isEmpty()) {
            callback(false, "Lütfen ayarlardan HDWP IP ve telefon numarası girin!")
            return
        }

        val coroutineScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
        coroutineScope.launch {
            try {
                val mediaType = "application/json; charset=utf-8".toMediaTypeOrNull()
                val payload = org.json.JSONObject().apply {
                    put("url", videoUrl)
                    put("phone", phone)
                }
                val requestBody = payload.toString().toRequestBody(mediaType)
                val request = okhttp3.Request.Builder()
                    .url("$serverIp/api/indir")
                    .post(requestBody)
                    .build()

                sharedClient.newCall(request).execute().use { response ->
                    val body = response.body?.string() ?: ""
                    if (response.isSuccessful) {
                        callback(true, "HDWP İndirme Talebi Başarıyla Gönderildi!")
                    } else {
                        callback(false, "Sunucu Hatası: ${response.code}")
                    }
                }
            } catch (e: Exception) {
                callback(false, "Bağlantı Hatası: ${e.message}")
            }
        }
    }
}
