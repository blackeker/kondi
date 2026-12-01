package com.myanim.kondi.data.download

import android.content.ContextWrapper
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.TreeMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private data class HttpReply(
    val statusCode: Int,
    val statusText: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0)
)

private class MiniHttpServer(
    private val handler: (path: String, reqHeaders: Map<String, String>) -> HttpReply
) {
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool()
    private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = serverSocket.localPort

    fun start() {
        executor.execute {
            while (running.get()) {
                val clientSocket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                executor.execute {
                    clientSocket.use { sock ->
                        try {
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.US_ASCII))
                            val requestLine = reader.readLine() ?: return@use
                            val path = requestLine.split(" ").getOrNull(1) ?: "/"
                            val reqHeaders = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
                            while (true) {
                                val line = reader.readLine()
                                if (line.isNullOrEmpty()) break
                                val colon = line.indexOf(':')
                                if (colon > 0) {
                                    reqHeaders[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
                                }
                            }

                            val reply = handler(path, reqHeaders)
                            val out = sock.getOutputStream()
                            val headerText = buildString {
                                append("HTTP/1.1 ").append(reply.statusCode).append(' ').append(reply.statusText).append("\r\n")
                                append("Content-Length: ").append(reply.body.size).append("\r\n")
                                append("Connection: close\r\n")
                                reply.headers.forEach { (k, v) ->
                                    append(k).append(": ").append(v).append("\r\n")
                                }
                                append("\r\n")
                            }
                            out.write(headerText.toByteArray(Charsets.US_ASCII))
                            if (reply.body.isNotEmpty()) {
                                out.write(reply.body)
                            }
                            out.flush()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        try { serverSocket.close() } catch (_: Exception) {}
        executor.shutdownNow()
    }
}

class DownloadOptimizationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testContext() = ContextWrapper(null)

    private fun testHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    // ------------------------------------------------------------------
    // DownloadSpeedTracker
    // ------------------------------------------------------------------

    @Test
    fun `speed tracker computes smoothed EMA speed and ETA and cleans up on remove`() {
        val tracker = DownloadSpeedTracker()

        // İlk örnek yalnızca referans zaman ve byte kaydeder
        val first = tracker.update("id-1", downloadedBytes = 0L, totalBytes = 10_000L, nowMs = 1_000L)
        assertEquals(0L, first.first)
        assertEquals(-1L, first.second)

        // 250ms altı pencere hız güncellemez
        val tooSoon = tracker.update("id-1", downloadedBytes = 500L, totalBytes = 10_000L, nowMs = 1_100L)
        assertEquals(0L, tooSoon.first)

        // 1 saniyede 2000 byte -> ~2000 B/s, kalan 8000 / 2000 = 4s
        val sample2 = tracker.update("id-1", downloadedBytes = 2_000L, totalBytes = 10_000L, nowMs = 2_000L)
        assertEquals(2_000L, sample2.first)
        assertEquals(4L, sample2.second)

        // Bilinmeyen toplam boyutta ETA -1 kalmalı
        val unknownTotal = tracker.update("id-1", downloadedBytes = 4_000L, totalBytes = 0L, nowMs = 3_000L)
        assertTrue(unknownTotal.first > 0L)
        assertEquals(-1L, unknownTotal.second)

        tracker.remove("id-1")
        val reset = tracker.update("id-1", downloadedBytes = 100L, totalBytes = 1_000L, nowMs = 4_000L)
        assertEquals(0L, reset.first)
        assertEquals(-1L, reset.second)
    }

    // ------------------------------------------------------------------
    // DirectDownloadStrategy: Header Sanitization, MetaStore & Work-Stealing
    // ------------------------------------------------------------------

    @Test
    fun `direct sanitizeHeaders strips X-Requested-With outside animecix and removes Range`() {
        val headers = mapOf(
            "User-Agent" to "TestAgent",
            "Referer" to "https://animecix.net/",
            "X-Requested-With" to "com.kraptor.AnimeciX",
            "Range" to "bytes=0-100",
            "range" to "bytes=1-2"
        )

        val cdnClean = DirectDownloadStrategy.sanitizeHeaders("https://tau-video.xyz/video.mp4", headers)
        assertFalse(cdnClean.containsKey("X-Requested-With"))
        assertFalse(cdnClean.keys.any { it.equals("Range", ignoreCase = true) })
        assertEquals("TestAgent", cdnClean["User-Agent"])

        val animecixClean = DirectDownloadStrategy.sanitizeHeaders("https://cdn.animecix.net/video.mp4", headers)
        assertEquals("com.kraptor.AnimeciX", animecixClean["X-Requested-With"])
        assertFalse(animecixClean.keys.any { it.equals("Range", ignoreCase = true) })
    }

    @Test
    fun `chunkMetaStore saves, loads and validates contiguous chunk coverage`() {
        val metaFile = File(tempFolder.root, "video.mp4.kmeta")
        val ranges = listOf(
            ChunkRange(id = 0, start = 0L, current = 1_000L, end = 4_999L, active = true),
            ChunkRange(id = 1, start = 5_000L, current = 7_500L, end = 9_999L, active = true)
        )

        ChunkMetaStore.save(metaFile, totalSize = 10_000L, ranges = ranges)
        val loaded = ChunkMetaStore.load(metaFile, expectedTotalSize = 10_000L)
        assertNotNull(loaded)
        assertEquals(2, loaded!!.size)
        assertEquals(1_000L, loaded[0].current)
        assertEquals(7_500L, loaded[1].current)
        assertFalse(loaded[0].active)

        // Farklı totalSize yüklenmemeli
        assertNull(ChunkMetaStore.load(metaFile, expectedTotalSize = 12_000L))

        // Boşluk veya taşma olan aralık reddedilmeli
        val gapped = listOf(
            ChunkRange(id = 0, start = 0L, current = 0L, end = 4_000L),
            ChunkRange(id = 1, start = 5_000L, current = 5_000L, end = 9_999L)
        )
        assertFalse(ChunkMetaStore.validateContiguousCoverage(gapped, 10_000L))
    }

    @Test
    fun `acquireNextRangeOrSteal splits largest active range only above threshold`() {
        val lock = Any()
        val nextId = AtomicInteger(2)
        val minSteal = 4_000L
        val ranges = mutableListOf(
            ChunkRange(id = 0, start = 0L, current = 5_000L, end = 4_999L, active = true), // done
            ChunkRange(id = 1, start = 5_000L, current = 6_000L, end = 15_999L, active = true) // 10_000 remaining
        )

        val stolen = DirectDownloadStrategy.acquireNextRangeOrSteal(ranges, nextId, lock, minSteal)
        assertNotNull(stolen)
        assertEquals(2, stolen!!.id)
        assertEquals(11_000L, stolen.start)
        assertEquals(15_999L, stolen.end)
        assertEquals(10_999L, ranges[1].end)
        assertEquals(3, ranges.size)
        assertTrue(ChunkMetaStore.validateContiguousCoverage(ranges, 16_000L))

        // Kalan miktar eşiğin altındaysa artık çalmamalı
        ranges[1].current = 9_500L // remaining = 1_500
        ranges[2].current = 14_000L // remaining = 2_000
        assertNull(DirectDownloadStrategy.acquireNextRangeOrSteal(ranges, nextId, lock, minSteal))
    }

    @Test
    fun `directDownloadStrategy zero-merge downloads multi-chunk and resumes cleanly`() = runBlocking {
        // MIN_CHUNK_SIZE * 2 = 4 MB üzeri boyut -> multi-chunk aktif olur
        val payloadSize = 4 * 1024 * 1024 + 512 * 1024 // 4.5 MB
        val payload = ByteArray(payloadSize) { idx -> ((idx * 31) and 0xFF).toByte() }

        val rangeRequests = AtomicInteger(0)
        val server = MiniHttpServer { _, reqHeaders ->
            val rangeHeader = reqHeaders["Range"]
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").split("-")
                val start = spec[0].toLong()
                val end = spec.getOrNull(1)?.toLongOrNull() ?: (payloadSize - 1L)
                val safeEnd = end.coerceAtMost(payloadSize - 1L)
                val slice = payload.copyOfRange(start.toInt(), (safeEnd + 1L).toInt())
                rangeRequests.incrementAndGet()
                HttpReply(
                    statusCode = 206,
                    statusText = "Partial Content",
                    headers = mapOf(
                        "Accept-Ranges" to "bytes",
                        "Content-Range" to "bytes $start-$safeEnd/$payloadSize"
                    ),
                    body = slice
                )
            } else {
                HttpReply(
                    statusCode = 200,
                    statusText = "OK",
                    headers = mapOf("Accept-Ranges" to "bytes"),
                    body = payload
                )
            }
        }
        server.start()

        try {
            val client = testHttpClient()
            val strategy = DirectDownloadStrategy(testContext(), client)
            val url = "http://127.0.0.1:${server.port}/video.mp4"
            val outputFile = File(tempFolder.root, "multi.mp4")

            val ok = strategy.downloadWithConfig(
                title = "MultiTest",
                url = url,
                file = outputFile,
                headers = mapOf("X-Requested-With" to "com.kraptor.AnimeciX"),
                multiChunkEnabled = true,
                maxThreads = 4,
                httpClient = client,
                onProgress = { _, _, _ -> }
            )

            assertTrue(ok)
            assertTrue("Multi-chunk birden fazla Range isteği yapmalı", rangeRequests.get() > 1)
            assertTrue(outputFile.exists())
            assertArrayEquals(payload, outputFile.readBytes())
            assertFalse(File(tempFolder.root, "multi.mp4.part").exists())
            assertFalse(File(tempFolder.root, "multi.mp4.kmeta").exists())

            // Yarım kalmış .part + .kmeta ile resume testi
            val resumeFile = File(tempFolder.root, "resume.mp4")
            val resumePart = File(tempFolder.root, "resume.mp4.part")
            val resumeMeta = File(tempFolder.root, "resume.mp4.kmeta")
            val firstHalf = payloadSize / 2

            resumePart.writeBytes(payload.copyOfRange(0, payloadSize).apply {
                // İkinci yarısını sıfırla ki yalnızca kalan baytların indirildiği kanıtlansın
                for (i in firstHalf until size) this[i] = 0
            })
            ChunkMetaStore.save(
                resumeMeta,
                totalSize = payloadSize.toLong(),
                ranges = listOf(
                    ChunkRange(id = 0, start = 0L, current = firstHalf.toLong(), end = firstHalf - 1L),
                    ChunkRange(id = 1, start = firstHalf.toLong(), current = firstHalf.toLong(), end = payloadSize - 1L)
                )
            )

            val prevCount = rangeRequests.get()
            val resumedOk = strategy.downloadWithConfig(
                title = "ResumeTest",
                url = url,
                file = resumeFile,
                headers = emptyMap(),
                multiChunkEnabled = true,
                maxThreads = 4,
                httpClient = client,
                onProgress = { _, _, _ -> }
            )

            assertTrue(resumedOk)
            assertTrue(rangeRequests.get() > prevCount)
            assertArrayEquals(payload, resumeFile.readBytes())
            assertFalse(resumePart.exists())
            assertFalse(resumeMeta.exists())
        } finally {
            server.stop()
        }
    }

    // ------------------------------------------------------------------
    // HlsDownloader: Parsing, AES-128 Validation, Streaming Merge & Resume
    // ------------------------------------------------------------------

    @Test
    fun `parseMediaPlaylist parses media sequence, aes128 keys, ivs and init map`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MEDIA-SEQUENCE:100
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="keys/enc.key"
            #EXTINF:6.0,
            seg0.ts
            #EXTINF:6.0,
            /abs/seg1.ts
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/k2.key",IV=0x0000000000000000000000000000000F
            #EXTINF:6.0,
            seg2.ts
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:6.0,
            seg3.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val parsed = HlsDownloader.parseMediaPlaylist(m3u8, "https://cdn.example.com/hls/playlist.m3u8")
        assertEquals("https://cdn.example.com/hls/init.mp4", parsed.initUrl)
        assertEquals(4, parsed.segments.size)

        val s0 = parsed.segments[0]
        assertEquals("https://cdn.example.com/hls/seg0.ts", s0.url)
        assertEquals("https://cdn.example.com/hls/keys/enc.key", s0.keyUri)
        assertArrayEquals(ByteBuffer.allocate(16).putLong(0L).putLong(100L).array(), s0.iv)

        val s1 = parsed.segments[1]
        assertEquals("https://cdn.example.com/abs/seg1.ts", s1.url)
        assertArrayEquals(ByteBuffer.allocate(16).putLong(0L).putLong(101L).array(), s1.iv)

        val s2 = parsed.segments[2]
        assertEquals("https://cdn.example.com/hls/seg2.ts", s2.url)
        assertEquals("https://cdn.example.com/k2.key", s2.keyUri)
        assertEquals(15.toByte(), s2.iv!!.last())

        val s3 = parsed.segments[3]
        assertNull(s3.keyUri)
        assertNull(s3.iv)
    }

    @Test
    fun `isLikelyInvalidTextPayload avoids false positives on encrypted binary bytes`() {
        // Şifresiz segmentte '<' veya '{' reddedilir
        assertTrue(
            HlsDownloader.isLikelyInvalidTextPayload(
                byteArrayOf('<'.code.toByte(), 0x00, 0x01),
                3,
                "video/mp2t",
                isEncrypted = false
            )
        )

        // Şifreli segmentte ilk bayt tesadüfen '<' (0x3C) veya '{' (0x7B) olsa bile reddedilmez
        assertFalse(
            HlsDownloader.isLikelyInvalidTextPayload(
                byteArrayOf('<'.code.toByte(), 0x8A.toByte(), 0xFF.toByte(), 0x10),
                4,
                "application/octet-stream",
                isEncrypted = true
            )
        )
        assertFalse(
            HlsDownloader.isLikelyInvalidTextPayload(
                byteArrayOf('{'.code.toByte(), 0x11, 0x22, 0x33),
                4,
                "application/octet-stream",
                isEncrypted = true
            )
        )

        // Şifreli olsa da açık HTML/JSON hata sayfası veya content-type reddedilir
        assertTrue(
            HlsDownloader.isLikelyInvalidTextPayload(
                "<!DOCTYPE html><html>403</html>".toByteArray(),
                30,
                "video/mp2t",
                isEncrypted = true
            )
        )
        assertTrue(
            HlsDownloader.isLikelyInvalidTextPayload(
                byteArrayOf(0x47, 0x40, 0x00, 0x10),
                4,
                "text/html; charset=utf-8",
                isEncrypted = true
            )
        )
    }

    @Test
    fun `hlsDownloader decrypts aes128 segments with init map, streams merge and resumes cleanly`() = runBlocking {
        val aesKey = ByteArray(16) { (it + 1).toByte() }
        val initData = "FTYP_INIT_HEADER".toByteArray()
        val mediaSequence = 5L
        val plainSegments = (0 until 4).map { idx ->
            ByteArray(2048 + idx * 123) { b -> ((b + idx * 7) and 0xFF).toByte() }
        }
        val encryptedSegments = plainSegments.mapIndexed { idx, plain ->
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            val iv = HlsDownloader.sequenceIv(mediaSequence + idx)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            cipher.doFinal(plain)
        }

        val expectedOutput = ByteArrayOutputStream().apply {
            write(initData)
            plainSegments.forEach { write(it) }
        }.toByteArray()

        val playlistBytes = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:$mediaSequence
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="enc.key"
            #EXTINF:4.0,
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
            #EXTINF:4.0,
            seg2.ts
            #EXTINF:4.0,
            seg3.ts
            #EXT-X-ENDLIST
        """.trimIndent().toByteArray()

        val server = MiniHttpServer { path, _ ->
            when {
                path.endsWith("/index.m3u8") -> HttpReply(200, "OK", body = playlistBytes)
                path.endsWith("/enc.key") -> HttpReply(200, "OK", body = aesKey)
                path.endsWith("/init.mp4") -> HttpReply(200, "OK", body = initData)
                path.contains("/seg") -> {
                    val idx = path.substringAfter("/seg").substringBefore(".ts").toIntOrNull()
                    if (idx != null && idx in 0 until 4) {
                        HttpReply(200, "OK", body = encryptedSegments[idx])
                    } else {
                        HttpReply(404, "Not Found")
                    }
                }
                else -> HttpReply(404, "Not Found")
            }
        }
        server.start()

        try {
            val client = testHttpClient()
            val downloader = HlsDownloader(testContext(), client)
            val m3u8Url = "http://127.0.0.1:${server.port}/hls/index.m3u8"

            val outputFile = File(tempFolder.root, "stream.mp4")
            val ok = downloader.downloadHlsWithConfig(
                m3u8Url = m3u8Url,
                outputFile = outputFile,
                headers = emptyMap(),
                maxWorkers = 4,
                httpClient = client,
                progressCallback = { _, _, _ -> }
            )

            assertTrue(ok)
            assertTrue(outputFile.exists())
            assertArrayEquals(expectedOutput, outputFile.readBytes())
            assertFalse(File(tempFolder.root, "stream.mp4.merging").exists())
            assertFalse(File(tempFolder.root, "stream.mp4.hlsmeta").exists())
            assertFalse(File(tempFolder.root, "stream_seg_00000.ts").exists())

            // Resume testi: .merging dosyasında yarım kalmış son byte'lar varsa hlsmeta noktasına kırpıp devam etmeli
            val resumeOut = File(tempFolder.root, "resume_stream.mp4")
            val resumeMerging = File(tempFolder.root, "resume_stream.mp4.merging")
            val resumeMeta = File(tempFolder.root, "resume_stream.mp4.hlsmeta")

            val validPrefix = ByteArrayOutputStream().apply {
                write(initData)
                write(plainSegments[0])
                write(plainSegments[1])
            }.toByteArray()
            val corruptedWithTrailingGarbage = ByteArrayOutputStream().apply {
                write(validPrefix)
                write("CORRUPTED_TAIL".toByteArray())
            }.toByteArray()

            resumeMerging.writeBytes(corruptedWithTrailingGarbage)
            HlsMetaStore.save(
                resumeMeta,
                HlsResumeMeta(
                    segmentCount = 4,
                    mergedCount = 2,
                    mergedBytes = validPrefix.size.toLong(),
                    initWritten = true
                )
            )

            val resumedOk = downloader.downloadHlsWithConfig(
                m3u8Url = m3u8Url,
                outputFile = resumeOut,
                headers = emptyMap(),
                maxWorkers = 4,
                httpClient = client,
                progressCallback = { _, _, _ -> }
            )

            assertTrue(resumedOk)
            assertArrayEquals(expectedOutput, resumeOut.readBytes())
            assertFalse(resumeMerging.exists())
            assertFalse(resumeMeta.exists())
        } finally {
            server.stop()
        }
    }
}
