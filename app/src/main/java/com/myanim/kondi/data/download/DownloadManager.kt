package com.myanim.kondi.data.download

import com.myanim.kondi.data.local.Download
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface DownloadManager {
    val downloadsFlow: StateFlow<List<Download>>
    val speedsFlow: StateFlow<Map<String, Long>> get() = MutableStateFlow(emptyMap())
    val etasFlow: StateFlow<Map<String, Long>> get() = MutableStateFlow(emptyMap())

    fun cancelDownload(id: String)
    fun retryDownload(id: String)
    fun pauseDownload(id: String)
    fun resumeDownload(id: String)
    fun deleteDownload(id: String)
    fun prioritizeDownload(id: String) {}
    fun moveQueueItemUp(id: String) {}
    fun pauseAllDownloads() {}
    fun resumeAllDownloads() {}
    fun clearQueue() {}
    fun clearAllCompleted()
    fun scanExistingDownloads() {}
    fun cleanupDeletedFiles() {}
    fun clearImageCache(): Boolean
    fun clearStrayChunks(): Int
    fun clearLogs(): Boolean
    fun isWifiConnected(): Boolean = false
    fun destroy()
}
