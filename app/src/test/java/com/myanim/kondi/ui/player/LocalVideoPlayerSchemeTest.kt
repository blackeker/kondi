package com.myanim.kondi.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Oynatılabilir yol şemasının çözümlenmesi.
 *
 * `Uri` sınıfı Android'e bağlı olduğu için şema kararı saf bir fonksiyona
 * ayrılmıştır (`resolvePlayableScheme`).
 */
class LocalVideoPlayerSchemeTest {

    @Test
    fun `content uri keeps content scheme`() {
        assertEquals(
            PlayableScheme.CONTENT,
            resolvePlayableScheme("content://media/external/downloads/media/42")
        )
    }

    @Test
    fun `file uri keeps file scheme`() {
        assertEquals(
            PlayableScheme.FILE,
            resolvePlayableScheme("file:///storage/emulated/0/Download/video.mp4")
        )
    }

    @Test
    fun `remote urls are treated as remote`() {
        assertEquals(
            PlayableScheme.REMOTE,
            resolvePlayableScheme("https://example.com/video.mp4")
        )
        assertEquals(
            PlayableScheme.REMOTE,
            resolvePlayableScheme("http://example.com/video.mp4")
        )
    }

    @Test
    fun `raw path is converted to file`() {
        // Ham yol "file://" ön eki olmadan gelir; ExoPlayer'ın anlayacağı biçime
        // dönüştürülmelidir.
        assertEquals(
            PlayableScheme.RAW_PATH,
            resolvePlayableScheme("/storage/emulated/0/Download/video.mp4")
        )
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        assertEquals(
            PlayableScheme.CONTENT,
            resolvePlayableScheme("  content://media/42  ")
        )
        assertEquals(
            PlayableScheme.RAW_PATH,
            resolvePlayableScheme("  /storage/video.mp4  ")
        )
    }

    @Test
    fun `empty path falls back to raw path`() {
        assertEquals(PlayableScheme.RAW_PATH, resolvePlayableScheme(""))
        assertEquals(PlayableScheme.RAW_PATH, resolvePlayableScheme("   "))
    }

    @Test
    fun `unknown scheme is not treated as remote`() {
        // "ftp://" veya "javascript:" gibi şemalar uzaktan oynatılmaz;
        // ham yol olarak ele alınır.
        assertEquals(
            PlayableScheme.RAW_PATH,
            resolvePlayableScheme("ftp://example.com/video.mp4")
        )
    }
}
