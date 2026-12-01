package com.myanim.kondi.ui.hentaizm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.hentaizm.HentaizmRepository
import com.myanim.kondi.data.hentaizm.HentaizmVideo
import com.myanim.kondi.data.local.Favorite
import com.myanim.kondi.data.local.KondiDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class HentaizmViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = HentaizmRepository.getInstance()
    private val database = KondiDatabase.getDatabase(application)

    private val _latestEpisodes = MutableStateFlow<List<HentaizmVideo>>(emptyList())
    val latestEpisodes: StateFlow<List<HentaizmVideo>> = _latestEpisodes.asStateFlow()

    private val _categoryItems = MutableStateFlow<List<HentaizmVideo>>(emptyList())
    val categoryItems: StateFlow<List<HentaizmVideo>> = _categoryItems.asStateFlow()

    private val _searchResults = MutableStateFlow<List<HentaizmVideo>>(emptyList())
    val searchResults: StateFlow<List<HentaizmVideo>> = _searchResults.asStateFlow()

    private val _favorites = MutableStateFlow<List<Favorite>>(emptyList())
    val favorites: StateFlow<List<Favorite>> = _favorites.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _isSearchLoading = MutableStateFlow(false)
    val isSearchLoading: StateFlow<Boolean> = _isSearchLoading.asStateFlow()

    private val _selectedCategory = MutableStateFlow<Pair<String, String>?>(null)
    val selectedCategory: StateFlow<Pair<String, String>?> = _selectedCategory.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val categories = repository.getCategories()

    private var latestPage = 1
    private var isLatestHasMore = true
    private var latestLoading = false

    private var categoryPage = 1
    private var isCategoryHasMore = true
    private var categoryLoading = false

    private var searchPage = 1
    private var currentSearchQuery = ""
    private var isSearchHasMore = true
    private var searchLoading = false

    init {
        loadLatestEpisodes()
        observeFavorites()
    }

    private fun observeFavorites() {
        viewModelScope.launch {
            database.favoriteDao().getFavoritesBySource("HENTAIZM").collectLatest { list ->
                _favorites.value = list
            }
        }
    }

    fun loadLatestEpisodes() {
        if (latestLoading || !isLatestHasMore) return
        latestLoading = true
        _errorMessage.value = null
        viewModelScope.launch {
            if (latestPage == 1) {
                _isLoading.value = true
            } else {
                _isLoadingMore.value = true
            }
            try {
                val results = repository.getLatestEpisodes(latestPage)
                if (results.isEmpty()) {
                    isLatestHasMore = false
                } else {
                    val current = _latestEpisodes.value.toMutableList()
                    val filtered = results.filter { r -> current.none { it.url == r.url } }
                    if (filtered.isNotEmpty()) {
                        current.addAll(filtered)
                        _latestEpisodes.value = current
                    }
                    latestPage++
                    if (results.size < 4) {
                        isLatestHasMore = false
                    }
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Son bölümler yüklenirken hata oluştu"
            } finally {
                _isLoading.value = false
                _isLoadingMore.value = false
                latestLoading = false
            }
        }
    }

    fun loadMoreLatest() {
        if (isLatestHasMore) {
            loadLatestEpisodes()
        }
    }

    fun retryLatestEpisodes() {
        latestPage = 1
        isLatestHasMore = true
        _latestEpisodes.value = emptyList()
        loadLatestEpisodes()
    }

    fun selectCategory(category: Pair<String, String>) {
        _selectedCategory.value = category
        categoryPage = 1
        isCategoryHasMore = true
        _categoryItems.value = emptyList()
        if (category.second != "all") {
            loadCategoryItems()
        }
    }

    fun loadCategoryItems() {
        val category = _selectedCategory.value ?: return
        if (categoryLoading || !isCategoryHasMore) return
        categoryLoading = true
        _errorMessage.value = null
        viewModelScope.launch {
            if (categoryPage == 1) {
                _isLoading.value = true
            } else {
                _isLoadingMore.value = true
            }
            try {
                val results = repository.getCategoryItems(category.second, categoryPage)
                if (results.isEmpty()) {
                    isCategoryHasMore = false
                } else {
                    val current = _categoryItems.value.toMutableList()
                    val filtered = results.filter { r -> current.none { it.url == r.url } }
                    if (filtered.isNotEmpty()) {
                        current.addAll(filtered)
                        _categoryItems.value = current
                    }
                    categoryPage++
                    if (results.size < 4) {
                        isCategoryHasMore = false
                    }
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Kategori yüklenirken hata oluştu"
            } finally {
                _isLoading.value = false
                _isLoadingMore.value = false
                categoryLoading = false
            }
        }
    }

    fun loadMoreCategory() {
        if (isCategoryHasMore && _selectedCategory.value != null && _selectedCategory.value?.second != "all") {
            loadCategoryItems()
        }
    }

    fun search(query: String) {
        if (query.isBlank()) return
        currentSearchQuery = query
        searchPage = 1
        isSearchHasMore = true
        _searchResults.value = emptyList()
        loadSearch()
    }

    private fun loadSearch() {
        if (searchLoading || !isSearchHasMore) return
        searchLoading = true
        viewModelScope.launch {
            if (searchPage == 1) {
                _isSearchLoading.value = true
            } else {
                _isLoadingMore.value = true
            }
            try {
                val results = repository.search(currentSearchQuery, searchPage)
                if (results.isEmpty()) {
                    isSearchHasMore = false
                } else {
                    val current = _searchResults.value.toMutableList()
                    val filtered = results.filter { r -> current.none { it.url == r.url } }
                    if (filtered.isEmpty()) {
                        isSearchHasMore = false
                    } else {
                        current.addAll(filtered)
                        _searchResults.value = current
                        searchPage++
                    }
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Arama sırasında hata oluştu"
            } finally {
                _isSearchLoading.value = false
                _isLoadingMore.value = false
                searchLoading = false
            }
        }
    }

    fun loadMoreSearch() {
        if (isSearchHasMore && currentSearchQuery.isNotBlank()) {
            loadSearch()
        }
    }

    fun clearSearch() {
        currentSearchQuery = ""
        _searchResults.value = emptyList()
        isSearchHasMore = true
        searchPage = 1
    }

    fun toggleFavorite(video: HentaizmVideo) {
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
                        source = "HENTAIZM"
                    )
                )
            }
        }
    }
}
