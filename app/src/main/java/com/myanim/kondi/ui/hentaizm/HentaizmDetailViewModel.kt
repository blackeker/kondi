package com.myanim.kondi.ui.hentaizm

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.download.DownloadUtils
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.hentaizm.HentaizmAnime
import com.myanim.kondi.data.hentaizm.HentaizmEpisode
import com.myanim.kondi.data.hentaizm.HentaizmRepository
import com.myanim.kondi.data.hentaizm.HentaizmSource
import com.myanim.kondi.data.local.Favorite
import com.myanim.kondi.data.local.KondiDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.net.URLEncoder

class HentaizmDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = HentaizmRepository.getInstance()
    private val database = KondiDatabase.getDatabase(application)
    private val TAG = "HentaizmDetailViewModel"

    private val _anime = MutableStateFlow<HentaizmAnime?>(null)
    val anime: StateFlow<HentaizmAnime?> = _anime.asStateFlow()

    private val _sources = MutableStateFlow<List<HentaizmSource>>(emptyList())
    val sources: StateFlow<List<HentaizmSource>> = _sources.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    fun loadAnimeDetails(url: String) {
        _isLoading.value = true
        _errorMessage.value = null
        checkFavoriteStatus(url)
        viewModelScope.launch {
            try {
                val details = repository.getAnimeDetails(url)
                if (details != null) {
                    _anime.value = details
                } else {
                    _errorMessage.value = "Detaylar yüklenemedi. Lütfen tekrar deneyin."
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Beklenmeyen bir hata oluştu"
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun checkFavoriteStatus(url: String) {
        viewModelScope.launch {
            database.favoriteDao().getFavoritesBySource("HENTAIZM").collectLatest { list ->
                _isFavorite.value = list.any { it.url == url }
            }
        }
    }

    fun toggleFavorite(details: HentaizmAnime) {
        viewModelScope.launch {
            val exists = database.favoriteDao().getFavoriteByUrl(details.url)
            if (exists != null) {
                database.favoriteDao().deleteFavorite(exists)
                _isFavorite.value = false
            } else {
                database.favoriteDao().insertFavorite(
                    Favorite(
                        url = details.url,
                        title = details.title,
                        posterUrl = details.poster,
                        source = "HENTAIZM"
                    )
                )
                _isFavorite.value = true
            }
        }
    }

    fun loadSources(episodeUrl: String) {
        _sources.value = emptyList()
        viewModelScope.launch {
            try {
                val resolved = repository.getVideoSources(episodeUrl)
                _sources.value = resolved
                if (resolved.isEmpty()) {
                    Toast.makeText(getApplication(), "Kaynak bulunamadı!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed loading video sources: ${e.message}", e)
                Toast.makeText(getApplication(), "Hata: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun downloadAll(episodes: List<HentaizmEpisode>, animeTitle: String, context: Context, wifiOnly: Boolean = false) {
        val downloadManager = VideoDownloadManager.getInstance(context)
        viewModelScope.launch {
            var addedCount = 0
            episodes.forEach { episode ->
                try {
                    val s = "01"
                    val e = episode.episodeNumber.toString().padStart(2, '0')
                    val fileName = DownloadUtils.sanitizeFileName("${animeTitle}_s${s}_e${e}.mp4")

                    val exists = downloadManager.downloadsFlow.value.any { it.title == fileName }
                    if (!exists) {
                        val encodedEpisodeUrl = URLEncoder.encode(episode.url, "UTF-8")
                        val lazyUrl = "hentaizm://resolve?url=$encodedEpisodeUrl"

                        downloadManager.startDownload(
                            title = fileName,
                            url = lazyUrl,
                            wifiOnly = wifiOnly,
                            source = "HENTAIZM",
                            headers = emptyMap(),
                            forceDisplayName = true
                        )
                        addedCount++
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed queuing episode ${episode.episodeNumber}: ${e.message}")
                }
            }
            Toast.makeText(context, "$addedCount bölüm indirme kuyruğuna eklendi", Toast.LENGTH_SHORT).show()
        }
    }
}
