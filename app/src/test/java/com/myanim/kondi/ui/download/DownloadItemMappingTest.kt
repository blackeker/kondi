package com.myanim.kondi.ui.download

import com.myanim.kondi.data.local.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Room kaydının arayüz modeline dönüştürülmesi.
 *
 * Özellikle `filePath` aktarımı önemlidir: bu alan dolmazsa "Oynat" butonu
 * hiç görünmez ve indirilen video oynatılamaz.
 */
class DownloadItemMappingTest {

    private fun download(
        id: String = "1",
        title: String = "Test Anime - 01. Bölüm",
        status: String = "COMPLETED",
        progress: Int = 100,
        filePath: String = "/storage/emulated/0/Download/test.mp4",
        errorMessage: String? = null
    ) = Download(
        id = id,
        title = title,
        url = "https://example.com/$id.mp4",
        filePath = filePath,
        status = status,
        progress = progress,
        totalBytes = 1000L,
        downloadedBytes = 1000L,
        createdAt = 1_700_000_000_000L,
        errorMessage = errorMessage
    )

    @Test
    fun `file path is carried over to the ui model`() {
        val item = download(filePath = "/storage/emulated/0/Download/video.mp4").toDownloadItem()
        assertEquals("/storage/emulated/0/Download/video.mp4", item.filePath)
    }

    @Test
    fun `content uri is carried over to the ui model`() {
        val uri = "content://media/external/downloads/media/42"
        val item = download(filePath = uri).toDownloadItem()
        assertEquals(uri, item.filePath)
    }

    @Test
    fun `all fields are mapped`() {
        val item = download(
            id = "abc",
            title = "Naruto - 12. Bölüm",
            status = "DOWNLOADING",
            progress = 42,
            filePath = "/tmp/a.mp4"
        ).toDownloadItem()

        assertEquals("abc", item.id)
        assertEquals("Naruto - 12. Bölüm", item.title)
        assertEquals("DOWNLOADING", item.status)
        assertEquals(42, item.progress)
        assertEquals(1000L, item.totalBytes)
        assertEquals(1000L, item.downloadedBytes)
        assertEquals(1_700_000_000_000L, item.createdAt)
        assertEquals("/tmp/a.mp4", item.filePath)
    }

    @Test
    fun `null error message stays null`() {
        val item = download(errorMessage = null).toDownloadItem()
        assertNull(item.errorMessage)
    }

    @Test
    fun `error message is carried over`() {
        val item = download(errorMessage = "Bağlantı koptu").toDownloadItem()
        assertEquals("Bağlantı koptu", item.errorMessage)
    }

    @Test
    fun `empty file path is preserved as empty`() {
        // Eski kayıtlarda filePath boş olabilir; bu durumda "Oynat" butonu
        // gizlenmeli (dosya zaten oynatılamaz).
        val item = download(filePath = "").toDownloadItem()
        assertEquals("", item.filePath)
    }
}
