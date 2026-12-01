package com.myanim.kondi.ui.anizium

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myanim.kondi.data.anizium.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AniziumDetailUiState {
    object Loading : AniziumDetailUiState
    data class Success(
        val detail: AniziumDetail,
        val selectedSeasonIndex: Int = 0,
        val selectedEpisode: AniziumEpisode? = null,
        val sourcesLoading: Boolean = false,
        val streamResult: AniziumStreamResult? = null
    ) : AniziumDetailUiState
    data class Error(val message: String) : AniziumDetailUiState
}

class AniziumDetailViewModel : ViewModel() {
    private val repository = AniziumRepository.getInstance()

    private val _uiState = MutableStateFlow<AniziumDetailUiState>(AniziumDetailUiState.Loading)
    val uiState: StateFlow<AniziumDetailUiState> = _uiState.asStateFlow()

    fun loadAnime(animeId: String) {
        viewModelScope.launch {
            _uiState.value = AniziumDetailUiState.Loading
            try {
                val detail = repository.getAnimeDetails(animeId)
                if (detail != null) {
                    val firstSeason = detail.seasons.firstOrNull()
                    val firstEp = firstSeason?.episodes?.firstOrNull()
                    _uiState.value = AniziumDetailUiState.Success(
                        detail = detail,
                        selectedSeasonIndex = 0,
                        selectedEpisode = firstEp
                    )
                    if (firstEp != null) {
                        loadEpisodeSources(detail.id, firstSeason.number, firstEp.number)
                    }
                } else {
                    _uiState.value = AniziumDetailUiState.Error("Anime detayları bulunamadı.")
                }
            } catch (e: Exception) {
                _uiState.value = AniziumDetailUiState.Error("Yükleme hatası: ${e.localizedMessage}")
            }
        }
    }

    fun selectSeason(index: Int) {
        val current = _uiState.value as? AniziumDetailUiState.Success ?: return
        if (index !in current.detail.seasons.indices) return
        val season = current.detail.seasons[index]
        val firstEp = season.episodes.firstOrNull()
        _uiState.value = current.copy(
            selectedSeasonIndex = index,
            selectedEpisode = firstEp,
            streamResult = null
        )
        if (firstEp != null) {
            loadEpisodeSources(current.detail.id, season.number, firstEp.number)
        }
    }

    fun selectEpisode(episode: AniziumEpisode) {
        val current = _uiState.value as? AniziumDetailUiState.Success ?: return
        val season = current.detail.seasons.getOrNull(current.selectedSeasonIndex) ?: return
        _uiState.value = current.copy(
            selectedEpisode = episode,
            streamResult = null
        )
        loadEpisodeSources(current.detail.id, season.number, episode.number)
    }

    private fun loadEpisodeSources(animeId: String, season: Int, episode: Int) {
        viewModelScope.launch {
            val current = _uiState.value as? AniziumDetailUiState.Success ?: return@launch
            _uiState.value = current.copy(sourcesLoading = true)
            try {
                val result = repository.getVideoSources(animeId, season, episode)
                val updated = _uiState.value as? AniziumDetailUiState.Success ?: return@launch
                _uiState.value = updated.copy(
                    sourcesLoading = false,
                    streamResult = result
                )
            } catch (e: Exception) {
                val updated = _uiState.value as? AniziumDetailUiState.Success ?: return@launch
                _uiState.value = updated.copy(
                    sourcesLoading = false,
                    streamResult = AniziumStreamResult(emptyList(), emptyList())
                )
            }
        }
    }
}
