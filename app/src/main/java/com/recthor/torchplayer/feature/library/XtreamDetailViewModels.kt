package com.recthor.torchplayer.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.playback.WatchProgressContentType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MovieDetailViewModel(
    private val repository: XtreamRepository,
    val profileId: Long,
    val streamId: Long,
) : ViewModel() {
    val movie = repository.observeMovie(profileId, streamId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val detail = repository.observeMovieDetail(profileId, streamId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val loading = MutableStateFlow(true)
    val loadFailed = MutableStateFlow(false)
    val favorite = repository.observeFavorite(profileId, com.recthor.torchplayer.data.m3u.ContentType.MOVIE, streamId)
        .map { it?.isFavorite == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val progress = repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, streamId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            loadFailed.value = runCatching { repository.ensureMovieDetail(profileId, streamId) }.isFailure
            loading.value = false
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            repository.toggleFavorite(
                profileId,
                com.recthor.torchplayer.data.m3u.ContentType.MOVIE,
                streamId,
                !favorite.value,
            )
        }
    }

    class Factory(
        private val repository: XtreamRepository,
        private val profileId: Long,
        private val streamId: Long,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MovieDetailViewModel(repository, profileId, streamId) as T
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SeriesDetailViewModel(
    private val repository: XtreamRepository,
    val profileId: Long,
    val seriesId: Long,
) : ViewModel() {
    val series = repository.observeSeries(profileId, seriesId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val seasons = repository.observeSeasons(profileId, seriesId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val selectedSeason = MutableStateFlow<Int?>(null)
    val episodes = selectedSeason.flatMapLatest { season ->
        repository.observeEpisodesWithProgress(profileId, seriesId, season)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val loading = MutableStateFlow(true)
    val loadFailed = MutableStateFlow(false)
    val favorite = repository.observeFavorite(profileId, com.recthor.torchplayer.data.m3u.ContentType.SERIES, seriesId)
        .map { it?.isFavorite == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch {
            loadFailed.value = runCatching { repository.ensureSeriesDetail(profileId, seriesId) }.isFailure
            selectedSeason.value = seasons.value.firstOrNull()?.seasonNumber
            loading.value = false
        }
        viewModelScope.launch {
            seasons.collect { values ->
                if (selectedSeason.value == null) selectedSeason.value = values.firstOrNull()?.seasonNumber
            }
        }
    }

    fun selectSeason(number: Int) { selectedSeason.value = number }

    fun toggleFavorite() {
        viewModelScope.launch {
            repository.toggleFavorite(
                profileId,
                com.recthor.torchplayer.data.m3u.ContentType.SERIES,
                seriesId,
                !favorite.value,
            )
        }
    }

    class Factory(
        private val repository: XtreamRepository,
        private val profileId: Long,
        private val seriesId: Long,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SeriesDetailViewModel(repository, profileId, seriesId) as T
    }
}
