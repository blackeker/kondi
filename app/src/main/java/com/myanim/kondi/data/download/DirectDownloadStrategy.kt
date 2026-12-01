package com.myanim.kondi.data.download

import android.content.Context
import android.util.Log
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.util.NetworkUtils
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

class PausedException : Exception("PAUSED")

internal class ChunkRange(
    val id: Int,
    val start: Long,
    @Volatile var current: Long,
    @Volatile var end: Long,
    @Volatile var active: Boolean = false
) {
    fun remaining(): Long = (end - current + 1L).coerceAtLeast(0L)
    fun isDone(): Boolean = current > end
    fun copySnapshot(): ChunkRange = ChunkRange(id, start, current, end, active)
}

internal object ChunkMetaStore {
    fun save(metaFile: File, totalSize: Long, ranges: List<ChunkRange>) {
        val parent = metaFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmpFile = File(parent ?: File("."), "${metaFile.name}.tmp")
        val content = buildString {
            append("totalSize=").append(totalSize).append('\n')
            for (r in ranges) {
                append(r.id).append(',')
                    .append(r.start).append(',')
                    .append(r.current).append(',')
                    .append(r.end).append('\n')
            }
        }
        tmpFile.writeText(content)
        if (metaFile.exists()) {
            metaFile.delete()
        }
        if (!tmpFile.renameTo(metaFile)) {
            metaFile.writeText(content)
            tmpFile.delete()
        }
    }

    fun load(metaFile: File, expectedTotalSize: Long): MutableList<ChunkRange>? {
        if (!metaFile.exists() || expectedTotalSize <= 0L) return null
        return try {
            val lines = metaFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size < 2) return null
            val first = lines[0]
            if (!first.startsWith("totalSize=")) return null
            val metaTotal = first.substringAfter("totalSize=").toLongOrNull() ?: return null
            if (metaTotal != expectedTotalSize) return null

            val parsed = ArrayList<ChunkRange>(lines.size - 1)
            for (i in 1 until lines.size) {
                val parts = lines[i].split(',')
                if (parts.size != 4) return null
                val id = parts[0].toIntOrNull() ?: return null
                val start = parts[1].toLongOrNull() ?: return null
                val current = parts[2].toLongOrNull() ?: return null
                val end = parts[3].toLongOrNull() ?: return null
                if (start < 0L || end < start || current < start || current > end + 1L) {
                    return null
                }
                parsed.add(ChunkRange(id = id, start = start, current = current, end = end, active = false))
            }
            if (!validateContiguousCoverage(parsed, expectedTotalSize)) return null
            parsed
        } catch (_: Exception) {
            null
        }
    }

    internal fun validateContiguousCoverage(ranges: List<ChunkRange>, expectedTotalSize: Long): Boolean {
        if (ranges.isEmpty()) return false
        val sorted = ranges.sortedBy { it.start }
        if (sorted.first().start != 0L) return false
        if (sorted.last().end != expectedTotalSize - 1L) return false
        for (i in 0 until sorted.size - 1) {
            if (sorted[i].end + 1L != sorted[i + 1].start) return false
        }
        return true
    }
}

class DirectDownloadStrategy(
    private val context: Context,
    private val client: OkHttpClient
) : DownloadStrategy {

    companion object {
        private const val TAG = "DirectDownloadStrategy"
        private const val BUFFER_SIZE = 262144 // 256 KB optimal high-throughput buffer
        private const val FLUSH_THRESHOLD = 131072 // 128 KB batched FileChannel write
        internal const val MIN_CHUNK_SIZE = 2L * 1024 * 1024 // 2 MB minimum chunk size
        internal const val MIN_STEAL_SIZE = 4L * 1024 * 1024 // 4 MB minimum remaining to steal/split

        internal fun sanitizeHeaders(url: String, headers: Map<String, String>): Map<String, String> {
            val host = try { URI(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
            val allowRequestedWith = host.contains("animecix")
            return headers.filterKeys { key ->
                if (key.equals("Range", ignoreCase = true)) return@filterKeys false
                if (!allowRequestedWith && key.equals("X-Requested-With", ignoreCase = true)) return@filterKeys false
                true
            }
        }

        internal fun acquireNextRangeOrSteal(
            ranges: MutableList<ChunkRange>,
            nextRangeId: AtomicInteger,
            stateLock: Any,
            minStealSize: Long = MIN_STEAL_SIZE
        ): ChunkRange? {
            synchronized(stateLock) {
                // 1. Öncelikle bekleyen (aktif olmayan) ve tamamlanmamış bir parça varsa onu al
                val pending = ranges.firstOrNull { !it.active && !it.isDone() }
                if (pending != null) {
                    pending.active = true
                    return pending
                }

                // 2. Tüm tamamlanmamış parçalar aktifse, en çok baytı kalan yavaş parçayı böl (Work-Stealing)
                val slowest = ranges
                    .filter { it.active && it.remaining() >= minStealSize }
                    .maxByOrNull { it.remaining() }
                    ?: return null

                val remaining = slowest.remaining()
                val oldEnd = slowest.end
                val splitPoint = slowest.current + (remaining / 2L)
                if (splitPoint <= slowest.current || splitPoint > oldEnd) {
                    return null
                }

                slowest.end = splitPoint - 1L
                val stolen = ChunkRange(
                    id = nextRangeId.getAndIncrement(),
                    start = splitPoint,
                    current = splitPoint,
                    end = oldEnd,
                    active = true
                )
                ranges.add(stolen)
                return stolen
            }
        }
    }

    // Lock for multi-chunk progress & range state
    private val progressLock = Any()
    private val metaWriteLock = Any()

    // Uygulama genelinde paylaşılan yüksek eşzamanlı tekil indirme istemcisi
    private val downloadClient: OkHttpClient = NetworkUtils.sharedDownloadClient

    override suspend fun download(
        id: String,
        title: String,
        url: String,
        file: File,
        headers: Map<String, String>,
        onProgress: (progress: Int, downloaded: Long, total: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val prefManager = UserPreferencesManager.getInstance(context)
        val multiChunkEnabled = prefManager.enableMultiChunk
        val requestedThreads = prefManager.downloadThreads.coerceIn(1, 16)

        downloadWithConfig(
            title = title,
            url = url,
            file = file,
            headers = headers,
            multiChunkEnabled = multiChunkEnabled,
            maxThreads = requestedThreads,
            httpClient = downloadClient,
            onProgress = onProgress
        )
    }

    internal suspend fun downloadWithConfig(
        title: String,
        url: String,
        file: File,
        headers: Map<String, String>,
        multiChunkEnabled: Boolean,
        maxThreads: Int,
        httpClient: OkHttpClient,
        onProgress: (progress: Int, downloaded: Long, total: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        Log.i(TAG, "[$title] Starting download probe: $url")
        var totalSize = -1L
        var supportsRange = false
        val cleanHeaders = sanitizeHeaders(url, headers)

        val probe = Request.Builder().url(url)
            .header("Range", "bytes=0-0")
            .apply { cleanHeaders.forEach { (k, v) -> header(k, v) } }
            .build()

        val call = httpClient.newCall(probe)
        val probeCancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }

        try {
            try {
                call.execute().use { r ->
                    if (r.code == 401 || r.code == 403 || r.code == 404 || r.code == 410) {
                        Log.w(TAG, "[$title] Range probe HTTP ${r.code}. Trying fallback probe without Range...")
                        var fallbackSuccess = false
                        try {
                            val fallbackReq = Request.Builder().url(url)
                                .apply { cleanHeaders.forEach { (k, v) -> header(k, v) } }
                                .build()
                            val fbCall = httpClient.newCall(fallbackReq)
                            val fbCancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                                if (cause != null) fbCall.cancel()
                            }
                            try {
                                fbCall.execute().use { fbResp ->
                                    if (fbResp.isSuccessful) {
                                        totalSize = fbResp.header("Content-Length")?.toLongOrNull() ?: -1L
                                        supportsRange = fbResp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                                        fallbackSuccess = true
                                        Log.i(TAG, "[$title] Fallback probe succeeded without Range! Status=${fbResp.code}, size=$totalSize")
                                    }
                                }
                            } finally {
                                fbCancelHandle?.dispose()
                            }
                        } catch (fbEx: Exception) {
                            if (fbEx is CancellationException) throw fbEx
                        }

                        if (!fallbackSuccess) {
                            Log.e(TAG, "[$title] Probe returned fatal HTTP ${r.code}. URL is expired or forbidden.")
                            throw ExpiredUrlException(r.code, "Probe HTTP ${r.code}")
                        }
                    } else if (r.isSuccessful) {
                        if (r.code == 206) {
                            supportsRange = true
                            val contentRange = r.header("Content-Range")
                            if (contentRange != null) {
                                totalSize = contentRange.substringAfter("/").toLongOrNull() ?: -1L
                            }
                        } else {
                            totalSize = r.headers["Content-Length"]?.toLongOrNull() ?: -1L
                            val acceptRanges = r.header("Accept-Ranges")
                            if (acceptRanges.equals("bytes", ignoreCase = true)) {
                                supportsRange = true
                            }
                        }
                    }
                }
            } finally {
                probeCancelHandle?.dispose()
            }
        } catch (e: Exception) {
            if (e is CancellationException || e is ExpiredUrlException) throw e
            Log.w(TAG, "[$title] Probe connection failed: ${e.message}")
        }

        val clampedThreads = maxThreads.coerceIn(1, 16)
        val effectiveChunks = if (totalSize > 0) {
            (totalSize / MIN_CHUNK_SIZE).toInt().coerceIn(1, clampedThreads)
        } else {
            1
        }
        val useMultiChunk = supportsRange &&
            totalSize >= MIN_CHUNK_SIZE * 2 &&
            multiChunkEnabled &&
            effectiveChunks > 1

        Log.i(
            TAG,
            "[$title] Probe result: supportsRange=$supportsRange, totalSize=$totalSize bytes, " +
                "multiChunkEnabled=$multiChunkEnabled, requestedThreads=$clampedThreads. " +
                "Selected Strategy: ${if (useMultiChunk) "Multi-Chunk ($effectiveChunks Chunks, Zero-Merge)" else "Single-Thread"}"
        )

        file.parentFile?.mkdirs()

        if (useMultiChunk) {
            try {
                downloadMultiChunk(title, url, file, cleanHeaders, totalSize, effectiveChunks, httpClient, onProgress)
                true
            } catch (e: Exception) {
                if (e is CancellationException || e is PausedException || e is ExpiredUrlException) throw e
                Log.w(TAG, "[$title] Multi-chunk download failed (${e.message}), falling back to Single-Thread download...")
                cleanupMultiChunkTempFiles(file)
                downloadSingleThread(title, url, file, cleanHeaders, supportsRange, httpClient, onProgress)
            }
        } else {
            downloadSingleThread(title, url, file, cleanHeaders, supportsRange, httpClient, onProgress)
        }
    }

    private fun cleanupMultiChunkTempFiles(file: File) {
        val parentDir = file.parentFile ?: file.absoluteFile.parentFile ?: return
        val partFile = File(parentDir, "${file.name}.part")
        val metaFile = File(parentDir, "${file.name}.kmeta")
        val metaTmpFile = File(parentDir, "${file.name}.kmeta.tmp")
        val mergingFile = File(parentDir, "${file.name}.merging")
        listOf(partFile, metaFile, metaTmpFile, mergingFile).forEach { f ->
            if (f.exists() && !f.delete()) {
                Log.w(TAG, "Could not delete temp file: ${f.name}")
            }
        }
        cleanupLegacyChunkFiles(file)
    }

    private fun cleanupLegacyChunkFiles(file: File) {
        val parentDir = file.parentFile ?: file.absoluteFile.parentFile ?: return
        val prefix = "${file.name}.chunk"
        parentDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(prefix)) {
                if (!f.delete()) {
                    Log.w(TAG, "Could not delete leftover legacy chunk file: ${f.name}")
                }
            }
        }
    }

    private fun persistMetaSnapshot(metaFile: File, totalSize: Long, ranges: List<ChunkRange>, stateLock: Any) {
        val snapshots = synchronized(stateLock) {
            ranges.map { it.copySnapshot() }
        }
        synchronized(metaWriteLock) {
            try {
                ChunkMetaStore.save(metaFile, totalSize, snapshots)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist chunk metadata: ${e.message}")
            }
        }
    }

    private suspend fun downloadMultiChunk(
        title: String,
        url: String,
        file: File,
        cleanHeaders: Map<String, String>,
        totalSize: Long,
        numChunks: Int,
        httpClient: OkHttpClient,
        onProgress: (Int, Long, Long) -> Unit
    ) = coroutineScope {
        val parentDir = file.parentFile ?: file.absoluteFile.parentFile ?: File(".")
        parentDir.mkdirs()

        val partFile = File(parentDir, "${file.name}.part")
        val metaFile = File(parentDir, "${file.name}.kmeta")
        cleanupLegacyChunkFiles(file)

        val stateLock = Any()
        val loadedRanges = if (partFile.exists()) ChunkMetaStore.load(metaFile, totalSize) else null
        val ranges: MutableList<ChunkRange> = if (loadedRanges != null) {
            Log.i(TAG, "[$title] Resuming positional download from .kmeta (${loadedRanges.size} ranges)")
            loadedRanges
        } else {
            if (partFile.exists()) partFile.delete()
            if (metaFile.exists()) metaFile.delete()
            val chunkSize = totalSize / numChunks
            MutableList(numChunks) { i ->
                val startByte = i.toLong() * chunkSize
                val endByte = if (i == numChunks - 1) totalSize - 1L else startByte + chunkSize - 1L
                ChunkRange(id = i, start = startByte, current = startByte, end = endByte, active = false)
            }
        }

        val nextRangeId = AtomicInteger((ranges.maxOfOrNull { it.id } ?: -1) + 1)
        val initialDownloaded = ranges.sumOf { (it.current - it.start).coerceAtLeast(0L) }
        val totalDownloaded = AtomicLong(initialDownloaded)

        val lastCallbackTime = AtomicLong(0L)
        val lastMetaSaveTime = AtomicLong(System.currentTimeMillis())

        Log.i(
            TAG,
            "[$title] Starting Zero-Merge Multi-Chunk download: totalSize=$totalSize, workers=$numChunks, initialDownloaded=$initialDownloaded"
        )

        var completedAll = false

        RandomAccessFile(partFile, "rw").use { raf ->
            if (raf.length() != totalSize) {
                raf.setLength(totalSize)
            }
            val fileChannel = raf.channel

            persistMetaSnapshot(metaFile, totalSize, ranges, stateLock)

            try {
                val workers = (0 until numChunks).map { workerIdx ->
                    async(Dispatchers.IO) {
                        var range = acquireNextRangeOrSteal(ranges, nextRangeId, stateLock, MIN_STEAL_SIZE)
                        while (range != null && isActive) {
                            val currentRange = range
                            try {
                                downloadRangeToChannel(
                                    title = title,
                                    workerIdx = workerIdx,
                                    range = currentRange,
                                    url = url,
                                    cleanHeaders = cleanHeaders,
                                    totalSize = totalSize,
                                    fileChannel = fileChannel,
                                    httpClient = httpClient,
                                    stateLock = stateLock,
                                    totalDownloaded = totalDownloaded,
                                    lastCallbackTime = lastCallbackTime,
                                    lastMetaSaveTime = lastMetaSaveTime,
                                    metaFile = metaFile,
                                    ranges = ranges,
                                    onProgress = onProgress
                                )
                            } finally {
                                synchronized(stateLock) {
                                    currentRange.active = false
                                }
                            }
                            range = acquireNextRangeOrSteal(ranges, nextRangeId, stateLock, MIN_STEAL_SIZE)
                        }
                    }
                }
                workers.awaitAll()

                val allDone = synchronized(stateLock) {
                    ranges.all { it.isDone() }
                }
                if (!allDone) {
                    throw IOException("Not all byte ranges completed")
                }

                fileChannel.force(true)
                completedAll = true
            } catch (e: Exception) {
                Log.e(TAG, "[$title] Error during Multi-Chunk download: ${e.message}", e)
                throw e
            } finally {
                if (!completedAll) {
                    try {
                        fileChannel.force(false)
                    } catch (_: Exception) {}
                    persistMetaSnapshot(metaFile, totalSize, ranges, stateLock)
                }
            }
        }

        // RandomAccessFile kapandıktan sonra sıfır kopyalamalı yeniden adlandırma
        val partLength = partFile.length()
        if (partLength != totalSize) {
            throw IOException("Part file size mismatch before finalize: expected $totalSize, got $partLength")
        }

        if (metaFile.exists()) metaFile.delete()
        val metaTmp = File(parentDir, "${file.name}.kmeta.tmp")
        if (metaTmp.exists()) metaTmp.delete()

        if (file.exists()) file.delete()
        var renamed = partFile.renameTo(file)
        if (!renamed) {
            try {
                partFile.copyTo(file, overwrite = true, bufferSize = BUFFER_SIZE)
                partFile.delete()
                renamed = file.exists()
            } catch (e: Exception) {
                Log.w(TAG, "[$title] Fallback copy from part file failed: ${e.message}")
            }
        }

        if (!renamed || file.length() != totalSize) {
            val actual = if (file.exists()) file.length() else -1L
            if (file.exists()) file.delete()
            throw IOException("Failed to finalize target file: expected $totalSize bytes, got $actual")
        }

        Log.i(TAG, "[$title] Multi-Chunk completed (Zero-Merge). Size: ${file.length()} bytes.")
    }

    private suspend fun downloadRangeToChannel(
        title: String,
        workerIdx: Int,
        range: ChunkRange,
        url: String,
        cleanHeaders: Map<String, String>,
        totalSize: Long,
        fileChannel: FileChannel,
        httpClient: OkHttpClient,
        stateLock: Any,
        totalDownloaded: AtomicLong,
        lastCallbackTime: AtomicLong,
        lastMetaSaveTime: AtomicLong,
        metaFile: File,
        ranges: List<ChunkRange>,
        onProgress: (Int, Long, Long) -> Unit
    ) {
        var attempt = 0
        val maxAttempts = 10

        while (coroutineContext.isActive) {
            var actualStart = 0L
            var targetEnd = -1L
            synchronized(stateLock) {
                if (range.isDone()) {
                    return
                }
                actualStart = range.current
                targetEnd = range.end
            }

            try {
                Log.d(TAG, "[$title] Worker $workerIdx Range#${range.id} connecting: $actualStart-$targetEnd (attempt ${attempt + 1})")
                val req = Request.Builder().url(url)
                    .apply { cleanHeaders.forEach { (k, v) -> header(k, v) } }
                    .header("Range", "bytes=$actualStart-$targetEnd")
                    .build()

                val call = httpClient.newCall(req)
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }

                var shouldAbortCall = false
                try {
                    call.execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403 || resp.code == 404 || resp.code == 410) {
                            Log.e(TAG, "[$title] Range#${range.id} fatal HTTP ${resp.code}. URL is expired or forbidden.")
                            throw ExpiredUrlException(resp.code, "Chunk${range.id} HTTP ${resp.code}")
                        }
                        if (resp.code != 206) {
                            Log.e(TAG, "[$title] Range#${range.id} expected HTTP 206 but got ${resp.code}. Range not honoured.")
                            throw Exception("Chunk${range.id} expected HTTP 206, got ${resp.code}")
                        }
                        val contentRange = resp.header("Content-Range")
                        if (contentRange != null) {
                            val raw = contentRange.trim()
                            val spaceIndex = raw.indexOf(' ')
                            val rangePart = if (
                                spaceIndex > 0 && raw.substring(0, spaceIndex).equals("bytes", ignoreCase = true)
                            ) {
                                raw.substring(spaceIndex + 1)
                            } else {
                                raw
                            }.substringBefore('/')
                            val rangeStart = rangePart.substringBefore('-').trim().toLongOrNull()
                            if (rangeStart == null || rangeStart != actualStart) {
                                Log.e(TAG, "[$title] Range#${range.id} Content-Range mismatch: '$contentRange' (expected start $actualStart)")
                                throw Exception("Chunk${range.id} Content-Range mismatch: $contentRange")
                            }
                        }

                        val body = resp.body ?: throw Exception("Chunk${range.id} null body")
                        val inp = body.byteStream()
                        val buf = ByteArray(BUFFER_SIZE)
                        var bufPos = 0
                        var lastFlushTime = System.currentTimeMillis()
                        var yieldCounter = 0

                        fun flushBuffer(): Boolean {
                            if (bufPos <= 0) return false
                            var writeOffset = 0L
                            var bytesToWrite = 0
                            var finished = false
                            var stolenTail = false

                            synchronized(stateLock) {
                                val allowed = (range.end - range.current + 1L).coerceAtLeast(0L)
                                if (allowed <= 0L) {
                                    bytesToWrite = 0
                                    writeOffset = range.current
                                    finished = true
                                    stolenTail = range.end < targetEnd
                                } else {
                                    bytesToWrite = minOf(bufPos.toLong(), allowed).toInt()
                                    writeOffset = range.current
                                    range.current += bytesToWrite
                                    finished = range.current > range.end
                                    stolenTail = (bytesToWrite < bufPos) || (finished && range.end < targetEnd)
                                }
                            }

                            if (bytesToWrite > 0) {
                                try {
                                    writeFully(fileChannel, buf, bytesToWrite, writeOffset)
                                } catch (ioe: Throwable) {
                                    synchronized(stateLock) {
                                        if (range.current > writeOffset) {
                                            range.current = writeOffset
                                        }
                                    }
                                    throw ioe
                                }
                                val currentTotal = totalDownloaded.addAndGet(bytesToWrite.toLong())
                                val pct = ((currentTotal * 100) / totalSize).toInt().coerceIn(0, 99)
                                val now = System.currentTimeMillis()

                                var shouldCallback = false
                                synchronized(progressLock) {
                                    if (now - lastCallbackTime.get() >= 1000L) {
                                        lastCallbackTime.set(now)
                                        shouldCallback = true
                                    }
                                }
                                if (shouldCallback) {
                                    onProgress(pct, currentTotal, totalSize)
                                    if (now - lastMetaSaveTime.get() >= 2500L) {
                                        lastMetaSaveTime.set(now)
                                        persistMetaSnapshot(metaFile, totalSize, ranges, stateLock)
                                    }
                                }
                            }

                            bufPos = 0
                            lastFlushTime = System.currentTimeMillis()
                            if (stolenTail) shouldAbortCall = true
                            return finished
                        }

                        while (coroutineContext.isActive) {
                            val currentRemaining = synchronized(stateLock) {
                                (range.end - range.current + 1L).coerceAtLeast(0L)
                            }
                            if (currentRemaining <= 0L) {
                                shouldAbortCall = range.end < targetEnd
                                break
                            }
                            val unbufferedRemaining = (currentRemaining - bufPos.toLong()).coerceAtLeast(0L)
                            if (unbufferedRemaining <= 0L) {
                                val done = flushBuffer()
                                if (done) break
                                continue
                            }

                            val maxReadNow = minOf((buf.size - bufPos).toLong(), unbufferedRemaining).toInt().coerceAtLeast(1)
                            val n = inp.read(buf, bufPos, maxReadNow)
                            if (n == -1) {
                                flushBuffer()
                                break
                            }
                            bufPos += n

                            val now = System.currentTimeMillis()
                            val hitBufferCap = bufPos >= FLUSH_THRESHOLD || bufPos >= buf.size
                            val hitTimeCap = (now - lastFlushTime >= 400L) && bufPos > 0
                            val hitEnd = bufPos.toLong() >= currentRemaining

                            if (hitBufferCap || hitTimeCap || hitEnd) {
                                val done = flushBuffer()
                                if (done) break
                            }

                            if (++yieldCounter % 64 == 0) {
                                yield()
                            }
                        }

                        if (!coroutineContext.isActive) {
                            shouldAbortCall = true
                            flushBuffer()
                            throw CancellationException("Download cancelled")
                        }
                    }
                } catch (innerEx: Throwable) {
                    shouldAbortCall = true
                    throw innerEx
                } finally {
                    if (shouldAbortCall) {
                        call.cancel()
                    }
                    cancelHandle?.dispose()
                }

                // Aralık tamamlandı mı yoksa yalnızca kısmen okuyup bağlantı kapandı mı kontrol et
                val isRangeDone = synchronized(stateLock) { range.isDone() }
                if (isRangeDone) {
                    Log.d(TAG, "[$title] Worker $workerIdx completed Range#${range.id}.")
                    return
                } else {
                    throw IOException("Range#${range.id} stream ended prematurely before reaching ${range.end}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                if (e is PausedException || e is ExpiredUrlException) {
                    throw e
                }
                attempt++
                Log.w(TAG, "[$title] Range#${range.id} failed on attempt $attempt: ${e.message}. Retrying...")
                if (attempt >= maxAttempts) {
                    Log.e(TAG, "[$title] Range#${range.id} exceeded maximum retry attempts ($maxAttempts).")
                    throw e
                }
                val delayMs = 1000L + kotlin.random.Random.nextLong(0, 500)
                delay(delayMs)
            }
        }
    }

    private fun writeFully(channel: FileChannel, data: ByteArray, length: Int, startOffset: Long) {
        val buffer = ByteBuffer.wrap(data, 0, length)
        var pos = startOffset
        while (buffer.hasRemaining()) {
            val written = channel.write(buffer, pos)
            if (written <= 0) {
                throw IOException("FileChannel.write returned $written bytes at offset $pos")
            }
            pos += written
        }
    }

    private suspend fun downloadSingleThread(
        title: String,
        url: String,
        file: File,
        cleanHeaders: Map<String, String>,
        supportsRange: Boolean,
        httpClient: OkHttpClient,
        onProgress: (Int, Long, Long) -> Unit
    ): Boolean {
        var completed = false
        var attempt = 0
        val maxAttempts = 10
        var dynamicSupportsRange = supportsRange

        while (!completed && attempt < maxAttempts && coroutineContext.isActive) {
            try {
                file.parentFile?.mkdirs()
                val existingBytes = if (file.exists()) file.length() else 0L
                Log.i(TAG, "[$title] Starting Single-Thread download. Existing bytes: $existingBytes, supportsRange=$dynamicSupportsRange (attempt ${attempt + 1})")

                val reqBuilder = Request.Builder().url(url)
                    .apply { cleanHeaders.forEach { (k, v) -> header(k, v) } }

                if (existingBytes > 0 && dynamicSupportsRange) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                } else if (existingBytes > 0 && !dynamicSupportsRange) {
                    if (file.exists()) file.delete()
                }

                val call = httpClient.newCall(reqBuilder.build())
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }

                try {
                    call.execute().use { response ->
                        if (response.code == 401 || response.code == 403 || response.code == 404 || response.code == 410) {
                            Log.e(TAG, "[$title] Single-Thread fatal HTTP ${response.code}. URL is expired or forbidden.")
                            throw ExpiredUrlException(response.code, "HTTP ${response.code}: ${response.message}")
                        }
                        if (!response.isSuccessful && response.code != 206 && response.code != 416 && response.code != 200) {
                            Log.e(TAG, "[$title] Single-Thread request failed: HTTP ${response.code}")
                            throw Exception("HTTP ${response.code}: ${response.message}")
                        }

                        if (response.code == 416) {
                            Log.i(TAG, "[$title] Already fully downloaded (HTTP 416).")
                            onProgress(100, existingBytes, existingBytes)
                            completed = true
                            return@use
                        }

                        val responseCode = response.code
                        val appendMode = (responseCode == 206 && existingBytes > 0 && dynamicSupportsRange)

                        if (responseCode == 200 && existingBytes > 0) {
                            Log.i(TAG, "[$title] Range not supported by server (HTTP 200 returned). Deleting existing file and restarting from scratch.")
                            if (file.exists()) file.delete()
                            dynamicSupportsRange = false
                        }

                        val body = response.body ?: throw Exception("Null body")

                        val contentRange = response.header("Content-Range")
                        var parsedTotalSize = -1L
                        if (contentRange != null) {
                            parsedTotalSize = contentRange.substringAfter("/").toLongOrNull() ?: -1L
                        }

                        val contentSize = response.header("Content-Length")?.toLongOrNull() ?: body.contentLength()
                        val totalExpectedSize = if (parsedTotalSize > 0) {
                            parsedTotalSize
                        } else if (responseCode == 206) {
                            if (contentSize > 0) contentSize + existingBytes else -1L
                        } else {
                            contentSize
                        }

                        Log.i(TAG, "[$title] Single-Thread connected: HTTP $responseCode, appendMode=$appendMode, totalExpectedSize=$totalExpectedSize bytes")

                        val startBytes = if (appendMode) existingBytes else 0L
                        onProgress(if (totalExpectedSize > 0) ((startBytes * 100) / totalExpectedSize).toInt() else 0, startBytes, totalExpectedSize)

                        val buf = ByteArray(BUFFER_SIZE)
                        var n = 0
                        var totalRead = startBytes
                        var lastCallbackTime = 0L
                        var yieldCounter = 0

                        file.parentFile?.mkdirs()
                        java.io.BufferedOutputStream(java.io.FileOutputStream(file, appendMode), BUFFER_SIZE).use { fos ->
                            val inp = body.byteStream()
                            while (coroutineContext.isActive && inp.read(buf).also { n = it } != -1) {
                                fos.write(buf, 0, n)
                                totalRead += n

                                if (++yieldCounter % 16 == 0) {
                                    yield()
                                }

                                val pct = if (totalExpectedSize > 0) ((totalRead * 100) / totalExpectedSize).toInt().coerceIn(0, 99) else 0
                                val now = System.currentTimeMillis()

                                if (now - lastCallbackTime >= 1000L) {
                                    lastCallbackTime = now
                                    onProgress(pct, totalRead, totalExpectedSize)
                                }
                            }
                        }
                        Log.i(TAG, "[$title] Single-Thread download completed successfully. Total size: $totalRead bytes")
                        completed = true
                    }
                } finally {
                    cancelHandle?.dispose()
                }
            } catch (e: CancellationException) {
                Log.i(TAG, "[$title] Single-Thread download cancelled.")
                throw e
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                if (e is PausedException || e is ExpiredUrlException) {
                    if (e is PausedException) Log.i(TAG, "[$title] Single-Thread download paused by user.")
                    throw e
                }
                attempt++
                val isSslOrCertError = e is javax.net.ssl.SSLException || e.message?.contains("CertPathValidatorException") == true
                Log.w(TAG, "[$title] Single-Thread failed on attempt $attempt: ${e.message}. Retrying...")
                if (attempt >= maxAttempts || (isSslOrCertError && attempt >= 2)) {
                    Log.e(TAG, "[$title] Single-Thread exceeded maximum retry attempts ($attempt). Failing download.")
                    throw e
                }

                val delayMs = minOf(1000L * (1L shl minOf(attempt, 20)), 30000L) + kotlin.random.Random.nextLong(0, 1000)
                delay(delayMs)
            }
        }
        return completed
    }
}
