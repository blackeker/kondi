package com.myanim.kondi.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.myanim.kondi.data.animecix.AnimecixScraper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object ExternalPlayerHelper {
    suspend fun launchPlayer(context: Context, url: String, title: String, source: String = "GENERAL") = withContext(Dispatchers.Default) {
        val finalUrl = if (source != "LOCAL" && source == "ANIMECIX" && !url.startsWith("http") && !url.startsWith("content://") && !url.startsWith("file://")) {
            try {
                AnimecixScraper().resolveSource(url)
            } catch (e: Exception) {
                url
            }
        } else if (source == "HENTAIZM" || url.contains("hentaizm")) {
            try {
                val sources = com.myanim.kondi.data.hentaizm.HentaizmRepository.getInstance().getVideoSources(url)
                val prioritized = sources.sortedByDescending { src ->
                    val u = src.url.lowercase()
                    when {
                        u.contains("videa") || u.contains("videa.hu") -> 4
                        u.contains("cloud.mail.ru") || u.contains("cloclo") -> 3
                        u.contains(".m3u8") -> 2
                        u.contains(".mp4") -> 1
                        else -> 0
                    }
                }
                prioritized.firstOrNull()?.url ?: url
            } catch (e: Exception) {
                url
            }
        } else if (!url.endsWith(".mp4") && !url.contains(".m3u8")) {
            try {
                val config = com.myanim.kondi.data.provider.ProviderScraper.CONFIGS[source]
                    ?: com.myanim.kondi.data.provider.ProviderScraper.CONFIGS.values.find {
                        url.contains(it.id, ignoreCase = true) || url.contains(it.name, ignoreCase = true) || (it.mainUrl.isNotBlank() && url.contains(it.mainUrl.replace("https://", "").replace("http://", "").split("/")[0], ignoreCase = true))
                    }
                var candidateUrl = if (config != null) {
                    val scraper = com.myanim.kondi.data.provider.ProviderScraper(config)
                    val epSources = scraper.getEpisodeSources(url)
                    if (epSources.isNotEmpty()) {
                        val userPref = try {
                            com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context).preferredFilmAudio.lowercase()
                        } catch (_: Exception) { "dual" }
                        val preferred = when (userPref) {
                            "dublaj" -> epSources.find { it.quality.equals("Dublaj", ignoreCase = true) || it.name.contains("dublaj", ignoreCase = true) }
                            "altyazi" -> epSources.find { it.quality.equals("Altyazılı", ignoreCase = true) || it.name.contains("altyaz", ignoreCase = true) }
                            else -> null
                        } ?: epSources.firstOrNull()
                        preferred?.url ?: url
                    } else {
                        val detail = scraper.getVideoDetails(url)
                        detail?.sources?.firstOrNull()?.url ?: url
                    }
                } else {
                    url
                }

                if (candidateUrl.contains("/video/") && (candidateUrl.contains("hdfilmcehennemi") || candidateUrl.contains("hdfilm"))) {
                    candidateUrl = com.myanim.kondi.data.film.HDFilmCehennemiScraper.resolveVideoEndpoint(candidateUrl)
                }

                if (!candidateUrl.contains(".mp4") && !candidateUrl.contains(".m3u8")) {
                    val sniffed = WebStreamSniffer.sniff(context, candidateUrl)
                    sniffed?.url ?: candidateUrl
                } else {
                    candidateUrl
                }
            } catch (e: Exception) {
                url
            }
        } else {
            url
        }

        withContext(Dispatchers.Main) {
            if (finalUrl.isNullOrBlank()) {
                Toast.makeText(context, "Kaynak çözümlenemedi veya geçersiz.", Toast.LENGTH_SHORT).show()
                return@withContext
            }

            try {
                val playUri = when {
                    finalUrl.startsWith("content://") || finalUrl.startsWith("http://") || finalUrl.startsWith("https://") -> {
                        Uri.parse(finalUrl)
                    }
                    finalUrl.startsWith("file://") -> {
                        val file = java.io.File(Uri.parse(finalUrl).path ?: "")
                        if (file.exists()) {
                            try {
                                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            } catch (_: Exception) {
                                Uri.parse(finalUrl)
                            }
                        } else {
                            Uri.parse(finalUrl)
                        }
                    }
                    else -> {
                        val file = java.io.File(finalUrl)
                        if (file.exists()) {
                            try {
                                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            } catch (_: Exception) {
                                Uri.fromFile(file)
                            }
                        } else {
                            Uri.parse(finalUrl)
                        }
                    }
                }

                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(playUri, "video/*")
                    putExtra("title", title)
                    putExtra("forcename", title)
                    val referer = com.myanim.kondi.data.download.getHeadersForUrlInternal(finalUrl)["Referer"] ?: "https://animecix.net/"
                    val headers = arrayOf("Referer", referer, "User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36")
                    putExtra("headers", headers)
                    putExtra("http-user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                
                val chooser = Intent.createChooser(intent, "Video Oynatıcı Seçin").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } catch (e: Exception) {
                Toast.makeText(context, "Oynatıcı başlatılamadı: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
