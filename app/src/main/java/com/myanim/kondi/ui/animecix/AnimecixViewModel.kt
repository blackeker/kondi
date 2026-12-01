package com.myanim.kondi.ui.animecix

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.animecix.AnimecixRepository
import com.myanim.kondi.data.animecix.AnimecixVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AnimecixViewModel(application: android.app.Application) : androidx.lifecycle.AndroidViewModel(application) {
    private val repository = AnimecixRepository()
    private val database = com.myanim.kondi.data.local.KondiDatabase.getDatabase(application)
    private val favoriteDao = database.favoriteDao()
    private val watchHistoryDao = database.watchHistoryDao()
    private val playbackProgressDao = database.playbackProgressDao()
    
    val categories = repository.getCategories()

    private val _latestEpisodes = MutableStateFlow<List<AnimecixVideo>>(emptyList())
    val latestEpisodes: StateFlow<List<AnimecixVideo>> = _latestEpisodes.asStateFlow()
    
    private val _categoryItems = MutableStateFlow<List<com.myanim.kondi.data.animecix.AnimecixTitle>>(emptyList())
    val categoryItems: StateFlow<List<com.myanim.kondi.data.animecix.AnimecixTitle>> = _categoryItems.asStateFlow()

    private val _selectedCategory = MutableStateFlow<Pair<String, String>?>(null)
    val selectedCategory: StateFlow<Pair<String, String>?> = _selectedCategory.asStateFlow()

    private var currentPage = 1
    private var isLastPage = false

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    // Separate loading state for category items to prevent blocking latest episodes (H-16 fix)
    private val _isCategoryLoading = MutableStateFlow(false)
    val isCategoryLoading: StateFlow<Boolean> = _isCategoryLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val favorites = favoriteDao.getFavoritesBySource("ANIMECIX").stateIn(
        viewModelScope,
        kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val watchHistory = watchHistoryDao.getHistoryBySource("ANIMECIX", 10).stateIn(
        viewModelScope,
        kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val playbackProgress = playbackProgressDao.getAllProgressFlow().stateIn(
        viewModelScope,
        kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private var latestCurrentPage = 1
    private var isLatestLastPage = false
    private var latestEpisodesJob: kotlinx.coroutines.Job? = null

    init {
        fetchLatestEpisodes()
    }

    private fun fetchLatestEpisodes() {
        if (_isLoading.value || isLatestLastPage) return

        latestEpisodesJob = viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val newEpisodes = repository.getLatestEpisodes(latestCurrentPage)
                if (newEpisodes.isEmpty()) {
                    isLatestLastPage = true
                } else {
                    val combined = (_latestEpisodes.value + newEpisodes).distinctBy { 
                        it.url ?: "${it.animeId}_${it.seasonNumber}_${it.episodeNumber}_${it.name}" 
                    }
                    _latestEpisodes.value = combined
                    latestCurrentPage++
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    _errorMessage.value = "Hata oluştu: Son bölümler yüklenemedi."
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun loadMoreLatest() = fetchLatestEpisodes()

    fun retryLatestEpisodes() {
        latestEpisodesJob?.cancel()
        _isLoading.value = false
        latestCurrentPage = 1
        isLatestLastPage = false
        _latestEpisodes.value = emptyList()
        fetchLatestEpisodes()
    }

    fun selectCategory(category: Pair<String, String>) {
        _selectedCategory.value = category
        _categoryItems.value = emptyList()
        currentPage = 1
        isLastPage = false
        loadCategoryItems()
    }

    fun loadCategoryItems() {
        if (_isCategoryLoading.value || isLastPage) return
        val category = _selectedCategory.value ?: return

        viewModelScope.launch {
            _isCategoryLoading.value = true
            _errorMessage.value = null
            try {
                val newItems = repository.getCategoryItems(category.second, currentPage)
                if (newItems.isEmpty()) {
                    isLastPage = true
                } else {
                    val combined = (_categoryItems.value + newItems).distinctBy {
                        it.id?.toString() ?: it.name ?: it.hashCode().toString()
                    }
                    _categoryItems.value = combined
                    currentPage++
                }
            } catch (e: Exception) {
                _errorMessage.value = "Hata oluştu: Kategoriler yüklenemedi."
            } finally {
                _isCategoryLoading.value = false
            }
        }
    }

    private val _searchResults = MutableStateFlow<List<com.myanim.kondi.data.animecix.AnimecixTitle>>(emptyList())
    val searchResults: StateFlow<List<com.myanim.kondi.data.animecix.AnimecixTitle>> = _searchResults.asStateFlow()

    private val _isSearchLoading = MutableStateFlow(false)
    val isSearchLoading: StateFlow<Boolean> = _isSearchLoading.asStateFlow()

    private var searchCurrentPage = 1
    private var isSearchLastPage = false
    private var lastSearchQuery = ""
    private var searchJob: kotlinx.coroutines.Job? = null

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            clearSearch()
            return
        }
        
        timber.log.Timber.d("Search initiated with query: $trimmed")
        searchJob?.cancel()
        _isSearchLoading.value = false
        lastSearchQuery = trimmed
        searchCurrentPage = 1
        isSearchLastPage = false
        _searchResults.value = emptyList()
        _selectedCategory.value = null
        _errorMessage.value = null
        
        executeSearch()
    }

    private fun executeSearch() {
        if (lastSearchQuery.isBlank()) return
        if (_isSearchLoading.value || isSearchLastPage) return

        searchJob = viewModelScope.launch {
            _isSearchLoading.value = true
            _errorMessage.value = null
            try {
                val newItems = repository.search(lastSearchQuery, searchCurrentPage)
                timber.log.Timber.d("Search repository returned ${newItems.size} items for query '$lastSearchQuery' page $searchCurrentPage")
                if (newItems.isEmpty()) {
                    isSearchLastPage = true
                } else {
                    val combined = (_searchResults.value + newItems).distinctBy {
                        it.id ?: it.name ?: it.hashCode().toString()
                    }
                    _searchResults.value = combined
                    timber.log.Timber.d("Updated search results state, total results: ${combined.size}")
                    searchCurrentPage++
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    _errorMessage.value = "Arama sırasında bir hata oluştu."
                }
            } finally {
                _isSearchLoading.value = false
            }
        }
    }

    fun loadMoreSearch() {
        if (_isSearchLoading.value || isSearchLastPage || lastSearchQuery.isBlank()) return
        executeSearch()
    }

    fun clearSearch() {
        searchJob?.cancel()
        _isSearchLoading.value = false
        _searchResults.value = emptyList()
        _selectedCategory.value = null
        lastSearchQuery = ""
        searchCurrentPage = 1
        isSearchLastPage = false
    }

    fun toggleFavorite(video: AnimecixVideo) {
        val url = video.url ?: return
        viewModelScope.launch {
            if (favoriteDao.isFavorite(url)) {
                favoriteDao.deleteFavoriteByUrl(url)
            } else {
                favoriteDao.insertFavorite(
                    com.myanim.kondi.data.local.Favorite(
                        url = url,
                        title = video.name ?: "Bilinmeyen Anime",
                        posterUrl = video.poster,
                        source = "ANIMECIX",
                        animeId = video.animeId // Store the ID for navigation
                    )
                )
            }
        }
    }
}

