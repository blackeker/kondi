package com.myanim.kondi.data.prefs

import android.content.Context
import android.content.SharedPreferences
import timber.log.Timber

class UserPreferencesManager private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kondi_user_prefs", Context.MODE_PRIVATE)

    var preferredSource: String?
        get() = prefs.getString("preferred_source", null)
        set(value) {
            prefs.edit().putString("preferred_source", value?.lowercase()).apply()
        }

    var preferredFilmAudio: String
        get() = prefs.getString("preferred_film_audio", "dual") ?: "dual"
        set(value) {
            prefs.edit().putString("preferred_film_audio", value.lowercase()).apply()
        }

    var downloadThreads: Int
        get() = prefs.getInt("download_threads", DEFAULT_DOWNLOAD_THREADS)
            .coerceIn(MIN_DOWNLOAD_THREADS, MAX_DOWNLOAD_THREADS)
        set(value) {
            val clamped = value.coerceIn(MIN_DOWNLOAD_THREADS, MAX_DOWNLOAD_THREADS)
            prefs.edit().putInt("download_threads", clamped).apply()
        }

    var maxConcurrentDownloads: Int
        get() = prefs.getInt("max_concurrent_downloads", DEFAULT_MAX_CONCURRENT_DOWNLOADS)
            .coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)
        set(value) {
            val clamped = value.coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)
            prefs.edit().putInt("max_concurrent_downloads", clamped).apply()
        }

    var enableMultiChunk: Boolean
        get() = prefs.getBoolean("enable_multi_chunk", true)
        set(value) {
            prefs.edit().putBoolean("enable_multi_chunk", value).apply()
        }

    var downloadOverMobileAllowed: Boolean
        get() = prefs.getBoolean("download_over_mobile_allowed", false)
        set(value) {
            prefs.edit().putBoolean("download_over_mobile_allowed", value).apply()
        }

    var askBeforeMobileDownload: Boolean
        get() = prefs.getBoolean("ask_before_mobile_download", true)
        set(value) {
            prefs.edit().putBoolean("ask_before_mobile_download", value).apply()
        }

    /**
     * NSFW / Yetişkin İçerikleri Gizleme & Kilit Modu.
     * Varsayılan olarak kapalıdır (false).
     */
    var isNsfwEnabled: Boolean
        get() = prefs.getBoolean("is_nsfw_enabled", false)
        set(value) = prefs.edit().putBoolean("is_nsfw_enabled", value).apply()

    var nsfwPin: String
        get() = prefs.getString("nsfw_pin", "") ?: ""
        set(value) = prefs.edit().putString("nsfw_pin", value).apply()
        
    var hdwpServerIp: String
        get() = prefs.getString("hdwp_server_ip", "http://111.235.150.203:7860") ?: "http://111.235.150.203:7860"
        set(value) {
            prefs.edit().putString("hdwp_server_ip", value).apply()
        }

    var hdwpTargetPhone: String
        get() = prefs.getString("hdwp_target_phone", "") ?: ""
        set(value) {
            prefs.edit().putString("hdwp_target_phone", value).apply()
        }

    var hentaizmSessionId: String
        get() = prefs.getString("hentaizm_sess_id", DEFAULT_HENTAIZM_SESS_ID) ?: DEFAULT_HENTAIZM_SESS_ID
        set(value) = prefs.edit().putString("hentaizm_sess_id", value).apply()

    var hentaizmRememberMe: String
        get() = prefs.getString("hentaizm_remember_me", DEFAULT_HENTAIZM_REMEMBER_ME) ?: DEFAULT_HENTAIZM_REMEMBER_ME
        set(value) = prefs.edit().putString("hentaizm_remember_me", value).apply()

    var youtubeCookies: String
        get() = prefs.getString("youtube_cookies", "") ?: ""
        set(value) = prefs.edit().putString("youtube_cookies", value).apply()

    var youtubeAccountName: String
        get() = prefs.getString("youtube_account_name", "") ?: ""
        set(value) = prefs.edit().putString("youtube_account_name", value).apply()

    var youtubeAccountEmail: String
        get() = prefs.getString("youtube_account_email", "") ?: ""
        set(value) = prefs.edit().putString("youtube_account_email", value).apply()

    var youtubeAccountAvatar: String
        get() = prefs.getString("youtube_account_avatar", "") ?: ""
        set(value) = prefs.edit().putString("youtube_account_avatar", value).apply()

    val isYouTubeLoggedIn: Boolean
        get() = (youtubeCookies.isNotBlank() && (youtubeCookies.contains("SAPISID") || youtubeCookies.contains("SID") || youtubeCookies.contains("LOGIN_INFO")))
                || youtubeAccountEmail.isNotBlank()
                || youtubeAccountName.isNotBlank()

    fun saveGoogleAccount(name: String, email: String, avatarUrl: String? = null) {
        prefs.edit()
            .putString("youtube_account_name", name)
            .putString("youtube_account_email", email)
            .putString("youtube_account_avatar", avatarUrl ?: "")
            .apply()
    }

    fun clearYouTubeAccount() {
        prefs.edit()
            .remove("youtube_cookies")
            .remove("youtube_account_name")
            .remove("youtube_account_email")
            .remove("youtube_account_avatar")
            .apply()
    }
        
    fun extractHostAndSave(url: String) {
        try {
            val lowerUrl = url.lowercase().trim()
            // Önce URL'nin HOST kısmı ayıklanır. Aksi halde yol içinde geçen bir
            // kelime (örn. ".../tautology.mp4") yanlış video kaynağı olarak seçilir.
            val host = HOST_PATTERN.find(lowerUrl)?.groupValues?.get(1)?.substringBefore(':')
                ?: lowerUrl
            val source = when {
                host.contains("sibnet") -> "sibnet"
                host.contains("tau") -> "tau-video"
                host.contains("ok.ru") || host.contains("odnoklassniki") -> "ok.ru"
                host.contains("dood") -> "dood"
                host.contains("uqload") -> "uqload"
                host.contains("voe") -> "voe"
                host.contains("streamtape") -> "streamtape"
                else -> null
            }
            if (source != null) {
                preferredSource = source
            }
        } catch (e: Exception) {
            // Sessizce yutmak yerine kaydedilir: kaynak çıkarımı başarısız olursa
            // nedeninin loglarda görünmesi gerekir.
            Timber.w(e, "Video kaynağı çıkarılamadı: $url")
        }
    }

    companion object {
        const val DEFAULT_HENTAIZM_SESS_ID = "0d54dec5c0d13b56c602c1be1f4f8dee"
        const val DEFAULT_HENTAIZM_REMEMBER_ME = ""

        @Volatile
        private var INSTANCE: UserPreferencesManager? = null

        const val MIN_CONCURRENT_DOWNLOADS = 1
        const val MAX_CONCURRENT_DOWNLOADS = 6
        const val DEFAULT_MAX_CONCURRENT_DOWNLOADS = 1

        const val MIN_DOWNLOAD_THREADS = 1
        const val MAX_DOWNLOAD_THREADS = 16
        const val DEFAULT_DOWNLOAD_THREADS = 6

        /** URL'den host kısmını ayıklamak için kullanılan desen. */
        private val HOST_PATTERN = Regex("^[a-z][a-z0-9+.-]*://([^/?#]+)")

        fun getInstance(context: Context): UserPreferencesManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: UserPreferencesManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
