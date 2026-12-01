package com.myanim.kondi.ui.anizium

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.anizium.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AniziumUiState {
    object Loading : AniziumUiState
    data class Success(
        val category: String,
        val latestEpisodes: List<AniziumLatestEpisode> = emptyList(),
        val animeList: List<AniziumAnime> = emptyList()
    ) : AniziumUiState
    data class Error(val message: String) : AniziumUiState
}

class AniziumViewModel : ViewModel() {
    private val repository = AniziumRepository.getInstance()

    private val _uiState = MutableStateFlow<AniziumUiState>(AniziumUiState.Loading)
    val uiState: StateFlow<AniziumUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTab = MutableStateFlow("latest") // latest, series, movie, trdub
    val selectedTab: StateFlow<String> = _selectedTab.asStateFlow()

    private var currentPage = 1
    private var isSearching = false

    init {
        loadTab("latest")
    }

    fun selectTab(tab: String) {
        if (_selectedTab.value == tab && !isSearching) return
        _selectedTab.value = tab
        _searchQuery.value = ""
        isSearching = false
        currentPage = 1
        loadTab(tab)
    }

    private fun loadTab(tab: String) {
        viewModelScope.launch {
            _uiState.value = AniziumUiState.Loading
            try {
                if (tab == "latest") {
                    val episodes = repository.getLatestEpisodes(page = 1)
                    _uiState.value = AniziumUiState.Success(
                        category = tab,
                        latestEpisodes = episodes
                    )
                } else {
                    val list = repository.getCatalog(category = tab, page = 1)
                    _uiState.value = AniziumUiState.Success(
                        category = tab,
                        animeList = list
                    )
                }
            } catch (e: Exception) {
                _uiState.value = AniziumUiState.Error("İçerikler yüklenirken hata oluştu: ${e.localizedMessage}")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            if (isSearching) {
                isSearching = false
                loadTab(_selectedTab.value)
            }
            return
        }
        isSearching = true
        viewModelScope.launch {
            _uiState.value = AniziumUiState.Loading
            try {
                val results = repository.search(query)
                _uiState.value = AniziumUiState.Success(
                    category = "search",
                    animeList = results
                )
            } catch (e: Exception) {
                _uiState.value = AniziumUiState.Error("Arama yapılırken hata oluştu: ${e.localizedMessage}")
            }
        }
    }
}
