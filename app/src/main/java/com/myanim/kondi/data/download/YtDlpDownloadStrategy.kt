package com.myanim.kondi.data.download

import java.io.File

class YtDlpDownloadStrategy(private val ytDlpDownloader: YtDlpDownloader) : DownloadStrategy {
    override suspend fun download(
        id: String,
        title: String,
        url: String,
        file: File,
        headers: Map<String, String>,
        onProgress: (progress: Int, downloaded: Long, total: Long) -> Unit
    ): Boolean {
        val format = headers["X-Download-Format"]
            ?.takeIf { it.isNotBlank() }
            ?: resolveFormatFromTitle(title)
            ?: "bv*+ba/b"

        return ytDlpDownloader.downloadVideo(id, url, file, headers, format) { progress, downloaded, total ->
            onProgress(progress.toInt(), downloaded, total)
        }
    }

    private fun resolveFormatFromTitle(title: String): String? {
        val t = title.uppercase()
        return when {
            t.contains("[4K") || t.contains("2160P") -> "bv*[height=2160]+ba/bv*[height<=2160]+ba/b[height<=2160]/b"
            t.contains("[2K") || t.contains("1440P") -> "bv*[height=1440]+ba/bv*[height<=1440]+ba/b[height<=1440]/b"
            t.contains("[1080P") -> "bv*[height=1080]+ba/bv*[height<=1080]+ba/b[height<=1080]/b"
            t.contains("[720P") -> "bv*[height=720]+ba/bv*[height<=720]+ba/b[height<=720]/b"
            t.contains("[480P") -> "bv*[height=480]+ba/bv*[height<=480]+ba/b[height<=480]/b"
            t.contains("[360P") -> "bv*[height=360]+ba/bv*[height<=360]+ba/b[height<=360]/b"
            t.contains("[240P") -> "bv*[height=240]+ba/bv*[height<=240]+ba/b[height<=240]/b"
            t.contains("[MP3") || t.contains("[M4A") -> "ba/b"
            else -> null
        }
    }
}
