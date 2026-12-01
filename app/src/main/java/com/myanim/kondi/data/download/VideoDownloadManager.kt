package com.myanim.kondi.data.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.util.Log
import android.net.NetworkCapabilities
import android.provider.MediaStore
import android.os.Build
import android.content.ContentValues
import android.os.Environment
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.myanim.kondi.data.animecix.AnimecixRepository
import com.myanim.kondi.data.download.resolve.HeaderPolicy
import com.myanim.kondi.data.download.resolve.ResolveContext
import com.myanim.kondi.data.download.resolve.StreamKind
import com.myanim.kondi.data.download.resolve.StreamResolverRegistry
import com.myanim.kondi.data.local.Download
import com.myanim.kondi.data.local.DownloadStatus
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.prefs.UserPreferencesManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class DownloadSpeedTracker {
    private data class Sample(
        var lastBytes: Long,
        var lastTimeMs: Long,
        var emaBytesPerSec: Double
    )

    private val samples = ConcurrentHashMap<String, Sample>()

    fun update(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Long, Long> {
        val prev = samples[id]
        if (prev == null) {
            samples[id] = Sample(downloadedBytes, nowMs, 0.0)
            return 0L to -1L
        }

        val dtMs = nowMs - prev.lastTimeMs
        if (dtMs < 250L) {
            val speed = prev.emaBytesPerSec.toLong().coerceAtLeast(0L)
            return speed to computeEta(downloadedBytes, totalBytes, speed)
        }

        val deltaBytes = (downloadedBytes - prev.lastBytes).coerceAtLeast(0L)
        val instantSpeed = (deltaBytes * 1000.0) / dtMs.toDouble()
        val smoothed = if (prev.emaBytesPerSec <= 0.0) {
            instantSpeed
        } else {
            0.35 * instantSpeed + 0.65 * prev.emaBytesPerSec
        }

        prev.lastBytes = downloadedBytes
        prev.lastTimeMs = nowMs
        prev.emaBytesPerSec = smoothed

        val speedBytesPerSec = smoothed.toLong().coerceAtLeast(0L)
        val etaSeconds = computeEta(downloadedBytes, totalBytes, speedBytesPerSec)
        return speedBytesPerSec to etaSeconds
    }

    fun remove(id: String) {
        samples.remove(id)
    }

    fun clear() {
        samples.clear()
    }

    private fun computeEta(downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long): Long {
        if (totalBytes <= 0L || speedBytesPerSec <= 0L) return -1L
        val remaining = (totalBytes - downloadedBytes).coerceAtLeast(0L)
        return remaining / speedBytesPerSec
    }
}

class VideoDownloadManager constructor(
    private val context: Context,
    private val animecixRepository: AnimecixRepository
) : DownloadManager {
    
    companion object {
        @Volatile
        private var INSTANCE: VideoDownloadManager? = null
        private const val PREFS_NAME = "kondi_prefs"
        private const val HEADERS_PREFS_NAME = "kondi_download_headers_prefs"
        private const val KEY_MAX_DOWNLOADS = "max_concurrent_downloads"
        private const val RESOLUTION_CACHE_TTL_MS = 10L * 60L * 1000L

        fun getInstance(context: Context): VideoDownloadManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: VideoDownloadManager(context.applicationContext, AnimecixRepository()).also { INSTANCE = it }
            }
        }
    }

    private data class CachedResolution(
        val resolvedUrl: String,
        val headers: Map<String, String>,
        val kindHint: StreamKind? = null,
        val cachedAtMs: Long = System.currentTimeMillis()
    )

    private val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val headersPrefs = context.getSharedPreferences(HEADERS_PREFS_NAME, Context.MODE_PRIVATE)
    private val database = KondiDatabase.getDatabase(context)
    private val dao = database.downloadDao()
    private val notificationManager = DownloadNotificationManager.getInstance(context)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(64, 5, TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 32
        })
        .build()
    
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val pausedDownloads = ConcurrentHashMap<String, Boolean>()
    private val cancelledDownloads = ConcurrentHashMap.newKeySet<String>()
    private val activeProgressMap = ConcurrentHashMap<String, Int>()
    private val knownTotalBytesMap = ConcurrentHashMap<String, Long>()
    private val downloadHeadersMap = ConcurrentHashMap<String, Map<String, String>>()
    private val resolvedStreamCache = ConcurrentHashMap<String, CachedResolution>()
    private val preResolvingUrls = ConcurrentHashMap.newKeySet<String>()
    private val triggeredPrefetchSet = ConcurrentHashMap.newKeySet<String>()
    private val triggeredPreResolveSet = ConcurrentHashMap.newKeySet<String>()
    private val resolveSemaphore = kotlinx.coroutines.sync.Semaphore(2)
    private val speedTracker = DownloadSpeedTracker()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val ytDlpDownloader = YtDlpDownloader()
    
    var maxConcurrentDownloads: Int
        get() = com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context).maxConcurrentDownloads
        set(value) {
            com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context).maxConcurrentDownloads = value
            triggerQueueProcessing()
        }

    private val _downloadsFlow = MutableStateFlow<List<Download>>(emptyList())
    override val downloadsFlow: StateFlow<List<Download>> = _downloadsFlow.asStateFlow()

    private val _speedsFlow = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val speedsFlow: StateFlow<Map<String, Long>> = _speedsFlow.asStateFlow()

    private val _etasFlow = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val etasFlow: StateFlow<Map<String, Long>> = _etasFlow.asStateFlow()

    private val queueTriggerChannel = Channel<Unit>(Channel.CONFLATED)
    val wifiOnlyDownloads = ConcurrentHashMap.newKeySet<String>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getStringExtra(DownloadActionReceiver.EXTRA_DOWNLOAD_ID) ?: return
            when (intent.action) {
                DownloadActionReceiver.ACTION_DOWNLOAD_CANCEL -> cancelDownload(id)
                DownloadActionReceiver.ACTION_DOWNLOAD_PAUSE -> pauseDownload(id)
                DownloadActionReceiver.ACTION_DOWNLOAD_RESUME -> resumeDownload(id)
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(DownloadActionReceiver.ACTION_DOWNLOAD_CANCEL)
            addAction(DownloadActionReceiver.ACTION_DOWNLOAD_PAUSE)
            addAction(DownloadActionReceiver.ACTION_DOWNLOAD_RESUME)
        }
        LocalBroadcastManager.getInstance(context).registerReceiver(broadcastReceiver, filter)
        
        scope.launch {
            dao.getAllDownloads().collect { downloads ->
                _downloadsFlow.value = downloads
            }
        }

        // Kuyruk işleme döngüsü: Channel.CONFLATED sayesinde hiçbir tetikleme kaybolmaz
        scope.launch(Dispatchers.IO) {
            for (trigger in queueTriggerChannel) {
                processQueue()
            }
        }
        
        triggerQueueProcessing()
        
        scope.launch {
            resumeInterruptedDownloads()
        }

        registerNetworkCallback()
    }

    private fun registerNetworkCallback() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = cm.getNetworkCapabilities(network) ?: return
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        Log.i("VideoDownloadManager", "Wi-Fi bağlantısı sağlandı. Kuyruktaki indirmeler tetikleniyor.")
                        onWifiConnected()
                    }
                }

                override fun onLost(network: Network) {
                    if (!isWifiConnected()) {
                        Log.i("VideoDownloadManager", "Wi-Fi bağlantısı kesildi.")
                        onWifiDisconnected()
                    }
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.e("VideoDownloadManager", "NetworkCallback kaydı başarısız oldu", e)
        }
    }

    private fun onWifiConnected() {
        scope.launch(Dispatchers.IO) {
            try {
                // Wi-Fi bekleniyor olarak bekletilen indirmeleri tekrar PENDING durumuna geçir
                val allDownloads = dao.getAllDownloadsSync()
                var restoredCount = 0
                for (download in allDownloads) {
                    if (download.errorMessage == "Wi-Fi bekleniyor" || download.errorMessage == "WiFi gerekli") {
                        restoredCount++
                        updateDownloadInDb(download.id) {
                            it.copy(
                                status = DownloadStatus.PENDING.name,
                                errorMessage = null
                            )
                        }
                    }
                }
                if (restoredCount > 0) {
                    Log.i("VideoDownloadManager", "$restoredCount adet Wi-Fi bekleyen indirme kuyruğa yeniden alındı.")
                }
                triggerQueueProcessing()
            } catch (e: Exception) {
                Log.e("VideoDownloadManager", "onWifiConnected işlenirken hata", e)
            }
        }
    }

    private fun onWifiDisconnected() {
        scope.launch(Dispatchers.IO) {
            try {
                val prefs = com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context)
                if (!prefs.downloadOverMobileAllowed) {
                    // Wi-Fi gerektiren indirmeleri bekleme moduna alarak kotayı koru
                    val activeIds = downloadJobs.keys.toList()
                    for (id in activeIds) {
                        if (wifiOnlyDownloads.contains(id)) {
                            Log.i("VideoDownloadManager", "Wi-Fi koptu, $id için indirme Wi-Fi bekleniyor olarak bekletiliyor.")
                            pauseDownload(id)
                            updateDownloadInDb(id) {
                                it.copy(
                                    status = DownloadStatus.PENDING.name,
                                    errorMessage = "Wi-Fi bekleniyor"
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("VideoDownloadManager", "onWifiDisconnected işlenirken hata", e)
            }
        }
    }

    private suspend fun resumeInterruptedDownloads() = withContext(Dispatchers.IO) {
        val allDownloads = dao.getAllDownloadsSync().ifEmpty { _downloadsFlow.value }
        val tempDir = getTempDirectory()

        for (download in allDownloads) {
            if (download.status != DownloadStatus.COMPLETED.name) {
                var updated = download

                // 1. Animecix lazy URL'lerinde başlıkta bölüm eki eksikse URL'den alıp onar
                if (download.url.startsWith("animecix://resolve")) {
                    try {
                        val uri = android.net.Uri.parse(download.url)
                        val s = uri.getQueryParameter("season")?.toIntOrNull() ?: 1
                        val e = uri.getQueryParameter("episode")?.toIntOrNull() ?: 0
                        if (e > 0) {
                            val sStr = s.toString().padStart(2, '0')
                            val eStr = e.toString().padStart(2, '0')
                            val expectedSuffix = "_s${sStr}_e${eStr}"
                            if (!download.title.contains(expectedSuffix)) {
                                val baseTitle = download.title.substringBefore("_s").removeSuffix(".mp4").trim()
                                val newTitle = DownloadUtils.createAnimecixFileName(baseTitle, s, e)
                                updated = updated.copy(title = newTitle)
                                Log.i("VideoDownloadManager", "Auto-healed download title from '${download.title}' to '$newTitle'")
                            }
                        }
                    } catch (_: Exception) {}
                }

                // 2. Geçici klasördeki dosya yolunu her download ID'sine özel benzersiz yap (çakışmaları ve kilitlenmeleri önler)
                val currentFile = File(updated.filePath)
                val isTempFile = currentFile.parentFile?.name == "Kondi_Temp" || updated.filePath.contains("Kondi_Temp")
                if (isTempFile) {
                    val cleanTitle = DownloadUtils.sanitizeFileName(updated.title.removeSuffix(".mp4")).take(40).ifBlank { "video" }
                    val expectedUniqueName = "${updated.id}_${cleanTitle}.mp4"
                    if (currentFile.name != expectedUniqueName) {
                        val uniqueFile = File(tempDir, expectedUniqueName)
                        // Eski çakışan paylaşılan .part ve .kmeta dosyalarını temizle
                        if (currentFile.exists() && currentFile.name != expectedUniqueName) {
                            try {
                                File(currentFile.parentFile, "${currentFile.name}.part").delete()
                                File(currentFile.parentFile, "${currentFile.name}.kmeta").delete()
                                File(currentFile.parentFile, "${currentFile.name}.kmeta.tmp").delete()
                            } catch (_: Exception) {}
                        }
                        updated = updated.copy(filePath = uniqueFile.absolutePath, progress = 0, downloadedBytes = 0)
                        Log.i("VideoDownloadManager", "Assigned unique temp file for download ID ${updated.id}: ${uniqueFile.name}")
                    }
                }

                // 3. Yarım kalan veya takılı kalan DOWNLOADING durumundakileri temiz PENDING'e çevir
                if (updated.status == DownloadStatus.DOWNLOADING.name) {
                    if (pausedDownloads[updated.id] != true) {
                        updated = updated.copy(status = DownloadStatus.PENDING.name, progress = 0, downloadedBytes = 0, errorMessage = null)
                    } else {
                        updated = updated.copy(status = DownloadStatus.PAUSED.name)
                    }
                }

                if (updated != download) {
                    dao.updateDownload(updated)
                }
            }
        }
        triggerQueueProcessing()
    }

    internal fun triggerQueueProcessing() {
        queueTriggerChannel.trySend(Unit)
    }

    private suspend fun processQueue() = withContext(Dispatchers.IO) {
        try {
            val runningIds = downloadJobs.keys.toList()
            val activeUnder80Count = runningIds.count { activeId ->
                (activeProgressMap[activeId] ?: 0) < 80
            }

            val maxAllowed = maxConcurrentDownloads + 1
            if (runningIds.size >= maxAllowed) {
                prefetchNextPendingDownload()
                return@withContext
            }
            if (activeUnder80Count >= maxConcurrentDownloads) {
                prefetchNextPendingDownload()
                return@withContext
            }

            val slotsAvailable = minOf(
                maxAllowed - runningIds.size,
                maxConcurrentDownloads - activeUnder80Count
            )
            if (slotsAvailable <= 0) {
                prefetchNextPendingDownload()
                return@withContext
            }

            val isWifi = isWifiConnected()
            val pendingDownloads = dao.getDownloadsByStatusSync(DownloadStatus.PENDING.name)
                .filter { download ->
                    if (pausedDownloads[download.id] == true ||
                        cancelledDownloads.contains(download.id) ||
                        downloadJobs.containsKey(download.id)
                    ) {
                        return@filter false
                    }
                    val needsWifi = wifiOnlyDownloads.contains(download.id) ||
                            download.errorMessage == "Wi-Fi bekleniyor" ||
                            download.errorMessage == "WiFi gerekli"
                    if (needsWifi && !isWifi) {
                        return@filter false
                    }
                    true
                }
                .sortedBy { it.queueOrder }
                .take(slotsAvailable)

            if (pendingDownloads.isEmpty()) return@withContext

            for (download in pendingDownloads) {
                Log.i("VideoDownloadManager", "[${download.title}] Kuyruktan indirme başlatılıyor (ID: ${download.id})")
                val isWifiWait = download.errorMessage == "Wi-Fi bekleniyor" || download.errorMessage == "WiFi gerekli"
                updateDownloadInDb(download.id) {
                    it.copy(
                        status = DownloadStatus.DOWNLOADING.name,
                        errorMessage = if (isWifiWait) null else it.errorMessage
                    )
                }

                val file = if (download.filePath.startsWith("content://") || !download.filePath.startsWith("/")) {
                    // content:// veya bozuk dosya yolu varsa güvenli Kondi_Temp dosyasına yönlendir
                    val sanitized = sanitizeFileName(download.title.removeSuffix(".mp4")).ifBlank { "video" }
                    val fallbackFile = File(getTempDirectory(), "${download.id}_${sanitized.take(50)}.mp4")
                    updateDownloadInDb(download.id) { it.copy(filePath = fallbackFile.absolutePath) }
                    fallbackFile
                } else {
                    File(download.filePath)
                }
                val initialHeaders = getDownloadHeaders(download.id)
                val job = scope.launch(Dispatchers.IO) {
                    try {
                        executeDownload(download.id, download.title, download.url, file, initialHeaders)
                    } finally {
                        downloadJobs.remove(download.id)
                        activeProgressMap.remove(download.id)
                        knownTotalBytesMap.remove(download.id)
                        triggeredPrefetchSet.remove(download.id)
                        triggeredPreResolveSet.remove(download.id)
                        clearSpeedAndEta(download.id)
                        updateServiceState()
                        triggerQueueProcessing()
                    }
                }
                downloadJobs[download.id] = job
                updateServiceState()
            }

            prefetchNextPendingDownload()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("VideoDownloadManager", "processQueue hatası", e)
        }
    }

    @Volatile private var isServiceRunning = false

    private fun updateServiceState() {
        try {
            if (downloadJobs.isNotEmpty()) {
                if (!isServiceRunning) {
                    val intent = Intent(context, VideoDownloadService::class.java).apply {
                        action = VideoDownloadService.ACTION_START
                    }
                    ContextCompat.startForegroundService(context, intent)
                    isServiceRunning = true
                }
            } else {
                if (isServiceRunning) {
                    val intent = Intent(context, VideoDownloadService::class.java).apply {
                        action = VideoDownloadService.ACTION_STOP
                    }
                    ContextCompat.startForegroundService(context, intent)
                    isServiceRunning = false
                }
            }
        } catch (e: Exception) {
            Log.e("VideoDownloadManager", "Failed to update service state", e)
        }
    }

    fun getTempDirectory(): File {
        val external = context.getExternalFilesDir(null)
        val dir = if (external != null) File(external, "Kondi_Temp") else File(context.filesDir, "Kondi_Temp")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        if (!dir.exists() || !dir.canWrite()) {
            val fallback = File(context.filesDir, "Kondi_Temp")
            if (!fallback.exists()) fallback.mkdirs()
            return fallback
        }
        return dir
    }

    private fun mergeRequestHeaders(cookies: String, headers: Map<String, String>): Map<String, String> {
        if (cookies.isBlank() && headers.isEmpty()) return emptyMap()
        val merged = LinkedHashMap<String, String>(headers.size + 1)
        merged.putAll(headers)
        if (cookies.isNotBlank() && merged.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            merged["Cookie"] = cookies
        }
        return merged
    }

    private fun saveDownloadHeaders(id: String, headers: Map<String, String>) {
        if (headers.isEmpty()) {
            downloadHeadersMap.remove(id)
            headersPrefs.edit().remove(id).apply()
            return
        }
        val copy = headers.toMap()
        downloadHeadersMap[id] = copy
        try {
            val json = JSONObject()
            copy.forEach { (k, v) -> json.put(k, v) }
            headersPrefs.edit().putString(id, json.toString()).apply()
        } catch (e: Exception) {
            Log.w("VideoDownloadManager", "Header kaydetme hatası ($id): ${e.message}")
        }
    }

    internal fun getDownloadHeaders(id: String): Map<String, String> {
        downloadHeadersMap[id]?.let { return it }
        val raw = headersPrefs.getString(id, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val parsed = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                parsed[key] = json.optString(key, "")
            }
            if (parsed.isNotEmpty()) {
                downloadHeadersMap[id] = parsed
            }
            parsed
        } catch (e: Exception) {
            Log.w("VideoDownloadManager", "Header okuma hatası ($id): ${e.message}")
            emptyMap()
        }
    }

    private fun removeDownloadHeaders(id: String) {
        downloadHeadersMap.remove(id)
        headersPrefs.edit().remove(id).apply()
    }

    private fun updateSpeedAndEta(id: String, downloadedBytes: Long, totalBytes: Long, nowMs: Long) {
        val (speedBps, etaSec) = speedTracker.update(id, downloadedBytes, totalBytes, nowMs)
        _speedsFlow.update { current ->
            if (current[id] == speedBps) current else current + (id to speedBps)
        }
        _etasFlow.update { current ->
            if (current[id] == etaSec) current else current + (id to etaSec)
        }
    }

    private fun clearSpeedAndEta(id: String) {
        speedTracker.remove(id)
        _speedsFlow.update { current -> if (current.containsKey(id)) current - id else current }
        _etasFlow.update { current -> if (current.containsKey(id)) current - id else current }
    }

    fun startDownload(title: String, url: String, wifiOnly: Boolean = false, cookies: String = "", headers: Map<String, String> = emptyMap(), source: String = "GENERAL", forceDisplayName: Boolean = false, queueOrder: Int? = null): String {
        val id = UUID.randomUUID().toString()
        val extension = ".mp4"
        val mergedHeaders = mergeRequestHeaders(cookies, headers)
        val directory = getTempDirectory()

        scope.launch {
            Log.i("VideoDownloadManager", "[$title] startDownload request received: url=$url, wifiOnly=$wifiOnly, source=$source")
            val rawTitle = if (title.endsWith(".mp4", ignoreCase = true)) title.substringBeforeLast(".mp4") else title
            // Başlık her zaman sanitize EDİLMELİ: aksi halde "/" veya ".." içeren bir anime adı
            // beklenmedik bir dizine yazılabilir (path traversal) veya indirme hiç başlamaz.
            val sanitizedTitle = sanitizeFileName(rawTitle)
            val cleanTitle = sanitizedTitle.ifBlank { "video" }
            val dbTitle = "$cleanTitle$extension"
            // Kondi_Temp içindeki geçici dosya adını download ID ile benzersiz yap
            // Bu sayede aynı anda inen bölümler asla aynı geçici dosyayı paylaşmaz, birbirini kilitlemez veya takılmaz
            val tempFileName = "${id}_${cleanTitle.take(50)}$extension"
            val file = File(directory, tempFileName)

            val duplicate = _downloadsFlow.value.find { it.url == url }
            if (duplicate != null) {
                val duplicateExists = if (duplicate.filePath.startsWith("content://")) {
                    try {
                        context.contentResolver.query(android.net.Uri.parse(duplicate.filePath), null, null, null, null)?.use {
                            it.moveToFirst()
                        } ?: false
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    File(duplicate.filePath).exists()
                }

                if (duplicate.status == DownloadStatus.COMPLETED.name && duplicateExists) {
                    Log.i("VideoDownloadManager", "[$title] Already downloaded duplicate found. Skipping download request.")
                    return@launch
                } else if (duplicate.status != DownloadStatus.COMPLETED.name) {
                    Log.i("VideoDownloadManager", "[$title] Incomplete duplicate found (ID: ${duplicate.id}). Resuming existing download.")
                    if (mergedHeaders.isNotEmpty()) {
                        saveDownloadHeaders(duplicate.id, mergedHeaders)
                    }
                    cancelledDownloads.remove(duplicate.id)
                    resumeDownload(duplicate.id)
                    return@launch
                }
            }

            cancelledDownloads.remove(id)
            if (mergedHeaders.isNotEmpty()) {
                saveDownloadHeaders(id, mergedHeaders)
            }

            if (wifiOnly) {
                wifiOnlyDownloads.add(id)
            }

            if (wifiOnly && !isWifiConnected()) {
                Log.i("VideoDownloadManager", "[$title] Wi-Fi bekleniyor, kuyruğa alındı (ID: $id).")
                val order = queueOrder ?: ((System.currentTimeMillis() / 1000) % Int.MAX_VALUE).toInt()
                val download = Download(
                    id = id,
                    title = dbTitle,
                    url = url,
                    filePath = file.absolutePath,
                    status = DownloadStatus.PENDING.name,
                    progress = 0,
                    totalBytes = 0,
                    downloadedBytes = 0,
                    createdAt = System.currentTimeMillis(),
                    errorMessage = "Wi-Fi bekleniyor",
                    source = source,
                    queueOrder = order
                )
                dao.insertDownload(download)
                return@launch
            }

            Log.i("VideoDownloadManager", "[$title] Queueing new download to database. ID: $id")
            val order = queueOrder ?: ((System.currentTimeMillis() / 1000) % Int.MAX_VALUE).toInt()
            val download = Download(id = id, title = dbTitle, url = url, filePath = file.absolutePath, status = DownloadStatus.PENDING.name, progress = 0, totalBytes = 0, downloadedBytes = 0, createdAt = System.currentTimeMillis(), source = source, queueOrder = order)
            dao.insertDownload(download)
            triggerQueueProcessing()
        }
        return id
    }

    data class BatchDownloadRequest(
        val title: String,
        val url: String,
        val wifiOnly: Boolean = false,
        val cookies: String = "",
        val headers: Map<String, String> = emptyMap(),
        val source: String = "GENERAL",
        val queueOrder: Int? = null
    )

    fun startDownloadsBatch(requests: List<BatchDownloadRequest>): List<String> {
        if (requests.isEmpty()) return emptyList()
        val extension = ".mp4"
        val directory = getTempDirectory()
        val ids = ArrayList<String>(requests.size)
        val downloadsToInsert = ArrayList<Download>(requests.size)

        scope.launch {
            val isWifi = isWifiConnected()
            val baseOrder = ((System.currentTimeMillis() / 1000) % Int.MAX_VALUE).toInt()

            requests.forEachIndexed { index, req ->
                val id = UUID.randomUUID().toString()
                ids.add(id)
                val mergedHeaders = mergeRequestHeaders(req.cookies, req.headers)
                val rawTitle = if (req.title.endsWith(".mp4", ignoreCase = true)) req.title.substringBeforeLast(".mp4") else req.title
                val sanitizedTitle = sanitizeFileName(rawTitle)
                val cleanTitle = sanitizedTitle.ifBlank { "video" }
                val dbTitle = "$cleanTitle$extension"
                val tempFileName = "${id}_${cleanTitle.take(50)}$extension"
                val file = File(directory, tempFileName)

                if (mergedHeaders.isNotEmpty()) {
                    saveDownloadHeaders(id, mergedHeaders)
                }
                if (req.wifiOnly) {
                    wifiOnlyDownloads.add(id)
                }

                val isWaitWifi = req.wifiOnly && !isWifi
                val order = req.queueOrder ?: (baseOrder + index)
                downloadsToInsert.add(
                    Download(
                        id = id,
                        title = dbTitle,
                        url = req.url,
                        filePath = file.absolutePath,
                        status = DownloadStatus.PENDING.name,
                        progress = 0,
                        totalBytes = 0,
                        downloadedBytes = 0,
                        createdAt = System.currentTimeMillis() + index,
                        errorMessage = if (isWaitWifi) "Wi-Fi bekleniyor" else null,
                        source = req.source,
                        queueOrder = order
                    )
                )
            }

            if (downloadsToInsert.isNotEmpty()) {
                dao.insertDownloads(downloadsToInsert)
                Log.i("VideoDownloadManager", "${downloadsToInsert.size} adet indirme toplu olarak Room veritabanına tek işlemde eklendi.")
                triggerQueueProcessing()
            }
        }
        return ids
    }

    private fun needsStreamResolution(url: String): Boolean {
        if (url.startsWith("animecix://resolve") || url.startsWith("film://resolve")) return true
        val resolver = StreamResolverRegistry.findResolver(url)
        return resolver != null && resolver.id != "direct"
    }

    private suspend fun resolveAnimecixUrl(
        title: String,
        url: String,
        passedHeaders: Map<String, String>
    ): CachedResolution {
        Log.d("VideoDownloadManager", "[$title] Resolving Animecix lazy URL: $url")
        val androidUri = android.net.Uri.parse(url)
        val episodeId = androidUri.getQueryParameter("episodeId")?.toIntOrNull()
        val titleId = androidUri.getQueryParameter("animeId")?.toIntOrNull()
        val season = androidUri.getQueryParameter("season")?.toIntOrNull()
        val episodeParam = androidUri.getQueryParameter("episode")?.toIntOrNull()
        val hasValidId = (episodeId != null && episodeId > 0) || (titleId != null && season != null && episodeParam != null && episodeParam > 0)
        if (!hasValidId) {
            return CachedResolution(resolvedUrl = url, headers = passedHeaders)
        }

        var sources: List<com.myanim.kondi.data.animecix.AnimecixSource> = emptyList()
        var resolvedFinalUrl: String? = null
        var resolvedRawUrl: String? = null
        val api = animecixRepository
        var resolveAttempt = 0
        val maxResolveAttempts = 3

        while (resolveAttempt < maxResolveAttempts && resolvedFinalUrl == null) {
            resolveAttempt++
            try {
                Log.d("VideoDownloadManager", "[$title] Resolving attempt $resolveAttempt/$maxResolveAttempts...")
                sources = api.getVideoSources(episodeId ?: 0, titleId, season, episodeParam)
                Log.d("VideoDownloadManager", "[$title] Found ${sources.size} raw sources on attempt $resolveAttempt")
                if (sources.isNotEmpty()) {
                    val prefManager = UserPreferencesManager.getInstance(context)
                    val preferredHost = prefManager.preferredSource

                    val prioritized = sources.sortedByDescending {
                        val u = it.url.lowercase()
                        var score = 0
                        when {
                            u.contains("tau-video") || u.contains("tau") -> score = 4
                            u.contains("sibnet") -> score = 3
                            u.contains(".m3u8") -> score = 2
                            u.contains(".mp4") -> score = 1
                        }
                        if (preferredHost != null && u.contains(preferredHost)) {
                            score = 10
                        }
                        score
                    }

                    for (source in prioritized) {
                        val rawSourceUrl = source.url
                        if (rawSourceUrl.isBlank()) continue
                        try {
                            Log.d("VideoDownloadManager", "[$title] Attempting to resolve source: $rawSourceUrl")
                            val resolved = api.resolveSource(rawSourceUrl)
                            if (resolved != null && resolved.startsWith("http")) {
                                resolvedFinalUrl = resolved
                                resolvedRawUrl = rawSourceUrl
                                Log.i("VideoDownloadManager", "[$title] Successfully resolved source: raw=$rawSourceUrl, final=$resolvedFinalUrl")
                                break
                            }
                        } catch (e: Exception) {
                            Log.w("VideoDownloadManager", "[$title] Failed to resolve source $rawSourceUrl: ${e.message}")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("VideoDownloadManager", "[$title] Error resolving source on attempt $resolveAttempt", e)
            }

            if (resolvedFinalUrl == null && resolveAttempt < maxResolveAttempts) {
                val retryDelay = 1500L * resolveAttempt
                delay(retryDelay)
            }
        }

        if (resolvedFinalUrl == null && sources.isNotEmpty()) {
            val ytdlpSupported = sources.firstOrNull { s ->
                val u = s.url.lowercase()
                u.contains("ok.ru") || u.contains("odnoklassniki") ||
                u.contains("dood") || u.contains("streamtape") ||
                u.contains("voe") || u.contains("uqload")
            }
            if (ytdlpSupported != null) {
                resolvedFinalUrl = ytdlpSupported.url
                resolvedRawUrl = ytdlpSupported.url
                Log.i("VideoDownloadManager", "[$title] Doğrudan akış çözümlenemedi, yt-dlp yedek kaynağı kullanılıyor: $resolvedFinalUrl")
            }
        }

        if (resolvedFinalUrl != null) {
            val mutableHeaders = passedHeaders.toMutableMap()
            if (resolvedRawUrl?.contains("sibnet") == true) {
                mutableHeaders["Referer"] = "https://video.sibnet.ru/"
            } else {
                mutableHeaders["Referer"] = "https://animecix.net"
            }
            Log.i("VideoDownloadManager", "[$title] Final resolved URL for download: $resolvedFinalUrl")
            return CachedResolution(resolvedUrl = resolvedFinalUrl, headers = mutableHeaders)
        } else {
            if (sources.isEmpty()) {
                throw java.lang.Exception("Bölüm kaynağı bulunamadı!")
            } else {
                throw java.lang.Exception("Bölüm için hiçbir kaynak çözülemedi! ($maxResolveAttempts deneme başarısız)")
            }
        }
    }

    private suspend fun resolveFreshStream(
        title: String,
        url: String,
        passedHeaders: Map<String, String>
    ): CachedResolution {
        return when {
            url.startsWith("animecix://resolve") -> {
                resolveAnimecixUrl(title, url, passedHeaders)
            }
            url.startsWith("film://resolve") -> {
                Log.d("VideoDownloadManager", "[$title] Resolving Film lazy URL: $url")
                val (resolvedUrl, extraHeaders) = resolveFilmUrl(url, passedHeaders["X-Audio-Preference"])
                val mutableHeaders = passedHeaders.toMutableMap()
                mutableHeaders.putAll(extraHeaders)
                Log.i("VideoDownloadManager", "[$title] Final resolved Film URL for download: $resolvedUrl")
                CachedResolution(resolvedUrl = resolvedUrl, headers = mutableHeaders)
            }
            else -> {
                val resolver = StreamResolverRegistry.findResolver(url)
                if (resolver != null && resolver.id != "direct") {
                    val prefManager = UserPreferencesManager.getInstance(context)
                    val resolved = resolver.resolve(
                        url,
                        ResolveContext(
                            preferredHost = prefManager.preferredSource,
                            quality = passedHeaders["X-Download-Format"]
                        )
                    )
                    val mutableHeaders = passedHeaders.toMutableMap()
                    mutableHeaders.putAll(resolved.headers)
                    CachedResolution(
                        resolvedUrl = resolved.streamUrl,
                        headers = mutableHeaders,
                        kindHint = resolved.kind
                    )
                } else {
                    CachedResolution(resolvedUrl = url, headers = passedHeaders)
                }
            }
        }
    }

    private suspend fun acquireResolvedStream(
        title: String,
        url: String,
        passedHeaders: Map<String, String>,
        forceRefresh: Boolean
    ): CachedResolution {
        val cached = resolvedStreamCache.remove(url)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.cachedAtMs < RESOLUTION_CACHE_TTL_MS) {
            val merged = passedHeaders.toMutableMap()
            merged.putAll(cached.headers)
            Log.i("VideoDownloadManager", "[$title] Ön-çözümlenmiş önbellek kullanılıyor: ${cached.resolvedUrl}")
            return cached.copy(headers = merged)
        }
        return resolveSemaphore.withPermit {
            resolveFreshStream(title, url, passedHeaders)
        }
    }

    private fun selectStrategy(realUrl: String, kindHint: StreamKind? = null): DownloadStrategy {
        val lower = realUrl.lowercase()
        return when {
            lower.contains(".m3u8") || kindHint == StreamKind.HLS ->
                HlsDownloadStrategy(context, client)
            lower.contains("youtube.com") || lower.contains("youtu.be") ->
                YtDlpDownloadStrategy(ytDlpDownloader)
            lower.startsWith("http") && (
                lower.contains(".mp4") ||
                lower.contains("video.sibnet.ru") ||
                lower.contains("storage") ||
                lower.contains("googlevideo") ||
                lower.contains("googleusercontent")
            ) -> DirectDownloadStrategy(context, client)
            kindHint == StreamKind.YTDLP ||
            lower.contains(".mpd") ||
            lower.contains("uqload") ||
            lower.contains("dood") ||
            lower.contains("ok.ru") ||
            lower.contains("odnoklassniki") ||
            lower.contains("streamtape") ||
            lower.contains("voe") -> YtDlpDownloadStrategy(ytDlpDownloader)
            else -> DirectDownloadStrategy(context, client)
        }
    }

    private fun prefetchNextPendingDownload() {
        scope.launch(Dispatchers.IO) {
            try {
                val isWifi = isWifiConnected()
                val nextPendings = dao.getDownloadsByStatusSync(DownloadStatus.PENDING.name)
                    .filter { d ->
                        pausedDownloads[d.id] != true &&
                            !downloadJobs.containsKey(d.id) &&
                            !cancelledDownloads.contains(d.id) &&
                            (isWifi || (!wifiOnlyDownloads.contains(d.id) &&
                                d.errorMessage != "Wi-Fi bekleniyor" &&
                                d.errorMessage != "WiFi gerekli"))
                    }
                    .sortedBy { it.queueOrder }
                    .take(3)

                for (nextPending in nextPendings) {
                    if (!needsStreamResolution(nextPending.url)) continue

                    val cached = resolvedStreamCache[nextPending.url]
                    if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < RESOLUTION_CACHE_TTL_MS) {
                        continue
                    }

                    if (!preResolvingUrls.add(nextPending.url)) continue
                    try {
                        Log.d("VideoDownloadManager", "[${nextPending.title}] Kuyruktaki öğe ön-çözümleniyor...")
                        val resolved = resolveFreshStream(
                            title = nextPending.title,
                            url = nextPending.url,
                            passedHeaders = getDownloadHeaders(nextPending.id)
                        )
                        resolvedStreamCache[nextPending.url] = resolved
                        Log.i("VideoDownloadManager", "[${nextPending.title}] Ön-çözümleme tamamlandı.")
                    } catch (e: Exception) {
                        Log.d("VideoDownloadManager", "[${nextPending.title}] Ön-çözümleme atlandı: ${e.message}")
                    } finally {
                        preResolvingUrls.remove(nextPending.url)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d("VideoDownloadManager", "Kuyruk ön-çözümleme atlandı: ${e.message}")
            }
        }
    }

    private suspend fun executeDownload(id: String, title: String, url: String, file: File, passedHeaders: Map<String, String>) = withContext(Dispatchers.IO) {
        Log.i("VideoDownloadManager", "[$title] executeDownload task started. ID=$id, File=${file.absolutePath}, URL=$url")
        try {
            if (cancelledDownloads.contains(id) || pausedDownloads[id] == true) {
                return@withContext
            }

            updateDownloadInDb(id) {
                if (it.totalBytes > 0L) {
                    knownTotalBytesMap[id] = it.totalBytes
                }
                it.copy(status = DownloadStatus.DOWNLOADING.name, errorMessage = null)
            }
            val startTime = System.currentTimeMillis()

            var resolved = acquireResolvedStream(title, url, passedHeaders, forceRefresh = false)
            var strategy = selectStrategy(resolved.resolvedUrl, resolved.kindHint)
            Log.i("VideoDownloadManager", "[$title] Selected strategy: ${strategy.javaClass.simpleName}")
            var headers = getHeadersForUrl(resolved.resolvedUrl).toMutableMap().apply { putAll(resolved.headers) }

            var lastUpdateTime = 0L
            val onProgressCallback: (Int, Long, Long) -> Unit = { progress, downloaded, total ->
                if (strategy !is YtDlpDownloadStrategy && pausedDownloads[id] == true) {
                    Log.i("VideoDownloadManager", "[$title] Download paused by user.")
                    throw PausedException()
                }
                if (cancelledDownloads.contains(id)) {
                    throw CancellationException("Download cancelled by user")
                }

                val cachedTotal = knownTotalBytesMap[id] ?: 0L
                val finalTotal = when {
                    total > 0L -> {
                        knownTotalBytesMap[id] = total
                        total
                    }
                    cachedTotal > 0L -> cachedTotal
                    else -> total
                }
                val finalProgress = if (finalTotal > 0L) {
                    ((downloaded * 100) / finalTotal).toInt().coerceIn(0, 100)
                } else {
                    progress.coerceIn(0, 100)
                }

                activeProgressMap[id] = finalProgress
                if (finalProgress >= 50 && triggeredPreResolveSet.add(id)) {
                    prefetchNextPendingDownload()
                }
                if (finalProgress >= 80 && triggeredPrefetchSet.add(id)) {
                    Log.i("VideoDownloadManager", "[$title] Progress reached $finalProgress%. Pre-triggering next queued download...")
                    triggerQueueProcessing()
                }

                val currentTime = System.currentTimeMillis()
                if (currentTime - lastUpdateTime >= 500L || finalProgress >= 100) {
                    lastUpdateTime = currentTime
                    updateSpeedAndEta(id, downloaded, finalTotal, currentTime)
                    scope.launch(Dispatchers.IO) {
                        if (pausedDownloads[id] == true || cancelledDownloads.contains(id)) return@launch
                        dao.updateDownloadProgress(id, DownloadStatus.DOWNLOADING.name, finalProgress, downloaded, finalTotal, currentTime)
                        notificationManager.showProgressNotification(id, title, finalProgress, finalTotal, downloaded, startTime)
                    }
                }
            }

            var success = try {
                strategy.download(id, title, resolved.resolvedUrl, file, headers, onProgressCallback)
            } catch (e: ExpiredUrlException) {
                if (needsStreamResolution(url)) {
                    Log.w("VideoDownloadManager", "[$title] İndirme bağlantısı süresi doldu (HTTP ${e.code}). Yeniden çözümlenip devam ediliyor...")
                    resolved = acquireResolvedStream(title, url, passedHeaders, forceRefresh = true)
                    strategy = selectStrategy(resolved.resolvedUrl, resolved.kindHint)
                    headers = getHeadersForUrl(resolved.resolvedUrl).toMutableMap().apply { putAll(resolved.headers) }
                    Log.i("VideoDownloadManager", "[$title] Yeniden seçilen strateji: ${strategy.javaClass.simpleName}")
                    strategy.download(id, title, resolved.resolvedUrl, file, headers, onProgressCallback)
                } else {
                    throw e
                }
            }

            if (success) {
                val finalSize = file.length()
                Log.i("VideoDownloadManager", "[$title] Download completed successfully. Size: $finalSize bytes.")
                val currentDownload = dao.getDownloadById(id)
                val migratedPath = if (currentDownload != null) {
                    moveToPublicDownloadsSync(currentDownload.copy(filePath = file.absolutePath))
                } else null
                val finalPath = migratedPath ?: file.absolutePath

                updateDownloadInDb(id) {
                    it.copy(
                        filePath = finalPath,
                        status = DownloadStatus.COMPLETED.name,
                        progress = 100,
                        totalBytes = finalSize,
                        downloadedBytes = finalSize,
                        errorMessage = null
                    )
                }
                removeDownloadHeaders(id)
                clearSpeedAndEta(id)
                notificationManager.showCompletedNotification(id, title, finalPath, finalSize)
            } else {
                if (pausedDownloads[id] == true) {
                    Log.i("VideoDownloadManager", "[$title] Download is paused in DB.")
                    clearSpeedAndEta(id)
                    val currentDownload = dao.getDownloadById(id)
                    updateDownloadInDb(id) { it.copy(status = DownloadStatus.PAUSED.name, progress = currentDownload?.progress ?: 0, downloadedBytes = currentDownload?.downloadedBytes ?: 0, totalBytes = currentDownload?.totalBytes ?: 0, errorMessage = null) }
                } else if (cancelledDownloads.contains(id)) {
                    clearSpeedAndEta(id)
                    updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = "İptal edildi") }
                    notificationManager.cancelNotification(id)
                } else {
                    Log.e("VideoDownloadManager", "[$title] Download failed (Strategy returned false).")
                    clearSpeedAndEta(id)
                    updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = "İndirme başarısız oldu (Strateji hatası)") }
                    notificationManager.showFailedNotification(id, title, "İndirme başarısız oldu")
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                clearSpeedAndEta(id)
                if (cancelledDownloads.contains(id)) {
                    Log.i("VideoDownloadManager", "[$title] Download cancelled by user.")
                    updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = "İptal edildi") }
                    notificationManager.cancelNotification(id)
                } else {
                    Log.i("VideoDownloadManager", "[$title] Download cancelled/paused (coroutine cancellation).")
                    val currentDownload = dao.getDownloadById(id)
                    if (currentDownload != null && (pausedDownloads[id] == true || currentDownload.status == DownloadStatus.DOWNLOADING.name)) {
                        updateDownloadInDb(id) {
                            it.copy(
                                status = DownloadStatus.PAUSED.name,
                                progress = currentDownload.progress,
                                downloadedBytes = currentDownload.downloadedBytes,
                                totalBytes = currentDownload.totalBytes,
                                errorMessage = null
                            )
                        }
                    }
                }
            }
            throw e // Must rethrow CancellationException for structured concurrency
        } catch (e: Exception) {
            val isPaused = pausedDownloads[id] == true || e is PausedException || e.message == "PAUSED"
            clearSpeedAndEta(id)
            if (cancelledDownloads.contains(id)) {
                updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = "İptal edildi") }
                notificationManager.cancelNotification(id)
            } else if (!isPaused) {
                Log.e("VideoDownloadManager", "[$title] Execution exception occurred: ${e.message}", e)
                updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = e.message ?: "Bilinmeyen hata") }
                notificationManager.showFailedNotification(id, title, e.message ?: "Bilinmeyen hata")
            } else {
                Log.i("VideoDownloadManager", "[$title] Download successfully paused.")
                val currentDownload = dao.getDownloadById(id)
                updateDownloadInDb(id) { it.copy(status = DownloadStatus.PAUSED.name, progress = currentDownload?.progress ?: 0, downloadedBytes = currentDownload?.downloadedBytes ?: 0, totalBytes = currentDownload?.totalBytes ?: 0, errorMessage = null) }
            }
        } finally {
            downloadJobs.remove(id)
            activeProgressMap.remove(id)
            knownTotalBytesMap.remove(id)
            triggeredPrefetchSet.remove(id)
            triggeredPreResolveSet.remove(id)
            clearSpeedAndEta(id)
            updateServiceState()
            triggerQueueProcessing()
        }
    }

    private fun getHeadersForUrl(url: String): Map<String, String> {
        return getHeadersForUrlInternal(url)
    }

    private suspend fun updateDownloadInDb(id: String, update: (Download) -> Download) {
        val download = dao.getDownloadById(id)
        if (download != null) dao.updateDownload(update(download))
    }

    private suspend fun moveToPublicDownloadsSync(download: Download): String? = withContext(Dispatchers.IO) {
        moveToPublicDownloadsBlocking(download)
    }

    fun moveToPublicDownloads(download: Download): Boolean {
        val migratedPath = moveToPublicDownloadsBlocking(download) ?: return false
        scope.launch(Dispatchers.IO) {
            updateDownloadInDb(download.id) { it.copy(filePath = migratedPath) }
        }
        return true
    }

    private fun moveToPublicDownloadsBlocking(download: Download): String? {
        Log.i("VideoDownloadManager", "[${download.title}] Starting migration to public Downloads folder.")
        var createdPendingUri: android.net.Uri? = null
        try {
            val src = File(download.filePath)
            if (!src.exists()) {
                Log.e("VideoDownloadManager", "[${download.title}] Migration failed: Source temp file does not exist at ${download.filePath}")
                return null
            }

            val rawTitle = download.title.trim()
            val titleWithoutExt = if (rawTitle.endsWith(".mp4", ignoreCase = true)) rawTitle.substringBeforeLast(".mp4") else rawTitle
            var displayName = "$titleWithoutExt.mp4"
            val mimeType = "video/mp4"

            // Clean up double extensions or sanitized extension anomalies (e.g., _mp4.mp4 -> .mp4)
            if (displayName.endsWith("_mp4.mp4", ignoreCase = true)) {
                displayName = displayName.substringBeforeLast("_mp4.mp4") + ".mp4"
            } else if (displayName.endsWith(".mp4.mp4", ignoreCase = true)) {
                displayName = displayName.substringBeforeLast(".mp4.mp4") + ".mp4"
            }

            // Extract AnimeName and Season using relaxed regex
            val regex = Regex("(.*)_s(\\d+)_e(\\d+).*")
            val matchResult = regex.matchEntire(displayName) ?: regex.matchEntire(src.name)
            val subPath = if (matchResult != null) {
                val animeName = matchResult.groupValues[1]
                    .replace("_mp4", "")
                    .replace(".mp4", "")
                    .trim('_', ' ')
                "Kondi/$animeName"
            } else {
                "Kondi/Diger"
            }
            val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + subPath
            Log.d("VideoDownloadManager", "[$displayName] Migration destination relative path: $relativePath")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = context.contentResolver.insert(collection, values) ?: return null
                createdPendingUri = uri
                val output = context.contentResolver.openOutputStream(uri)
                if (output == null) {
                    Log.e("VideoDownloadManager", "[${download.title}] Migration failed: Could not open output stream for MediaStore URI")
                    try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                    return null
                }
                output.use { out ->
                    src.inputStream().use { it.copyTo(out, bufferSize = 262144) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                createdPendingUri = null
                try { src.delete() } catch (_: Exception) {}
                Log.i("VideoDownloadManager", "[$displayName] Successfully migrated to public folder via MediaStore. Uri: $uri")
                return uri.toString()
            } else {
                val destDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subPath)
                destDir.mkdirs()
                val dest = File(destDir, displayName)
                src.copyTo(dest, overwrite = true, bufferSize = 262144)
                try { src.delete() } catch (_: Exception) {}
                Log.i("VideoDownloadManager", "[$displayName] Successfully migrated to legacy public path: ${dest.absolutePath}")
                return dest.absolutePath
            }
        } catch (e: Exception) {
            createdPendingUri?.let { orphanUri ->
                try { context.contentResolver.delete(orphanUri, null, null) } catch (_: Exception) {}
            }
            Log.e("VideoDownloadManager", "[${download.title}] Error migrating to public folder: ${e.message}", e)
            return null
        }
    }
 
    override fun clearAllCompleted() {
        scope.launch {
            val completed = withContext(Dispatchers.IO) {
                dao.getAllDownloads().firstOrNull()?.let { all ->
                    all.filter { it.status == DownloadStatus.COMPLETED.name }
                } ?: emptyList()
            }
            for (download in completed) {
                deleteDownload(download.id)
            }
        }
    }

    private fun isStrayDownloadTempFile(fileName: String): Boolean {
        return fileName.contains(".chunk") ||
            fileName.endsWith(".part") ||
            fileName.endsWith(".kmeta") ||
            fileName.endsWith(".kmeta.tmp") ||
            fileName.endsWith(".merging") ||
            fileName.endsWith(".hlsmeta") ||
            fileName.endsWith(".hlsmeta.tmp") ||
            fileName.contains("_seg_")
    }

    private fun isTempFileOwnedByActive(candidateName: String, activeFiles: List<File>): Boolean {
        return activeFiles.any { active ->
            candidateName.startsWith(active.name) ||
                candidateName.startsWith("${active.nameWithoutExtension}_seg_")
        }
    }

    private fun deleteTempArtifactsForFile(file: File) {
        try {
            file.delete()
            val parent = file.parentFile ?: return
            if (!parent.exists()) return
            val baseName = file.name
            val baseWithoutExt = file.nameWithoutExtension
            parent.listFiles()?.forEach { f ->
                val name = f.name
                val matches = name == "$baseName.part" ||
                    name == "$baseName.kmeta" ||
                    name == "$baseName.kmeta.tmp" ||
                    name == "$baseName.merging" ||
                    name == "$baseName.hlsmeta" ||
                    name == "$baseName.hlsmeta.tmp" ||
                    name.startsWith("$baseName.chunk") ||
                    name.startsWith("${baseWithoutExt}_seg_") ||
                    name.startsWith("${baseName}_seg_")
                if (matches) {
                    val deleted = f.delete()
                    Log.d("VideoDownloadManager", "Deleted temp artifact: ${f.name} (result=$deleted)")
                }
            }
        } catch (e: Exception) {
            Log.e("VideoDownloadManager", "Error deleting temp artifacts for ${file.name}", e)
        }
    }

    override fun pauseDownload(id: String) {
        Log.i("VideoDownloadManager", "pauseDownload requested for ID: $id")
        pausedDownloads[id] = true
        clearSpeedAndEta(id)
        downloadJobs[id]?.cancel()
        try {
            com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(id)
            Log.d("VideoDownloadManager", "YoutubeDL process destroyed for ID: $id")
        } catch (e: Exception) {}
        scope.launch {
            val download = dao.getDownloadById(id) ?: return@launch
            dao.updateDownloadProgress(id, DownloadStatus.PAUSED.name, download.progress, download.downloadedBytes, download.totalBytes, System.currentTimeMillis())
            notificationManager.showPausedNotification(id, download.title, download.downloadedBytes, download.totalBytes)
            Log.i("VideoDownloadManager", "[${download.title}] Download successfully set to PAUSED state in database.")
            triggerQueueProcessing()
        }
    }

    override fun resumeDownload(id: String) {
        Log.i("VideoDownloadManager", "resumeDownload requested for ID: $id")
        cancelledDownloads.remove(id)
        pausedDownloads.remove(id)
        wifiOnlyDownloads.remove(id)
        scope.launch {
            updateDownloadInDb(id) { it.copy(status = DownloadStatus.PENDING.name, errorMessage = null) }
            Log.i("VideoDownloadManager", "Download ID: $id status set to PENDING. Triggering queue processing.")
            triggerQueueProcessing()
        }
    }

    override fun cancelDownload(id: String) {
        Log.i("VideoDownloadManager", "cancelDownload requested for ID: $id")
        cancelledDownloads.add(id)
        pausedDownloads.remove(id)
        clearSpeedAndEta(id)
        removeDownloadHeaders(id)
        knownTotalBytesMap.remove(id)
        downloadJobs[id]?.cancel()
        downloadJobs.remove(id)
        try {
            com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(id)
            Log.d("VideoDownloadManager", "YoutubeDL process destroyed for ID: $id")
        } catch (e: Exception) {}
        scope.launch {
            val download = dao.getDownloadById(id)
            val title = download?.title ?: "Unknown"
            updateDownloadInDb(id) { it.copy(status = DownloadStatus.FAILED.name, errorMessage = "İptal edildi") }
            notificationManager.cancelNotification(id)
            Log.i("VideoDownloadManager", "[$title] Download successfully cancelled and set to FAILED (Cancelled) state.")
            triggerQueueProcessing()
        }
    }

    override fun deleteDownload(id: String) {
        Log.i("VideoDownloadManager", "deleteDownload requested for ID: $id")
        cancelledDownloads.add(id)
        pausedDownloads.remove(id)
        clearSpeedAndEta(id)
        removeDownloadHeaders(id)
        knownTotalBytesMap.remove(id)
        downloadJobs[id]?.cancel()
        downloadJobs.remove(id)
        try {
            com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(id)
        } catch (e: Exception) {}
        scope.launch {
            val download = dao.getDownloadById(id)
            if (download != null) {
                if (!download.filePath.startsWith("content://")) {
                    val file = File(download.filePath)
                    deleteTempArtifactsForFile(file)
                }
                dao.deleteDownload(download)
                notificationManager.cancelNotification(id)
                Log.i("VideoDownloadManager", "[${download.title}] Download successfully purged from database and memory.")
                triggerQueueProcessing()
            } else {
                Log.w("VideoDownloadManager", "deleteDownload failed: Download ID $id not found in DB.")
            }
        }
    }

    override fun cleanupDeletedFiles() {
        Log.i("VideoDownloadManager", "cleanupDeletedFiles task started.")
        scope.launch {
            val allDownloads = withContext(Dispatchers.IO) { _downloadsFlow.value.ifEmpty { dao.getAllDownloads().firstOrNull() ?: emptyList() } }
            val completed = allDownloads.filter { it.status == DownloadStatus.COMPLETED.name }
            var deletedCount = 0
            var healedCount = 0
            for (download in completed) {
                val exists = if (download.filePath.startsWith("content://")) {
                    try {
                        context.contentResolver.query(android.net.Uri.parse(download.filePath), null, null, null, null)?.use { cursor ->
                            cursor.moveToFirst()
                        } ?: false
                    } catch (e: Exception) { false }
                } else {
                    File(download.filePath).exists()
                }

                if (!exists) {
                    val healedPath = findInKondiPublicFolder(download)
                    if (healedPath != null) {
                        Log.i("VideoDownloadManager", "[${download.title}] Auto-healed missing file path to: $healedPath")
                        withContext(Dispatchers.IO) {
                            dao.updateDownload(download.copy(filePath = healedPath))
                        }
                        healedCount++
                    } else {
                        Log.i("VideoDownloadManager", "[${download.title}] Completed file no longer exists at ${download.filePath}. Cleaning up database record.")
                        withContext(Dispatchers.IO) {
                            dao.deleteDownload(download)
                        }
                        deletedCount++
                    }
                }
            }

            // Kondi_Temp klasöründeki sahipsiz geçici dosyaları temizle;
            // aktif, bekleyen VEYA duraklatılmış indirmelerin (.part/.kmeta/.merging/.hlsmeta/_seg_/.chunk) dosyalarına dokunma!
            var chunkDeletedCount = 0
            try {
                val directory = getTempDirectory()
                if (directory.exists()) {
                    val activeFiles = allDownloads
                        .filter {
                            it.status == DownloadStatus.DOWNLOADING.name ||
                                it.status == DownloadStatus.PENDING.name ||
                                it.status == DownloadStatus.PAUSED.name
                        }
                        .filter { !it.filePath.startsWith("content://") }
                        .map { File(it.filePath) }

                    directory.listFiles()?.forEach { file ->
                        if (isStrayDownloadTempFile(file.name)) {
                            val isActive = isTempFileOwnedByActive(file.name, activeFiles)
                            if (!isActive) {
                                if (file.delete()) {
                                    chunkDeletedCount++
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("VideoDownloadManager", "Error cleaning up stray temp files", e)
            }
            Log.i("VideoDownloadManager", "cleanupDeletedFiles completed. Healed: $healedCount, Purged: $deletedCount missing records, $chunkDeletedCount stray temp files.")
        }
    }

    override fun scanExistingDownloads() {
        Log.i("VideoDownloadManager", "scanExistingDownloads started.")
        scope.launch(Dispatchers.IO) {
            try {
                val kondiDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Kondi")
                if (!kondiDir.exists()) return@launch

                val allDownloads = dao.getAllDownloadsSync()
                var importedCount = 0
                var healedCount = 0

                val mediaExts = setOf("mp4", "mkv", "ts", "webm", "avi", "mp3", "m4a", "flac")
                kondiDir.walkTopDown().filter { it.isFile && it.length() > 0 && it.extension.lowercase() in mediaExts }.forEach { file ->
                    val matching = allDownloads.find { d ->
                        d.filePath == file.absolutePath || 
                        (!d.filePath.startsWith("content://") && File(d.filePath).name.equals(file.name, ignoreCase = true))
                    }
                    if (matching != null) {
                        if (matching.filePath != file.absolutePath) {
                            dao.updateDownload(
                                matching.copy(
                                    filePath = file.absolutePath,
                                    status = DownloadStatus.COMPLETED.name,
                                    totalBytes = file.length(),
                                    downloadedBytes = file.length()
                                )
                            )
                            healedCount++
                        }
                    } else {
                        // Auto-import unindexed completed download
                        val newDownload = Download(
                            id = java.util.UUID.randomUUID().toString(),
                            title = file.nameWithoutExtension,
                            url = file.toURI().toString(),
                            filePath = file.absolutePath,
                            status = DownloadStatus.COMPLETED.name,
                            progress = 100,
                            totalBytes = file.length(),
                            downloadedBytes = file.length(),
                            createdAt = file.lastModified(),
                            updatedAt = file.lastModified(),
                            source = "LOCAL"
                        )
                        dao.insertDownload(newDownload)
                        importedCount++
                    }
                }
                Log.i("VideoDownloadManager", "scanExistingDownloads complete. Healed: $healedCount, Imported: $importedCount")
            } catch (e: Exception) {
                Log.e("VideoDownloadManager", "Error in scanExistingDownloads", e)
            }
        }
    }

    private fun findInKondiPublicFolder(download: Download): String? {
        return try {
            val fileName = if (download.filePath.startsWith("content://")) {
                val cleanTitle = download.title.replace("/", "_").trim()
                if (cleanTitle.endsWith(".mp4") || cleanTitle.endsWith(".mkv") || cleanTitle.endsWith(".mp3") || cleanTitle.endsWith(".m4a")) cleanTitle else "$cleanTitle.mp4"
            } else {
                File(download.filePath).name
            }
            val kondiDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Kondi")
            if (kondiDir.exists()) {
                val found = kondiDir.walkTopDown().firstOrNull { 
                    it.isFile && it.length() > 0 && 
                    (it.name.equals(fileName, ignoreCase = true) || 
                     it.name.startsWith(fileName.substringBeforeLast(".")) || 
                     (download.title.isNotBlank() && it.nameWithoutExtension.contains(download.title.substringBefore(" - ").trim(), ignoreCase = true)))
                }
                found?.absolutePath
            } else null
        } catch (_: Exception) {
            null
        }
    }

    override fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun isCellularConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun getFileSize(url: String, headers: Map<String, String> = emptyMap()): Long = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).head()
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.headers["Content-Length"]?.toLongOrNull() ?: -1L
                } else -1L
            }
        } catch (e: Exception) {
            -1L
        }
    }
    
    override fun retryDownload(id: String) {
        cancelledDownloads.remove(id)
        pausedDownloads.remove(id)
        scope.launch {
            val download = dao.getDownloadById(id)
            val updatedFilePath = if (download != null && (download.filePath.startsWith("content://") || !download.filePath.startsWith("/"))) {
                val sanitized = sanitizeFileName(download.title.removeSuffix(".mp4")).ifBlank { "video" }
                File(getTempDirectory(), "${download.id}_${sanitized.take(50)}.mp4").absolutePath
            } else null

            updateDownloadInDb(id) { 
                var updated = it.copy(status = DownloadStatus.PENDING.name, errorMessage = null)
                if (updatedFilePath != null) {
                    updated = updated.copy(filePath = updatedFilePath)
                }
                updated
            }
            triggerQueueProcessing()
        }
    }

    fun updateQueueOrder(id: String, newOrder: Int) {
        scope.launch {
            updateDownloadInDb(id) { it.copy(queueOrder = newOrder) }
            triggerQueueProcessing()
        }
    }

    override fun prioritizeDownload(id: String) {
        scope.launch(Dispatchers.IO) {
            val allDownloads = _downloadsFlow.value.ifEmpty { dao.getAllDownloadsSync() }
            val pending = allDownloads.filter { it.status == DownloadStatus.PENDING.name }
            val target = allDownloads.find { it.id == id } ?: return@launch
            val minOrder = (pending.minOfOrNull { it.queueOrder } ?: target.queueOrder) - 1
            dao.updateDownloadQueueOrder(id, minOrder)
            triggerQueueProcessing()
        }
    }

    override fun pauseAllDownloads() {
        scope.launch {
            val allDownloads = _downloadsFlow.value.ifEmpty { dao.getAllDownloads().firstOrNull() ?: emptyList() }
            val activeOrPending = allDownloads.filter {
                it.status == DownloadStatus.DOWNLOADING.name || it.status == DownloadStatus.PENDING.name
            }
            for (download in activeOrPending) {
                pausedDownloads[download.id] = true
                clearSpeedAndEta(download.id)
                downloadJobs[download.id]?.cancel()
                try {
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(download.id)
                } catch (e: Exception) {}
                dao.updateDownloadProgress(
                    download.id,
                    DownloadStatus.PAUSED.name,
                    download.progress,
                    download.downloadedBytes,
                    download.totalBytes,
                    System.currentTimeMillis()
                )
                notificationManager.cancelNotification(download.id)
            }
            updateServiceState()
        }
    }

    override fun resumeAllDownloads() {
        scope.launch {
            val allDownloads = _downloadsFlow.value.ifEmpty { dao.getAllDownloads().firstOrNull() ?: emptyList() }
            val pausableOrFailed = allDownloads.filter {
                it.status == DownloadStatus.PAUSED.name ||
                it.status == DownloadStatus.FAILED.name ||
                it.errorMessage == "Wi-Fi bekleniyor" ||
                it.errorMessage == "WiFi gerekli"
            }
            for (download in pausableOrFailed) {
                cancelledDownloads.remove(download.id)
                pausedDownloads.remove(download.id)
                wifiOnlyDownloads.remove(download.id)
                dao.updateDownload(download.copy(status = DownloadStatus.PENDING.name, errorMessage = null))
            }
            triggerQueueProcessing()
        }
    }

    override fun clearQueue() {
        Log.i("VideoDownloadManager", "clearQueue requested: purging all active, pending, paused, and failed downloads.")
        scope.launch(Dispatchers.IO) {
            val allDownloads = _downloadsFlow.value.ifEmpty { dao.getAllDownloadsSync() }
            val queueItems = allDownloads.filter { it.status != DownloadStatus.COMPLETED.name }

            for (download in queueItems) {
                val id = download.id
                cancelledDownloads.add(id)
                clearSpeedAndEta(id)
                removeDownloadHeaders(id)
                knownTotalBytesMap.remove(id)
                downloadJobs[id]?.cancel()
                downloadJobs.remove(id)
                pausedDownloads.remove(id)

                try {
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(id)
                } catch (e: Exception) {}

                if (!download.filePath.startsWith("content://")) {
                    deleteTempArtifactsForFile(File(download.filePath))
                }

                try {
                    notificationManager.cancelNotification(id)
                } catch (e: Exception) {}

                dao.deleteDownload(download)
                Log.i("VideoDownloadManager", "[${download.title}] Removed from queue and database.")
            }

            updateServiceState()
            Log.i("VideoDownloadManager", "clearQueue completed. Removed ${queueItems.size} items from queue.")
        }
    }

    private suspend fun resolveFilmUrl(lazyUrl: String, langOverride: String? = null): Pair<String, Map<String, String>> = withContext(Dispatchers.IO) {
        val androidUri = android.net.Uri.parse(lazyUrl)
        val targetUrl = androidUri.getQueryParameter("url") ?: lazyUrl
        val referer = androidUri.getQueryParameter("referer") ?: "https://www.hdfilmcehennemi.nl/"
        val lang = (androidUri.getQueryParameter("lang") ?: langOverride)?.lowercase()

        val config = com.myanim.kondi.data.provider.ProviderScraper.CONFIGS.values.find {
            targetUrl.contains(it.id, ignoreCase = true) || targetUrl.contains(it.name, ignoreCase = true) ||
            (it.mainUrl.isNotBlank() && targetUrl.contains(it.mainUrl.replace("https://", "").replace("http://", "").split("/")[0], ignoreCase = true))
        } ?: com.myanim.kondi.data.provider.ProviderScraper.CONFIGS["HDFilmCehennemi"]

        var finalStreamUrl: String? = null
        val headers = mutableMapOf("Referer" to referer)

        if (config != null) {
            val scraper = com.myanim.kondi.data.provider.ProviderScraper(config)
            val epSources = scraper.getEpisodeSources(targetUrl)
            val preferred = when (lang) {
                "dublaj" -> epSources.find { it.quality.equals("Dublaj", ignoreCase = true) || it.name.contains("dublaj", ignoreCase = true) }
                "altyazi", "altyazılı" -> epSources.find { it.quality.equals("Altyazılı", ignoreCase = true) || it.name.contains("altyaz", ignoreCase = true) }
                "dual" -> epSources.find { it.quality.equals("DUAL", ignoreCase = true) || (it.name.contains("dublaj", ignoreCase = true) && it.name.contains("altyaz", ignoreCase = true)) }
                else -> null
            } ?: epSources.firstOrNull()

            var candidate = preferred?.url ?: targetUrl
            if (candidate.contains("/video/") && (candidate.contains("hdfilmcehennemi") || candidate.contains("hdfilm"))) {
                candidate = com.myanim.kondi.data.film.HDFilmCehennemiScraper.resolveVideoEndpoint(candidate)
            }

            if (candidate.contains(".m3u8") || candidate.contains(".mp4")) {
                finalStreamUrl = candidate
            } else {
                Log.d("VideoDownloadManager", "Sniffing stream from: $candidate")
                val sniffResult = com.myanim.kondi.util.WebStreamSniffer.sniff(context, candidate, referer)
                if (sniffResult != null && sniffResult.url.isNotBlank()) {
                    finalStreamUrl = sniffResult.url
                    headers.putAll(sniffResult.headers)
                } else {
                    finalStreamUrl = candidate
                }
            }
        }

        if (finalStreamUrl != null && (finalStreamUrl.startsWith("http://") || finalStreamUrl.startsWith("https://"))) {
            Pair(finalStreamUrl, headers)
        } else {
            throw java.lang.Exception("Film/Dizi video akışı çözümlenemedi: $targetUrl")
        }
    }

    override fun moveQueueItemUp(targetId: String) {
        scope.launch(Dispatchers.IO) {
            val allDownloads = _downloadsFlow.value
            val pending = allDownloads.filter { it.status == DownloadStatus.PENDING.name }.sortedBy { it.queueOrder }
            val target = pending.find { it.id == targetId } ?: return@launch
            val index = pending.indexOf(target)
            if (index > 0) {
                val prev = pending[index - 1]
                val targetOrder = target.queueOrder
                val prevOrder = prev.queueOrder
                
                dao.updateDownload(target.copy(queueOrder = prevOrder))
                dao.updateDownload(prev.copy(queueOrder = targetOrder))
                triggerQueueProcessing()
            } else if (index == 0 && pending.isNotEmpty()) {
                val minOrder = pending.minOf { it.queueOrder }
                dao.updateDownload(target.copy(queueOrder = minOrder - 1))
                triggerQueueProcessing()
            }
        }
    }

    fun getImageCacheSize(): Long {
        return getFolderSize(context.cacheDir.resolve("image_cache"))
    }
    
    fun getStrayChunksSize(): Long {
        val directory = getTempDirectory()
        var size = 0L
        if (directory.exists()) {
            val activeFiles = _downloadsFlow.value
                .filter {
                    it.status == DownloadStatus.DOWNLOADING.name ||
                        it.status == DownloadStatus.PENDING.name ||
                        it.status == DownloadStatus.PAUSED.name
                }
                .filter { !it.filePath.startsWith("content://") }
                .map { File(it.filePath) }

            directory.listFiles()?.forEach { file ->
                if (isStrayDownloadTempFile(file.name)) {
                    val isActive = isTempFileOwnedByActive(file.name, activeFiles)
                    if (!isActive) {
                        size += file.length()
                    }
                }
            }
        }
        return size
    }

    fun getLogsSize(): Long {
        val logDir = context.getExternalFilesDir(null)?.resolve("logcat")
        val crashDir = context.getExternalFilesDir(null)?.resolve("crash_logs")
        var size = 0L
        if (logDir != null && logDir.exists()) size += getFolderSize(logDir)
        if (crashDir != null && crashDir.exists()) size += getFolderSize(crashDir)
        return size
    }

    override fun clearImageCache(): Boolean {
        return deleteFolderContents(context.cacheDir.resolve("image_cache"))
    }

    override fun clearStrayChunks(): Int {
        val directory = getTempDirectory()
        var deletedCount = 0
        if (directory.exists()) {
            val activeFiles = _downloadsFlow.value
                .filter {
                    it.status == DownloadStatus.DOWNLOADING.name ||
                        it.status == DownloadStatus.PENDING.name ||
                        it.status == DownloadStatus.PAUSED.name
                }
                .filter { !it.filePath.startsWith("content://") }
                .map { File(it.filePath) }

            directory.listFiles()?.forEach { file ->
                if (isStrayDownloadTempFile(file.name)) {
                    val isActive = isTempFileOwnedByActive(file.name, activeFiles)
                    if (!isActive) {
                        if (file.delete()) {
                            deletedCount++
                        }
                    }
                }
            }
        }
        return deletedCount
    }

    override fun clearLogs(): Boolean {
        val logDir = context.getExternalFilesDir(null)?.resolve("logcat")
        val crashDir = context.getExternalFilesDir(null)?.resolve("crash_logs")
        var success = true
        if (logDir != null && logDir.exists()) success = success && deleteFolderContents(logDir)
        if (crashDir != null && crashDir.exists()) success = success && deleteFolderContents(crashDir)
        return success
    }

    private fun getFolderSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var size = 0L
        file.listFiles()?.forEach { size += getFolderSize(it) }
        return size
    }

    private fun deleteFolderContents(file: File): Boolean {
        if (!file.exists()) return true
        var success = true
        if (file.isDirectory) {
            file.listFiles()?.forEach { success = success && deleteFolder(it) }
        }
        return success
    }

    private fun deleteFolder(file: File): Boolean {
        if (!file.exists()) return true
        var success = true
        if (file.isDirectory) {
            file.listFiles()?.forEach { success = success && deleteFolder(it) }
        }
        return success && file.delete()
    }

    private fun sanitizeFileName(name: String): String {
        return sanitizeFileNameInternal(name)
    }

    /**
     * BroadcastReceiver'ı kayıt dışı bırakır ve kaynakları serbest bırakır.
     * Memory leak önlemi için ViewModel veya Activity destroyed olduğunda çağrılmalıdır.
     */
    override fun destroy() {
        try {
            LocalBroadcastManager.getInstance(context).unregisterReceiver(broadcastReceiver)
        } catch (e: Exception) {
            Log.w("VideoDownloadManager", "BroadcastReceiver unregister failed", e)
        }
        try {
            networkCallback?.let {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(it)
            }
        } catch (e: Exception) {
            Log.w("VideoDownloadManager", "NetworkCallback unregister failed", e)
        }
        scope.cancel()
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        pausedDownloads.clear()
        cancelledDownloads.clear()
        knownTotalBytesMap.clear()
        downloadHeadersMap.clear()
        resolvedStreamCache.clear()
        speedTracker.clear()
        _speedsFlow.value = emptyMap()
        _etasFlow.value = emptyMap()
    }
}

internal fun sanitizeFileNameInternal(name: String): String {
    // Tek doğruluk kaynağı: DownloadUtils.sanitizeFileName.
    // Önceki uygulama (Regex("[^a-zA-Z0-9]")) Türkçe ve Japonca karakterleri de "_" yapıyordu;
    // anime uygulaması için bu veri kaybıydı. Artık Unicode korunur, yalnızca yasaklı karakterler temizlenir.
    return DownloadUtils.sanitizeFileName(name)
}

internal fun getHeadersForUrlInternal(url: String): Map<String, String> {
    val headers = mutableMapOf<String, String>()
    headers["User-Agent"] = HeaderPolicy.USER_AGENT

    val uri = try { java.net.URI(url) } catch (_: Exception) { null }
    val host = uri?.host?.lowercase() ?: ""
    val scheme = uri?.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: "https"

    if (host.contains("animecix")) {
        headers["X-Requested-With"] = "com.kraptor.AnimeciX"
    }

    val referer = when {
        host.contains("rapidrame") || host.contains("hdfilmcehennemi") -> {
            headers["Origin"] = "https://www.hdfilmcehennemi.nl"
            headers["Sec-Fetch-Mode"] = "cors"
            "https://www.hdfilmcehennemi.nl/"
        }
        host.contains("doodstream") || host.contains("dood.") || host.startsWith("dood") -> "https://doodstream.com/"
        host.contains("uqload") -> "https://uqload.io/"
        host.contains("mail.ru") || host.contains("cloclo") -> {
            headers["Origin"] = "https://cloud.mail.ru"
            headers["Sec-Fetch-Mode"] = "cors"
            "https://cloud.mail.ru/"
        }
        host.contains("sibnet") -> "https://video.sibnet.ru/"
        host.contains("ok.ru") || host.contains("odnoklassniki") -> "https://ok.ru/"
        host.contains("tau-video") -> "https://animecix.net/"
        host.contains("animecix") -> "https://animecix.net/"
        host.contains("vidmoly") || host.contains("vmeas.cloud") -> "https://vidmoly.net/"
        host.isNotBlank() -> "$scheme://$host/"
        else -> "https://animecix.net/"
    }
    headers["Referer"] = referer
    return headers
}
