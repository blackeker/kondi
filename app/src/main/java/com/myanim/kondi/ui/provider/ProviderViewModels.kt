package com.myanim.kondi.ui.provider

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.local.Favorite
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.provider.ProviderScraper
import com.myanim.kondi.data.provider.ProviderVideo
import com.myanim.kondi.data.provider.ProviderDetail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

open class ProviderViewModel(application: Application, val providerId: String) : AndroidViewModel(application) {
    val config = ProviderScraper.CONFIGS[providerId]
        ?: ProviderScraper.CONFIGS.entries.find { it.key.equals(providerId, ignoreCase = true) }?.value
        ?: ProviderScraper.CONFIGS.values.find { it.name.equals(providerId, ignoreCase = true) }
        ?: com.myanim.kondi.data.provider.ProviderConfig(
            id = providerId,
            name = providerId,
            mainUrl = "https://${providerId.lowercase()}.com",
            lang = "all",
            gridSelector = "article, div.item, div.video-item, div.thumb",
            titleSelector = "h2, h3, a",
            posterSelector = "img",
            hrefSelector = "a",
            searchUrlTemplate = "https://${providerId.lowercase()}.com/?s=%s",
            detailTitleSelector = "h1",
            detailPosterSelector = "img",
            detailPlotSelector = "p"
        )
    val scraper = ProviderScraper(config)
    private val database = KondiDatabase.getDatabase(application)
    private val TAG = "ProviderViewModel_$providerId"

    private val _popularVideos = MutableStateFlow<List<ProviderVideo>>(emptyList())
    val popularVideos: StateFlow<List<ProviderVideo>> = _popularVideos.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ProviderVideo>>(emptyList())
    val searchResults: StateFlow<List<ProviderVideo>> = _searchResults.asStateFlow()

    private val _favorites = MutableStateFlow<List<Favorite>>(emptyList())
    val favorites: StateFlow<List<Favorite>> = _favorites.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isSearchLoading = MutableStateFlow(false)
    val isSearchLoading: StateFlow<Boolean> = _isSearchLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private var currentPopularPage = 1
    private var isPopularEnd = false

    init {
        loadPopularVideos()
        observeFavorites()
    }

    private fun observeFavorites() {
        viewModelScope.launch {
            database.favoriteDao().getFavoritesBySource(providerId.uppercase()).collectLatest { list ->
                _favorites.value = list
            }
        }
    }

    fun loadPopularVideos(loadMore: Boolean = false) {
        if (_isLoading.value) return
        _isLoading.value = true
        _errorMessage.value = null

        if (!loadMore) {
            currentPopularPage = 1
            _popularVideos.value = emptyList()
            isPopularEnd = false
        }

        viewModelScope.launch {
            try {
                val videos = scraper.getPopularVideos(currentPopularPage)
                if (videos.isNotEmpty()) {
                    _popularVideos.value = _popularVideos.value + videos
                    currentPopularPage++
                } else {
                    isPopularEnd = true
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Videolar yüklenemedi."
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun search(query: String) {
        if (query.isBlank()) return
        if (_isSearchLoading.value) return
        _isSearchLoading.value = true
        _errorMessage.value = null
        _searchResults.value = emptyList()

        viewModelScope.launch {
            try {
                val videos = scraper.searchVideos(query)
                _searchResults.value = videos
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Arama hatası oluştu."
            } finally {
                _isSearchLoading.value = false
            }
        }
    }

    fun loadMorePopular() {
        if (!isPopularEnd) {
            loadPopularVideos(loadMore = true)
        }
    }

    fun toggleFavorite(video: ProviderVideo) {
        viewModelScope.launch {
            val exists = database.favoriteDao().getFavoriteByUrl(video.url)
            if (exists != null) {
                database.favoriteDao().deleteFavorite(exists)
            } else {
                database.favoriteDao().insertFavorite(
                    Favorite(
                        url = video.url,
                        title = video.title,
                        posterUrl = video.posterUrl,
                        source = providerId.uppercase()
                    )
                )
            }
        }
    }

    fun selectTab(tab: Int) {
        _selectedTab.value = tab
    }

    fun clearSearch() {
        _searchResults.value = emptyList()
    }

    fun retryPopular() {
        loadPopularVideos()
    }
}

open class ProviderDetailViewModel(application: Application, val providerId: String) : AndroidViewModel(application) {
    val config = ProviderScraper.CONFIGS[providerId]
        ?: ProviderScraper.CONFIGS.entries.find { it.key.equals(providerId, ignoreCase = true) }?.value
        ?: ProviderScraper.CONFIGS.values.find { it.name.equals(providerId, ignoreCase = true) }
        ?: com.myanim.kondi.data.provider.ProviderConfig(
            id = providerId,
            name = providerId,
            mainUrl = "https://${providerId.lowercase()}.com",
            lang = "all",
            gridSelector = "article, div.item, div.video-item, div.thumb",
            titleSelector = "h2, h3, a",
            posterSelector = "img",
            hrefSelector = "a",
            searchUrlTemplate = "https://${providerId.lowercase()}.com/?s=%s",
            detailTitleSelector = "h1",
            detailPosterSelector = "img",
            detailPlotSelector = "p"
        )
    val scraper = ProviderScraper(config)
    private val database = KondiDatabase.getDatabase(application)

    private val _videoDetail = MutableStateFlow<ProviderDetail?>(null)
    val videoDetail: StateFlow<ProviderDetail?> = _videoDetail.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    fun loadVideoDetails(url: String) {
        _isLoading.value = true
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val details = scraper.getVideoDetails(url)
                if (details != null) {
                    _videoDetail.value = details
                } else {
                    _errorMessage.value = "Detaylar yüklenemedi."
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Beklenmeyen hata."
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun checkFavoriteStatus(url: String) {
        viewModelScope.launch {
            database.favoriteDao().getFavoritesBySource(providerId.uppercase()).collectLatest { list ->
                _isFavorite.value = list.any { it.url == url }
            }
        }
    }

    fun toggleFavorite(details: ProviderDetail) {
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
                        posterUrl = details.posterUrl,
                        source = providerId.uppercase()
                    )
                )
                _isFavorite.value = true
            }
        }
    }
}

class ProviderViewModelFactory(private val application: Application, private val providerId: String) : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        return ProviderViewModel(application, providerId) as T
    }
}

class ProviderDetailViewModelFactory(private val application: Application, private val providerId: String) : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        return ProviderDetailViewModel(application, providerId) as T
    }
}

