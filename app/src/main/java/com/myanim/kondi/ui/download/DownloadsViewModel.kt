package com.myanim.kondi.ui.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.download.DownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class DownloadsViewModel(
    private val downloadManager: DownloadManager
) : ViewModel() {

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var collectJob: Job? = null

    init {
        startCollecting()
        cleanupDeletedFiles()
    }

    fun cleanupDeletedFiles() {
        downloadManager.cleanupDeletedFiles()
    }

    private fun startCollecting() {
        collectJob?.cancel()
        collectJob = viewModelScope.launch {
            try {
                combine(
                    downloadManager.downloadsFlow,
                    downloadManager.speedsFlow,
                    downloadManager.etasFlow
                ) { downloads, speeds, etas ->
                    downloads.map { d ->
                        d.toDownloadItem().copy(
                            speedBytesPerSec = speeds[d.id] ?: 0L,
                            etaSeconds = etas[d.id] ?: -1L,
                            queueOrder = d.queueOrder
                        )
                    }
                }.collect { items ->
                    _downloads.value = items
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "İndirilenler yüklenemedi: ${e.message}"
            }
        }
    }

    fun cancelDownload(id: String) {
        downloadManager.cancelDownload(id)
    }

    fun retryDownload(id: String) {
        downloadManager.retryDownload(id)
    }

    fun pauseDownload(id: String) {
        downloadManager.pauseDownload(id)
    }

    fun resumeDownload(id: String) {
        downloadManager.resumeDownload(id)
    }

    fun deleteDownload(id: String) {
        downloadManager.deleteDownload(id)
    }

    fun deleteDownloads(ids: Collection<String>) {
        ids.forEach { downloadManager.deleteDownload(it) }
    }

    fun prioritizeDownload(id: String) {
        downloadManager.prioritizeDownload(id)
    }

    fun moveQueueItemUp(id: String) {
        downloadManager.moveQueueItemUp(id)
    }

    fun pauseAllDownloads() {
        downloadManager.pauseAllDownloads()
    }

    fun resumeAllDownloads() {
        downloadManager.resumeAllDownloads()
    }

    fun clearAllCompleted() {
        downloadManager.clearAllCompleted()
    }

    fun clearQueue() {
        downloadManager.clearQueue()
    }

    fun refreshAndScan() {
        downloadManager.cleanupDeletedFiles()
        downloadManager.scanExistingDownloads()
        retry()
    }

    fun retry() {
        _error.value = null
        startCollecting()
    }

    override fun onCleared() {
        super.onCleared()
        collectJob?.cancel()
    }
}

internal fun com.myanim.kondi.data.local.Download.toDownloadItem(): DownloadItem {
    return DownloadItem(
        id = id,
        title = title,
        status = status,
        progress = progress,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        createdAt = createdAt,
        errorMessage = errorMessage,
        filePath = filePath,
        speedBytesPerSec = 0L,
        etaSeconds = -1L,
        queueOrder = queueOrder,
        source = source
    )
}

data class DownloadItem(
    val id: String,
    val title: String,
    val status: String,
    val progress: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val createdAt: Long,
    val errorMessage: String? = null,
    val filePath: String = "",
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val queueOrder: Int = 0,
    val source: String = "GENERAL"
)
