package com.myanim.kondi.ui.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Oynatılabilir dosya yolu şeklinin doğrulanması.
 *
 * `isPlayableFile` bir Context gerektirir (content:// erişimi için) ve bu
 * yüzden saf fonksiyon olarak `isPlayablePathShape` ayrıştırılmıştır.
 */
fun isPlayablePathShape(path: String): Boolean {
    val trimmed = path.trim()
    if (trimmed.isBlank()) return false
    return trimmed.startsWith("/") || trimmed.startsWith("file:///") || trimmed.startsWith("content://")
}

class DownloadPlaybackPathTest {

    @Test
    fun `absolute path is playable`() {
        assertTrue(isPlayablePathShape("/storage/emulated/0/Download/video.mp4"))
    }

    @Test
    fun `file uri is playable`() {
        assertTrue(isPlayablePathShape("file:///storage/emulated/0/Download/video.mp4"))
    }

    @Test
    fun `content uri is playable`() {
        assertTrue(
            isPlayablePathShape("content://media/external/downloads/media/42")
        )
    }

    @Test
    fun `blank path is not playable`() {
        assertFalse(isPlayablePathShape(""))
        assertFalse(isPlayablePathShape("   "))
    }

    @Test
    fun `relative path is not playable`() {
        // Göreli yol cihazda çalışma dizinine bağlıdır; güvenilir değil.
        assertFalse(isPlayablePathShape("video.mp4"))
        assertFalse(isPlayablePathShape("Download/video.mp4"))
    }

    @Test
    fun `unknown scheme is not playable`() {
        assertFalse(isPlayablePathShape("ftp://example.com/video.mp4"))
        assertFalse(isPlayablePathShape("javascript:alert(1)"))
    }

    @Test
    fun `path shape check trims surrounding whitespace`() {
        assertTrue(isPlayablePathShape("  /storage/emulated/0/Download/video.mp4  "))
    }
}
