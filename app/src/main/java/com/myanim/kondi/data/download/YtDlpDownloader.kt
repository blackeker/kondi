package com.myanim.kondi.data.download

import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.yausername.youtubedl_android.mapper.VideoInfo
import com.myanim.kondi.data.local.DownloadStatus

class YtDlpDownloader {

    companion object {
        private const val TAG = "YtDlpDownloader"
    }

    /**
     * Extracts video info using yt-dlp to find the best available format
     * and streams to download.
     */
    suspend fun getInfo(url: String): VideoInfo? = withContext(Dispatchers.IO) {
        try {
            val request = YoutubeDLRequest(url)
            if (url.contains("youtube.com", ignoreCase = true) || url.contains("youtu.be", ignoreCase = true)) {
                request.addOption("--extractor-args", "youtube:player_client=web,android,default")
                request.addOption("--no-check-certificates")
            }
            val info = YoutubeDL.getInstance().getInfo(request)
            return@withContext info
        } catch (e: kotlinx.coroutines.CancellationException) {
            // İptal edilmiş istek hataya dönüştürülmemeli.
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get info for $url: ${e.message}", e)
            return@withContext null
        }
    }

    /**
     * Extracts direct playable stream URL for player playback.
     */
    suspend fun getStreamUrl(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val info = getInfo(url) ?: return@withContext null
            val formats = info.formats
            val progressive = formats?.filter { 
                !it.url.isNullOrBlank() && it.vcodec != "none" && it.acodec != "none" 
            }?.maxByOrNull { it.height }
            
            return@withContext progressive?.url ?: info.url
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve stream url: ${e.message}", e)
            return@withContext null
        }
    }

    /**
     * Executes the download process via yt-dlp.
     * This is useful for complex sites where our custom Chunk Downloader might fail.
     * It handles DASH/M3U8 aggregation and FFmpeg merging automatically.
     */
    suspend fun downloadVideo(
        id: String,
        url: String,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        format: String = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
        progressCallback: (Float, Long, Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            outputFile.parentFile?.mkdirs()
            
            val request = YoutubeDLRequest(url)
            request.addOption("-f", format)
            request.addOption("-o", outputFile.absolutePath)
            
            // YouTube player client fix for "Unable to extract uploader id" & throttling bypass
            val isYouTubeOrGoogle = url.contains("youtube.com", ignoreCase = true) ||
                url.contains("youtu.be", ignoreCase = true) ||
                url.contains("googlevideo", ignoreCase = true)
            if (url.contains("youtube.com", ignoreCase = true) || url.contains("youtu.be", ignoreCase = true)) {
                request.addOption("--extractor-args", "youtube:player_client=web,android,default")
                request.addOption("--no-check-certificates")
            }
            if (isYouTubeOrGoogle) {
                request.addOption("--http-chunk-size", "10M")
            }

            val concurrentFragments = try {
                com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(
                    com.myanim.kondi.KondiApplication.getContext()
                ).downloadThreads.coerceIn(4, 12)
            } catch (_: Exception) { 8 }

            // Allow resuming and ensure robust output container
            request.addOption("--continue")
            request.addOption("--no-mtime")
            request.addOption("--merge-output-format", "mp4")
            request.addOption("--concurrent-fragments", concurrentFragments.toString())
            request.addOption("--buffer-size", "512K")
            request.addOption("--retries", "10")
            request.addOption("--fragment-retries", "10")
            
            // Suppress warnings to keep logs clean
            request.addOption("--no-warnings")
            
            // Add custom headers to prevent 403 errors
            headers.forEach { (key, value) ->
                request.addOption("--add-header", "$key:$value")
            }

            // Inject YouTube user account cookies if available
            val ytCookies = try {
                com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(
                    com.myanim.kondi.KondiApplication.getContext()
                ).youtubeCookies
            } catch (_: Exception) { "" }

            if (ytCookies.isNotBlank() && (url.contains("youtube.com") || url.contains("youtu.be")) && !headers.containsKey("Cookie")) {
                request.addOption("--add-header", "Cookie:$ytCookies")
            }

            Log.d(TAG, "Starting yt-dlp download: $url -> ${outputFile.name}")
            
            var parsedTotalBytes = -1L
            var lastCallbackTime = 0L
            var lastCallbackPct = -1
            val sizeRegex = Regex("""of\s+~?(\d+(?:\.\d+)?)\s*(KiB|MiB|GiB|TiB|B|KB|MB|GB|TB)""", RegexOption.IGNORE_CASE)

            val response = YoutubeDL.getInstance().execute(request, id) { progress: Float, etaInSeconds: Long, line: String ->
                val pct = progress.coerceIn(0f, 100f)
                
                // Parse file size from stdout line if possible
                val match = sizeRegex.find(line)
                if (match != null) {
                    val sizeVal = match.groupValues[1]
                    val unitVal = match.groupValues[2]
                    val bytes = parseSizeToBytes(sizeVal, unitVal)
                    if (bytes > 0) {
                        parsedTotalBytes = bytes
                    }
                }
                
                val total = if (parsedTotalBytes > 0) parsedTotalBytes else 100L
                val downloaded = if (parsedTotalBytes > 0) ((pct * parsedTotalBytes) / 100f).toLong() else pct.toLong()

                val now = System.currentTimeMillis()
                val pctInt = pct.toInt()
                if (now - lastCallbackTime >= 500L || pctInt >= 100 || lastCallbackPct < 0) {
                    lastCallbackTime = now
                    lastCallbackPct = pctInt
                    progressCallback(pct, downloaded, total)
                }
            }

            Log.d(TAG, "yt-dlp download completed with code ${response.exitCode}")
            if (response.exitCode != 0) {
                return@withContext false
            }

            // Check if expected file exists and is not empty
            if (outputFile.exists() && outputFile.length() > 0L) {
                return@withContext true
            }

            // If yt-dlp merged or renamed to .mkv, .webm, or appended an extension, locate it
            val parent = outputFile.parentFile
            val baseName = outputFile.nameWithoutExtension
            val candidate = parent?.listFiles()?.firstOrNull { f ->
                (f.name.startsWith(baseName) || f.name.startsWith(outputFile.name)) &&
                !f.name.endsWith(".part") &&
                !f.name.endsWith(".ytdl") &&
                !f.name.endsWith(".merging") &&
                f.length() > 0L
            }

            if (candidate != null) {
                Log.i(TAG, "yt-dlp output file found with alternate name: ${candidate.name} -> finalizing to ${outputFile.name}")
                if (outputFile.exists()) outputFile.delete()
                val renamed = candidate.renameTo(outputFile)
                if (!renamed) {
                    try {
                        candidate.copyTo(outputFile, overwrite = true)
                        candidate.delete()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed fallback copy for alternate candidate: ${e.message}")
                    }
                }
            }

            val verified = outputFile.exists() && outputFile.length() > 0L
            Log.d(TAG, "yt-dlp final file verification: exists=$verified, size=${outputFile.length()}")
            return@withContext verified
        } catch (e: Exception) {
            Log.e(TAG, "yt-dlp download failed: ${e.message}", e)
            if (e.message?.contains("canceled", ignoreCase = true) == true) {
                // Return gracefully if cancelled
                return@withContext false
            }
            throw e
        }
    }

    private fun parseSizeToBytes(sizeStr: String, unitStr: String): Long {
        val value = sizeStr.toDoubleOrNull() ?: return 0L
        val multiplier = when (unitStr.uppercase()) {
            "KIB", "KB" -> 1024L
            "MIB", "MB" -> 1024L * 1024L
            "GIB", "GB" -> 1024L * 1024L * 1024L
            "TIB", "TB" -> 1024L * 1024L * 1024L * 1024L
            else -> 1L
        }
        return (value * multiplier).toLong()
    }
}
