package com.myanim.kondi.data.download

import android.content.Context
import android.util.Log
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.util.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

internal class RetryAfterException(
    val retryAfterMs: Long,
    message: String
) : IOException(message)

internal data class HlsSegment(
    val index: Int,
    val url: String,
    val keyUri: String? = null,
    val iv: ByteArray? = null,
    val initUrl: String? = null
)

internal data class HlsPlaylist(
    val segments: List<HlsSegment>,
    val initUrl: String? = null
)

internal data class HlsResumeMeta(
    val segmentCount: Int,
    val mergedCount: Int,
    val mergedBytes: Long,
    val initWritten: Boolean
)

internal object HlsMetaStore {
    fun save(metaFile: File, meta: HlsResumeMeta) {
        val parent = metaFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmpFile = File(parent ?: File("."), "${metaFile.name}.tmp")
        val content = "${meta.segmentCount},${meta.mergedCount},${meta.mergedBytes},${meta.initWritten}"
        tmpFile.writeText(content)
        if (metaFile.exists()) metaFile.delete()
        if (!tmpFile.renameTo(metaFile)) {
            metaFile.writeText(content)
            tmpFile.delete()
        }
    }

    fun load(metaFile: File, expectedSegmentCount: Int): HlsResumeMeta? {
        if (!metaFile.exists()) return null
        return try {
            val parts = metaFile.readText().trim().split(',')
            if (parts.size != 4) return null
            val segCount = parts[0].toIntOrNull() ?: return null
            val mergedCount = parts[1].toIntOrNull() ?: return null
            val mergedBytes = parts[2].toLongOrNull() ?: return null
            val initWritten = parts[3].toBooleanStrictOrNull() ?: return null
            if (segCount != expectedSegmentCount || mergedCount < 0 || mergedCount > segCount || mergedBytes < 0L) {
                return null
            }
            HlsResumeMeta(segCount, mergedCount, mergedBytes, initWritten)
        } catch (_: Exception) {
            null
        }
    }
}

class HlsDownloader(private val context: Context, private val client: OkHttpClient) {

    private val batchSize: Int
        get() = UserPreferencesManager.getInstance(context).downloadThreads.coerceIn(4, 16)

    // Uygulama genelinde paylaşılan yüksek eşzamanlı tekil indirme istemcisi
    private val downloadClient: OkHttpClient = NetworkUtils.sharedDownloadClient

    companion object {
        private const val TAG = "HlsDownloader"
        private const val BUFFER_SIZE = 131072    // 128 KB optimal I/O buffer
        private const val MAX_RETRIES = 6
        private const val RETRY_DELAY_MS = 300L
        /** Bozuk/yarım playlist ve segment patlamalarına karşı güvenlik üst sınırı. */
        const val MAX_SEGMENTS = 10_000
        /** Segment indirmesinin yarım kalmaması için kullanılan geçici uzantı. */
        private const val PART_SUFFIX = ".part"

        // Rate-limit uygulayan sunucular için uygulama genelinde paylaşılan global semafor
        private val rateLimitHostSemaphore = Semaphore(3)

        internal fun parseHlsAttributes(line: String): Map<String, String> {
            val attrText = line.substringAfter(':', "")
            val result = mutableMapOf<String, String>()
            val regex = Regex("""([A-Z0-9-]+)=("([^"]*)"|([^,]*))""")
            regex.findAll(attrText).forEach { match ->
                val key = match.groupValues[1].uppercase()
                val quotedVal = match.groupValues[3]
                val unquotedVal = match.groupValues[4]
                val value = if (match.groupValues[2].startsWith("\"")) quotedVal else unquotedVal.trim()
                result[key] = value
            }
            return result
        }

        internal fun parseHexIv(ivHex: String): ByteArray? {
            val cleaned = ivHex.trim().removePrefix("0x").removePrefix("0X")
            if (cleaned.isEmpty() || cleaned.length > 32) return null
            val padded = cleaned.padStart(32, '0')
            return try {
                ByteArray(16) { idx ->
                    padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                }
            } catch (_: Exception) {
                null
            }
        }

        internal fun sequenceIv(sequenceNumber: Long): ByteArray {
            return ByteBuffer.allocate(16).putLong(0L).putLong(sequenceNumber).array()
        }

        internal fun resolveUrl(url: String, baseUrl: String): String {
            return when {
                url.startsWith("http://") || url.startsWith("https://") -> url
                url.startsWith("/") -> {
                    val protocol = baseUrl.substringBefore("://")
                    val domain = baseUrl.substringAfter("://").substringBefore("/")
                    "$protocol://$domain$url"
                }
                else -> {
                    val basePath = baseUrl.substringBeforeLast("/")
                    "$basePath/$url"
                }
            }
        }

        internal fun parseMediaPlaylist(content: String, baseUrl: String): HlsPlaylist {
            val lines = content.lines().map { it.trim() }
            var mediaSequence = 0L
            var currentKeyUri: String? = null
            var currentExplicitIv: ByteArray? = null
            var currentInitUrl: String? = null
            var playlistInitUrl: String? = null
            val segments = mutableListOf<HlsSegment>()
            var segIndex = 0

            for (line in lines) {
                if (line.isEmpty()) continue
                if (line.startsWith("#")) {
                    when {
                        line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                            mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        }
                        line.startsWith("#EXT-X-KEY:") -> {
                            val attrs = parseHlsAttributes(line)
                            val method = attrs["METHOD"]?.uppercase() ?: "NONE"
                            if (method == "NONE") {
                                currentKeyUri = null
                                currentExplicitIv = null
                            } else if (method == "AES-128") {
                                val uri = attrs["URI"]
                                currentKeyUri = if (!uri.isNullOrBlank()) resolveUrl(uri, baseUrl) else null
                                currentExplicitIv = attrs["IV"]?.let { parseHexIv(it) }
                            } else {
                                Log.w(TAG, "Unsupported HLS encryption method: $method")
                            }
                        }
                        line.startsWith("#EXT-X-MAP:") -> {
                            val attrs = parseHlsAttributes(line)
                            val uri = attrs["URI"]
                            if (!uri.isNullOrBlank()) {
                                val resolved = resolveUrl(uri, baseUrl)
                                currentInitUrl = resolved
                                if (playlistInitUrl == null) playlistInitUrl = resolved
                            }
                        }
                    }
                    continue
                }

                val iv = if (currentKeyUri != null) {
                    currentExplicitIv ?: sequenceIv(mediaSequence + segIndex)
                } else {
                    null
                }
                segments.add(
                    HlsSegment(
                        index = segIndex,
                        url = resolveUrl(line, baseUrl),
                        keyUri = currentKeyUri,
                        iv = iv,
                        initUrl = currentInitUrl
                    )
                )
                segIndex++
            }
            return HlsPlaylist(segments = segments, initUrl = playlistInitUrl)
        }

        internal fun isLikelyInvalidTextPayload(
            firstBytes: ByteArray,
            count: Int,
            contentType: String?,
            isEncrypted: Boolean
        ): Boolean {
            if (count <= 0) return false
            val ct = contentType?.lowercase() ?: ""
            if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("application/xml")) {
                return true
            }
            if (!isEncrypted) {
                return firstBytes[0] == '<'.code.toByte() || firstBytes[0] == '{'.code.toByte()
            }
            // Şifreli segmentlerde rastgele ilk bayt 0x3C ('<') veya 0x7B ('{') olabilir;
            // bu yüzden yalnızca çok baytlı belirgin HTML/JSON hata başlıklarını reddet.
            val prefix = String(firstBytes, 0, minOf(count, 16), Charsets.US_ASCII).trimStart().lowercase()
            return prefix.startsWith("<!doctype") ||
                prefix.startsWith("<html") ||
                prefix.startsWith("<head") ||
                prefix.startsWith("<?xml") ||
                prefix.startsWith("{\"")
        }
    }

    data class DownloadProgress(
        val segmentsDownloaded: Int,
        val totalSegments: Int,
        val bytesDownloaded: Long,
        val estimatedTotalBytes: Long
    )

    data class VideoQuality(
        val label: String,
        val bandwidth: Int, // in bps
        val url: String
    )

    suspend fun getAvailableQualities(m3u8Url: String, headers: Map<String, String> = emptyMap()): List<VideoQuality> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Fetching available qualities: $m3u8Url")
            val playlist = downloadPlaylistWithRetry(m3u8Url, headers, downloadClient)
            val lines = playlist.lines().map { it.trim() }

            if (!lines.any { it.contains("#EXT-X-STREAM-INF") }) {
                Log.d(TAG, "Not a master playlist, treating as single quality")
                return@withContext listOf(VideoQuality("Orijinal", 0, m3u8Url))
            }

            val qualities = mutableListOf<VideoQuality>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.contains("#EXT-X-STREAM-INF")) {
                    val bandwidth = Regex("BANDWIDTH=(\\d+)")
                        .find(line)
                        ?.groupValues?.get(1)
                        ?.toIntOrNull() ?: 0

                    if (i + 1 < lines.size) {
                        val variantUrl = resolveUrl(lines[i + 1], m3u8Url)
                        val label = when {
                            bandwidth >= 5000000 -> "4K (${bandwidth / 1000000}Mbps)"
                            bandwidth >= 3000000 -> "1080p (${bandwidth / 1000000}Mbps)"
                            bandwidth >= 1500000 -> "720p (${bandwidth / 1000000}Mbps)"
                            bandwidth >= 800000 -> "480p (${bandwidth / 1000}Kbps)"
                            else -> "Düşük (${bandwidth / 1000}Kbps)"
                        }
                        qualities.add(VideoQuality(label, bandwidth, variantUrl))
                    }
                }
                i++
            }

            qualities.sortByDescending { it.bandwidth }
            Log.d(TAG, "Found ${qualities.size} qualities")
            qualities
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching qualities: ${e.message}")
            emptyList()
        }
    }

    suspend fun downloadHls(
        m3u8Url: String,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        progressCallback: (Int, Long, Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        downloadHlsWithConfig(
            m3u8Url = m3u8Url,
            outputFile = outputFile,
            headers = headers,
            maxWorkers = batchSize,
            httpClient = downloadClient,
            progressCallback = progressCallback
        )
    }

    internal suspend fun downloadHlsWithConfig(
        m3u8Url: String,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        maxWorkers: Int = 8,
        httpClient: OkHttpClient = downloadClient,
        progressCallback: (Int, Long, Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Starting HLS download (Streaming Merger): $m3u8Url")
            outputFile.parentFile?.mkdirs()

            val playlistText = downloadPlaylistWithRetry(m3u8Url, headers, httpClient)
            val playlist = parseM3u8(playlistText, m3u8Url, headers, httpClient)
            val segments = playlist.segments

            if (segments.isEmpty()) {
                Log.e(TAG, "No segments found in playlist")
                return@withContext false
            }

            if (segments.size > MAX_SEGMENTS) {
                Log.e(TAG, "Playlist too large: ${segments.size} segments (max $MAX_SEGMENTS)")
                return@withContext false
            }

            Log.d(TAG, "Found ${segments.size} segments (initMap=${playlist.initUrl != null})")

            val success = downloadAndStreamMergeSegments(
                playlist = playlist,
                outputFile = outputFile,
                headers = headers,
                maxWorkers = maxWorkers,
                httpClient = httpClient,
                progressCallback = progressCallback
            )

            if (!success) {
                Log.e(TAG, "HLS segment download / streaming merge failed")
                return@withContext false
            }

            if (!outputFile.exists() || outputFile.length() <= 0L) {
                Log.e(TAG, "HLS output file missing or empty: ${outputFile.name}")
                outputFile.delete()
                return@withContext false
            }

            Log.d(TAG, "HLS download completed successfully: ${outputFile.absolutePath} (${outputFile.length() / 1024 / 1024} MB)")
            true
        } catch (e: CancellationException) {
            Log.w(TAG, "HLS download cancelled")
            throw e
        } catch (e: ExpiredUrlException) {
            Log.w(TAG, "HLS download expired/forbidden: ${e.message}")
            throw e
        } catch (e: PausedException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "HLS download failed: ${e.message}", e)
            false
        }
    }

    private suspend fun downloadAndStreamMergeSegments(
        playlist: HlsPlaylist,
        outputFile: File,
        headers: Map<String, String>,
        maxWorkers: Int,
        httpClient: OkHttpClient,
        progressCallback: (Int, Long, Long) -> Unit
    ): Boolean = coroutineScope {
        val segments = playlist.segments
        val totalSegments = segments.size
        val parentDir = outputFile.parentFile ?: outputFile.absoluteFile.parentFile ?: File(".")
        parentDir.mkdirs()

        val tempMerge = File(parentDir, "${outputFile.name}.merging")
        val hlsMetaFile = File(parentDir, "${outputFile.name}.hlsmeta")

        fun segmentFileFor(index: Int): File {
            return File(parentDir, "${outputFile.nameWithoutExtension}_seg_${index.toString().padStart(5, '0')}.ts")
        }

        // Resume meta doğrulama ve yarım append varsa tempMerge boyutunu güvenli noktaya kırpma
        val loadedMeta = if (tempMerge.exists()) HlsMetaStore.load(hlsMetaFile, totalSegments) else null
        var startMergeIndex = 0
        var totalMergedBytes = 0L
        var initAlreadyWritten = false

        if (loadedMeta != null && tempMerge.length() >= loadedMeta.mergedBytes) {
            if (tempMerge.length() > loadedMeta.mergedBytes) {
                RandomAccessFile(tempMerge, "rw").use { raf ->
                    raf.setLength(loadedMeta.mergedBytes)
                }
            }
            startMergeIndex = loadedMeta.mergedCount
            totalMergedBytes = loadedMeta.mergedBytes
            initAlreadyWritten = loadedMeta.initWritten
            Log.i(TAG, "Resuming HLS streaming merge from segment $startMergeIndex/$totalSegments ($totalMergedBytes bytes)")
        } else {
            if (tempMerge.exists()) tempMerge.delete()
            if (hlsMetaFile.exists()) hlsMetaFile.delete()
        }

        // fMP4 init segment (#EXT-X-MAP) varsa en başa yaz
        val initUrl = playlist.initUrl
        if (initUrl != null && !initAlreadyWritten) {
            val initBytes = retrySegmentOperation(
                isRateLimitedHost = false,
                maxRetries = MAX_RETRIES,
                initialDelayMs = RETRY_DELAY_MS,
                label = "InitMap"
            ) {
                fetchBinaryBytes(initUrl, headers, httpClient)
            }
            FileOutputStream(tempMerge, false).use { fos ->
                fos.write(initBytes)
                fos.fd.sync()
            }
            totalMergedBytes = initBytes.size.toLong()
            initAlreadyWritten = true
            HlsMetaStore.save(
                hlsMetaFile,
                HlsResumeMeta(totalSegments, startMergeIndex, totalMergedBytes, initAlreadyWritten)
            )
        } else if (!tempMerge.exists()) {
            tempMerge.createNewFile()
        }

        val isRateLimitedHost = segments.firstOrNull()?.url?.let { url ->
            val lower = url.lowercase()
            lower.contains("rapidrame") || lower.contains("hdfilmcehennemi") || lower.contains("vidmoly") || lower.contains("closeload") || lower.contains("hentaizm") || lower.contains("turk")
        } ?: false

        val currentBatchSize = if (isRateLimitedHost) {
            maxWorkers.coerceIn(2, 4)
        } else {
            maxWorkers.coerceIn(3, 8)
        }
        Log.d(TAG, "Starting streaming segment download: total=$totalSegments, startIdx=$startMergeIndex, concurrency=$currentBatchSize, rateLimited=$isRateLimitedHost")

        val keyCache = ConcurrentHashMap<String, ByteArray>()
        val completedFiles = AtomicReferenceArray<File?>(totalSegments)
        val failedIndices = AtomicReferenceArray<Boolean>(totalSegments)

        val downloadedCount = AtomicInteger(startMergeIndex)
        val downloadedBytes = AtomicLong(totalMergedBytes)
        val lastProgressCallbackTime = AtomicLong(0L)
        val progressLock = Any()

        fun reportProgress(force: Boolean = false) {
            val count = downloadedCount.get().coerceAtLeast(1)
            val bytes = downloadedBytes.get()
            val progress = ((count.toLong() * 100L) / totalSegments.toLong()).toInt().coerceIn(0, 99)
            val now = System.currentTimeMillis()
            val shouldEmit = synchronized(progressLock) {
                if (force || now - lastProgressCallbackTime.get() >= 1000L || count >= totalSegments) {
                    lastProgressCallbackTime.set(now)
                    true
                } else {
                    false
                }
            }
            if (shouldEmit) {
                val avgSegSize = (bytes / count).coerceAtLeast(1L)
                progressCallback(progress, bytes, avgSegSize * totalSegments)
            }
        }

        val mergeTrigger = Channel<Unit>(Channel.CONFLATED)
        val downloadPhaseDone = AtomicBoolean(false)
        val nextMergeIndexAtomic = AtomicInteger(startMergeIndex)
        val mergedBytesAtomic = AtomicLong(totalMergedBytes)
        var mergeFailure: Throwable? = null

        // Arka planda sırayla birleştiren tekil Streaming Merger coroutine'i
        val mergerJob = launch(Dispatchers.IO) {
            var nextIdx = startMergeIndex
            var currentMergedBytes = totalMergedBytes
            try {
                FileOutputStream(tempMerge, true).use { outFos ->
                    val outChannel = outFos.channel
                    outChannel.position(currentMergedBytes)

                    while (nextIdx < totalSegments) {
                        val segFile = completedFiles.get(nextIdx)
                        if (segFile != null && segFile.exists()) {
                            val segSize = segFile.length()
                            appendFileToChannel(segFile, outChannel, currentMergedBytes)
                            currentMergedBytes += segSize
                            nextIdx++
                            nextMergeIndexAtomic.set(nextIdx)
                            mergedBytesAtomic.set(currentMergedBytes)

                            // Birleştirilen geçici segment dosyasını hemen sil
                            segFile.delete()

                            if (nextIdx % 10 == 0 || nextIdx == totalSegments) {
                                outChannel.force(false)
                                HlsMetaStore.save(
                                    hlsMetaFile,
                                    HlsResumeMeta(totalSegments, nextIdx, currentMergedBytes, initAlreadyWritten)
                                )
                            }
                        } else {
                            if (downloadPhaseDone.get() && completedFiles.get(nextIdx) == null) {
                                break
                            }
                            val sig = mergeTrigger.receiveCatching()
                            if (sig.isClosed) {
                                // Kanal kapandıysa kalan hazır segmentleri son kez tara
                                if (completedFiles.get(nextIdx) == null) break
                            }
                        }
                    }
                    outChannel.force(true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                mergeFailure = t
                Log.e(TAG, "Streaming merger error at index $nextIdx: ${t.message}", t)
            } finally {
                val savedIdx = nextMergeIndexAtomic.get()
                val savedBytes = mergedBytesAtomic.get()
                if (savedIdx < totalSegments) {
                    try {
                        HlsMetaStore.save(
                            hlsMetaFile,
                            HlsResumeMeta(totalSegments, savedIdx, savedBytes, initAlreadyWritten)
                        )
                    } catch (_: Exception) {}
                }
            }
        }

        val segmentChannel = Channel<HlsSegment>(Channel.UNLIMITED)
        for (idx in startMergeIndex until totalSegments) {
            val seg = segments[idx]
            val segFile = segmentFileFor(idx)
            if (segFile.exists() && segFile.length() > 0L) {
                downloadedCount.incrementAndGet()
                downloadedBytes.addAndGet(segFile.length())
                completedFiles.set(idx, segFile)
                mergeTrigger.trySend(Unit)
            } else {
                segmentChannel.trySend(seg)
            }
        }
        segmentChannel.close()

        var fatalError: Throwable? = null
        var workerJobs: List<Job> = emptyList()
        try {
            workerJobs = (0 until currentBatchSize).map {
                launch(Dispatchers.IO) {
                    for (seg in segmentChannel) {
                        coroutineContext.ensureActive()
                        if (fatalError != null || mergeFailure != null) break
                        val tempFile = segmentFileFor(seg.index)

                        try {
                            val keyBytes = seg.keyUri?.let { uri ->
                                getOrFetchKey(uri, headers, keyCache, httpClient)
                            }
                            val size = retrySegmentOperation(
                                isRateLimitedHost = isRateLimitedHost,
                                maxRetries = if (isRateLimitedHost) 10 else MAX_RETRIES,
                                initialDelayMs = if (isRateLimitedHost) 1000L else RETRY_DELAY_MS,
                                label = "Segment ${seg.index}"
                            ) {
                                coroutineContext.ensureActive()
                                downloadSegment(seg.url, tempFile, headers, httpClient, keyBytes, seg.iv)
                            }

                            downloadedCount.incrementAndGet()
                            downloadedBytes.addAndGet(size)
                            completedFiles.set(seg.index, tempFile)
                            mergeTrigger.trySend(Unit)
                            reportProgress()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: ExpiredUrlException) {
                            fatalError = e
                            workerJobs.forEach { if (it !== coroutineContext[Job]) it.cancel() }
                            break
                        } catch (e: PausedException) {
                            fatalError = e
                            workerJobs.forEach { if (it !== coroutineContext[Job]) it.cancel() }
                            break
                        } catch (e: Exception) {
                            Log.e(TAG, "Segment ${seg.index} failed in primary worker: ${e.message}")
                            failedIndices.set(seg.index, true)
                        }
                    }
                }
            }

            workerJobs.joinAll()

            fatalError?.let { throw it }
            mergeFailure?.let { throw it }

            // Kurtarma geçişi (Rescue pass)
            val missingIndices = (startMergeIndex until totalSegments).filter { completedFiles.get(it) == null }
            if (missingIndices.isNotEmpty()) {
                Log.w(TAG, "Primary pass finished with ${missingIndices.size} missing segments. Starting rescue pass...")
                for (missingIdx in missingIndices) {
                    coroutineContext.ensureActive()
                    val seg = segments[missingIdx]
                    val tempFile = segmentFileFor(missingIdx)
                    try {
                        val keyBytes = seg.keyUri?.let { uri ->
                            getOrFetchKey(uri, headers, keyCache, httpClient)
                        }
                        val size = retrySegmentOperation(
                            isRateLimitedHost = isRateLimitedHost,
                            maxRetries = 6,
                            initialDelayMs = 1500L,
                            label = "Rescue $missingIdx"
                        ) {
                            coroutineContext.ensureActive()
                            downloadSegment(seg.url, tempFile, headers, httpClient, keyBytes, seg.iv)
                        }

                        downloadedCount.incrementAndGet()
                        downloadedBytes.addAndGet(size)
                        completedFiles.set(missingIdx, tempFile)
                        mergeTrigger.trySend(Unit)
                        reportProgress(force = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ExpiredUrlException) {
                        throw e
                    } catch (e: PausedException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Rescue pass failed for segment $missingIdx: ${e.message}")
                    }
                }
            }

            // İzole kalmış 1-2 eksik segment için standart TS null paketi dolgusu
            val stillMissing = (startMergeIndex until totalSegments).filter { completedFiles.get(it) == null }
            if (stillMissing.isNotEmpty() && stillMissing.size <= maxOf(2, (totalSegments * 0.015).toInt())) {
                Log.w(TAG, "Applying null TS packet padding for ${stillMissing.size} isolated missing segment(s)")
                val nullTsPacket = ByteArray(188).apply {
                    this[0] = 0x47.toByte()
                    this[1] = 0x1F.toByte()
                    this[2] = 0xFF.toByte()
                    this[3] = 0x10.toByte()
                }
                for (missingIdx in stillMissing) {
                    val tempFile = segmentFileFor(missingIdx)
                    tempFile.writeBytes(nullTsPacket)
                    completedFiles.set(missingIdx, tempFile)
                    mergeTrigger.trySend(Unit)
                }
            }
        } finally {
            downloadPhaseDone.set(true)
            mergeTrigger.close()
        }

        mergerJob.join()
        mergeFailure?.let { throw it }

        val mergedCount = nextMergeIndexAtomic.get()
        val expectedMergedBytes = mergedBytesAtomic.get()
        if (mergedCount != totalSegments || !tempMerge.exists() || tempMerge.length() != expectedMergedBytes || expectedMergedBytes <= 0L) {
            Log.e(
                TAG,
                "HLS streaming merge incomplete: merged=$mergedCount/$totalSegments, " +
                    "fileLen=${tempMerge.length()}, expected=$expectedMergedBytes"
            )
            return@coroutineScope false
        }

        // Başarılı: meta dosyalarını temizle ve tempMerge -> outputFile atomik yeniden adlandır
        if (hlsMetaFile.exists()) hlsMetaFile.delete()
        val hlsMetaTmp = File(parentDir, "${hlsMetaFile.name}.tmp")
        if (hlsMetaTmp.exists()) hlsMetaTmp.delete()

        if (outputFile.exists()) outputFile.delete()
        if (!tempMerge.renameTo(outputFile)) {
            tempMerge.copyTo(outputFile, overwrite = true, bufferSize = BUFFER_SIZE)
            tempMerge.delete()
        }

        outputFile.exists() && outputFile.length() == expectedMergedBytes
    }

    private suspend fun <T> retrySegmentOperation(
        isRateLimitedHost: Boolean,
        maxRetries: Int,
        initialDelayMs: Long,
        label: String,
        block: suspend () -> T
    ): T {
        val totalAttempts = maxRetries.coerceAtLeast(1)
        var currentDelay = initialDelayMs
        for (attempt in 0 until totalAttempts) {
            try {
                return if (isRateLimitedHost) {
                    rateLimitHostSemaphore.withPermit { block() }
                } else {
                    block()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PausedException) {
                throw e
            } catch (e: ExpiredUrlException) {
                if (e.code == 403 && attempt < minOf(2, totalAttempts - 1)) {
                    coroutineContext.ensureActive()
                    Log.w(TAG, "$label HTTP 403, retrying (${attempt + 1}) in ${currentDelay}ms")
                    delay(currentDelay)
                    currentDelay = (currentDelay * 1.6).toLong().coerceAtMost(10_000L)
                } else {
                    throw e
                }
            } catch (e: RetryAfterException) {
                coroutineContext.ensureActive()
                if (attempt == totalAttempts - 1) throw e
                val waitMs = maxOf(currentDelay, e.retryAfterMs)
                Log.w(TAG, "$label rate limited (429), delaying ${waitMs}ms before retry ${attempt + 1}/$totalAttempts")
                delay(waitMs)
                currentDelay = (currentDelay * 1.6).toLong().coerceAtMost(30_000L)
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                if (attempt == totalAttempts - 1) throw e
                Log.w(TAG, "$label retry ${attempt + 1}/$totalAttempts in ${currentDelay}ms: ${e.message}")
                delay(currentDelay)
                currentDelay = (currentDelay * 1.6).toLong().coerceAtMost(30_000L)
            }
        }
        return block()
    }

    private suspend fun getOrFetchKey(
        keyUri: String,
        headers: Map<String, String>,
        keyCache: ConcurrentHashMap<String, ByteArray>,
        httpClient: OkHttpClient
    ): ByteArray {
        keyCache[keyUri]?.let { return it }
        val fetched = retrySegmentOperation(
            isRateLimitedHost = false,
            maxRetries = 4,
            initialDelayMs = 300L,
            label = "AES-Key"
        ) {
            fetchBinaryBytes(keyUri, headers, httpClient)
        }
        if (fetched.size != 16) {
            throw IOException("Invalid AES-128 key size (${fetched.size} bytes) from $keyUri")
        }
        keyCache.putIfAbsent(keyUri, fetched)
        return keyCache[keyUri] ?: fetched
    }

    private suspend fun fetchBinaryBytes(
        url: String,
        headers: Map<String, String>,
        httpClient: OkHttpClient
    ): ByteArray {
        val requestBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> requestBuilder.addHeader(k, v) }
        val call = httpClient.newCall(requestBuilder.build())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        return try {
            call.execute().use { response ->
                if (response.code == 429) {
                    val retryAfterSec = response.header("Retry-After")?.toLongOrNull() ?: 2L
                    throw RetryAfterException((retryAfterSec * 1000L).coerceIn(1500L, 10_000L), "HTTP 429 for $url")
                }
                if (response.code == 401 || response.code == 403 || response.code == 410) {
                    throw ExpiredUrlException(response.code, "HTTP ${response.code} for $url")
                }
                if (!response.isSuccessful) {
                    throw IOException("Fetch failed: HTTP ${response.code} for $url")
                }
                response.body?.bytes() ?: throw IOException("Empty response for $url")
            }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun appendFileToChannel(segmentFile: File, outChannel: FileChannel, startWritePos: Long) {
        try {
            FileInputStream(segmentFile).use { inFis ->
                val inChannel = inFis.channel
                var transferred = 0L
                val size = inChannel.size()
                var pos = startWritePos
                outChannel.position(pos)
                while (transferred < size) {
                    val count = inChannel.transferTo(transferred, size - transferred, outChannel)
                    if (count <= 0L) break
                    transferred += count
                    pos += count
                    outChannel.position(pos)
                }
                if (transferred < size) {
                    inChannel.position(transferred)
                    val buf = ByteBuffer.allocate(BUFFER_SIZE)
                    while (inChannel.read(buf) != -1) {
                        buf.flip()
                        while (buf.hasRemaining()) {
                            outChannel.write(buf)
                        }
                        buf.clear()
                    }
                }
            }
        } catch (_: Exception) {
            outChannel.position(startWritePos)
            val buf = ByteArray(BUFFER_SIZE)
            FileInputStream(segmentFile).use { inp ->
                var n: Int
                while (inp.read(buf).also { n = it } != -1) {
                    val bb = ByteBuffer.wrap(buf, 0, n)
                    while (bb.hasRemaining()) {
                        outChannel.write(bb)
                    }
                }
            }
        }
    }

    private suspend fun downloadPlaylistWithRetry(
        url: String,
        headers: Map<String, String>,
        httpClient: OkHttpClient,
        retryCount: Int = 0
    ): String = withContext(Dispatchers.IO) {
        try {
            downloadPlaylist(url, headers, httpClient)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExpiredUrlException) {
            if (retryCount < 1) {
                delay(RETRY_DELAY_MS)
                downloadPlaylistWithRetry(url, headers, httpClient, retryCount + 1)
            } else {
                throw e
            }
        } catch (e: Exception) {
            if (retryCount < MAX_RETRIES) {
                Log.w(TAG, "Playlist download failed, retrying (${retryCount + 1}/$MAX_RETRIES)...")
                delay(RETRY_DELAY_MS * (retryCount + 1))
                downloadPlaylistWithRetry(url, headers, httpClient, retryCount + 1)
            } else {
                throw e
            }
        }
    }

    private suspend fun downloadPlaylist(url: String, headers: Map<String, String>, httpClient: OkHttpClient): String {
        Log.d(TAG, "Fetching playlist: $url (headers=${headers.keys})")
        val requestBuilder = Request.Builder().url(url).get()
        headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }

        val call = httpClient.newCall(requestBuilder.build())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errSnippet = try { response.body?.string()?.take(200) } catch (_: Exception) { "" }
                    Log.e(TAG, "Playlist request failed: HTTP ${response.code} for $url, body: $errSnippet")
                    if (response.code == 404 && url.contains("double_encode")) {
                        val fallbackUrl = url.substringBefore("?")
                        return downloadPlaylist(fallbackUrl, headers, httpClient)
                    }
                    if (response.code == 401 || response.code == 403 || response.code == 410) {
                        throw ExpiredUrlException(response.code, "Playlist HTTP ${response.code}")
                    }
                    throw IOException("Playlist download failed: HTTP ${response.code}")
                }
                return response.body?.string() ?: throw IOException("Empty playlist response")
            }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private suspend fun parseM3u8(
        content: String,
        baseUrl: String,
        headers: Map<String, String>,
        httpClient: OkHttpClient
    ): HlsPlaylist {
        val lines = content.lines().map { it.trim() }

        if (lines.any { it.contains("#EXT-X-STREAM-INF") }) {
            Log.d(TAG, "Master playlist detected, selecting best quality")
            val variants = mutableListOf<Pair<Int, String>>()

            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.contains("#EXT-X-STREAM-INF")) {
                    val bandwidth = Regex("BANDWIDTH=(\\d+)")
                        .find(line)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull() ?: 0

                    if (i + 1 < lines.size) {
                        val variantUrl = resolveUrl(lines[i + 1], baseUrl)
                        variants.add(bandwidth to variantUrl)
                    }
                }
                i++
            }

            val bestVariant = variants.maxByOrNull { it.first }
                ?: throw IOException("No variants found in master playlist")

            var selectedVariantUrl = bestVariant.second
            Log.d(TAG, "Selected quality: ${bestVariant.first / 1000}kbps -> $selectedVariantUrl")

            val prefs = try { UserPreferencesManager.getInstance(context) } catch (_: Exception) { null }
            val audioPref = headers["X-Audio-Preference"] ?: prefs?.preferredFilmAudio ?: "dual"

            if (audioPref == "dublaj" || audioPref == "dual") {
                if (selectedVariantUrl.contains("-a2.")) {
                    val hasTurkishAudio = lines.any {
                        it.contains("TYPE=AUDIO", ignoreCase = true) &&
                            (it.contains("Türkçe", ignoreCase = true) ||
                                it.contains("Turkish", ignoreCase = true) ||
                                it.contains("LANGUAGE=\"tr\"", ignoreCase = true))
                    }
                    if (hasTurkishAudio) {
                        val trVariant = selectedVariantUrl.replace("-a2.", "-a1.")
                        Log.i(TAG, "Switched Rapidrame variant to Turkish Dublaj: $trVariant")
                        selectedVariantUrl = trVariant
                    }
                }
            } else if (audioPref == "altyazi") {
                if (selectedVariantUrl.contains("-a1.")) {
                    val subVariant = selectedVariantUrl.replace("-a1.", "-a2.")
                    Log.i(TAG, "Switched Rapidrame variant to Turkish Subtitles: $subVariant")
                    selectedVariantUrl = subVariant
                }
            }

            val variantContent = downloadPlaylistWithRetry(selectedVariantUrl, headers, httpClient)
            return parseM3u8(variantContent, selectedVariantUrl, headers, httpClient)
        }

        return parseMediaPlaylist(content, baseUrl)
    }

    private suspend fun downloadSegment(
        url: String,
        outputFile: File,
        headers: Map<String, String>,
        httpClient: OkHttpClient,
        aesKey: ByteArray? = null,
        aesIv: ByteArray? = null
    ): Long {
        val requestBuilder = Request.Builder().url(url).get()
        headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }

        if (!headers.containsKey("Referer") && headers.containsKey("referer")) {
            headers["referer"]?.let { requestBuilder.addHeader("Referer", it) }
        }

        val partFile = File(outputFile.parentFile ?: outputFile, outputFile.name + PART_SUFFIX)
        if (partFile.exists()) partFile.delete()

        val call = httpClient.newCall(requestBuilder.build())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }

        try {
            call.execute().use { response ->
                if (response.code == 429) {
                    val retryAfter = response.header("Retry-After")?.toLongOrNull() ?: 2L
                    throw RetryAfterException((retryAfter * 1000L).coerceIn(1500L, 5000L), "HTTP 429 for $url")
                }
                if (response.code == 401 || response.code == 403 || response.code == 410) {
                    throw ExpiredUrlException(response.code, "Segment HTTP ${response.code} for $url")
                }
                if (!response.isSuccessful) {
                    Log.e(TAG, "Segment download failed: HTTP ${response.code} for $url")
                    throw IOException("Segment download failed: HTTP ${response.code}")
                }

                val body = response.body ?: throw IOException("Empty segment response")
                val inputStream = body.byteStream()
                val declaredLength = body.contentLength().takeIf { it >= 0L }
                val contentType = response.header("Content-Type")
                val isEncrypted = aesKey != null && aesIv != null

                val cipher = if (isEncrypted) {
                    Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesIv))
                    }
                } else {
                    null
                }

                var rawBytesRead = 0L
                var writtenBytes = 0L
                var checkedFirstChunk = false

                try {
                    BufferedOutputStream(FileOutputStream(partFile), BUFFER_SIZE).use { outputStream ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var bytesRead: Int

                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            coroutineContext.ensureActive()
                            if (bytesRead == 0) continue

                            if (!checkedFirstChunk) {
                                checkedFirstChunk = true
                                if (isLikelyInvalidTextPayload(buffer, bytesRead, contentType, isEncrypted)) {
                                    throw IOException("Received invalid text/HTML payload instead of video segment: $url")
                                }
                            }

                            rawBytesRead += bytesRead
                            if (cipher != null) {
                                val decrypted = cipher.update(buffer, 0, bytesRead)
                                if (decrypted != null && decrypted.isNotEmpty()) {
                                    outputStream.write(decrypted)
                                    writtenBytes += decrypted.size
                                }
                            } else {
                                outputStream.write(buffer, 0, bytesRead)
                                writtenBytes += bytesRead
                            }
                        }

                        if (cipher != null) {
                            val finalBlock = cipher.doFinal()
                            if (finalBlock != null && finalBlock.isNotEmpty()) {
                                outputStream.write(finalBlock)
                                writtenBytes += finalBlock.size
                            }
                        }
                    }
                } catch (e: Throwable) {
                    partFile.delete()
                    throw e
                }

                if (declaredLength != null && declaredLength != rawBytesRead) {
                    partFile.delete()
                    throw IOException(
                        "Segment size mismatch for $url: expected $declaredLength bytes, got $rawBytesRead"
                    )
                }

                if (writtenBytes < 188L) {
                    partFile.delete()
                    throw IOException("Segment too small ($writtenBytes bytes): $url")
                }

                if (outputFile.exists() && !outputFile.delete()) {
                    partFile.delete()
                    throw IOException("Cannot replace existing segment file: ${outputFile.name}")
                }
                if (!partFile.renameTo(outputFile)) {
                    try {
                        partFile.copyTo(outputFile, overwrite = true, bufferSize = BUFFER_SIZE)
                        partFile.delete()
                    } catch (e: Throwable) {
                        partFile.delete()
                        throw IOException("Cannot finalize segment file: ${outputFile.name}", e)
                    }
                }

                return writtenBytes
            }
        } finally {
            cancelHandle?.dispose()
        }
    }
}
