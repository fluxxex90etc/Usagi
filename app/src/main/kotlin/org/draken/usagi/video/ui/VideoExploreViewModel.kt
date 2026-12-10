package org.draken.usagi.video.ui

import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.draken.usagi.core.ui.BaseViewModel
import org.draken.usagi.video.LoadedAnimeSource
import org.draken.usagi.video.VideoRepository
import org.draken.usagi.video.data.VideoHistoryDao
import org.draken.usagi.video.data.VideoHistoryEntity
import org.draken.usagi.video.isResumable
import javax.inject.Inject

/**
 * Browse state for [VideoExploreFragment] (B4).
 *
 * Sources come from [VideoRepository.listSources] (installed extension APKs);
 * only [AnimeCatalogueSource]s are shown, since only they can list/search.
 * Lists are loaded page by page through the repository; [loadMore] appends
 * the next page. Errors surface through [BaseViewModel.onError].
 */
@HiltViewModel
class VideoExploreViewModel @Inject constructor(
	private val repository: VideoRepository,
	private val historyDao: VideoHistoryDao,
) : BaseViewModel() {

	private val _sources = MutableStateFlow<List<LoadedAnimeSource>>(emptyList())
	val sources: StateFlow<List<LoadedAnimeSource>> = _sources.asStateFlow()

	private val _selectedSource = MutableStateFlow<LoadedAnimeSource?>(null)
	val selectedSource: StateFlow<LoadedAnimeSource?> = _selectedSource.asStateFlow()

	private val _animes = MutableStateFlow<List<SAnime>>(emptyList())
	val animes: StateFlow<List<SAnime>> = _animes.asStateFlow()

	private val _hasNextPage = MutableStateFlow(false)
	val hasNextPage: StateFlow<Boolean> = _hasNextPage.asStateFlow()

	private val _continueWatching = MutableStateFlow<List<VideoHistoryEntity>>(emptyList())
	val continueWatching: StateFlow<List<VideoHistoryEntity>> = _continueWatching.asStateFlow()

	/** Raw recent rows, kept so the installed-source filter can re-run when sources load. */
	private var recentRows: List<VideoHistoryEntity> = emptyList()

	private var query: String = ""
	private var currentPage: Int = 1

	init {
		loadSources()
		launchJob(Dispatchers.IO) {
			historyDao.observeRecent(CONTINUE_WATCHING_LIMIT).collect { rows ->
				recentRows = rows
				_continueWatching.value = filterContinueWatching(rows)
			}
		}
	}

	fun loadSources() {
		launchJob(Dispatchers.IO) {
			val catalogueSources = repository.listSources()
				.filter { it.source is AnimeCatalogueSource }
			_sources.value = catalogueSources
			_continueWatching.value = filterContinueWatching(recentRows)
			if (_selectedSource.value == null) {
				catalogueSources.firstOrNull()?.let { selectSource(it) }
			}
		}
	}

	fun selectSource(loaded: LoadedAnimeSource) {
		if (_selectedSource.value?.source?.id == loaded.source.id && _animes.value.isNotEmpty()) {
			return
		}
		_selectedSource.value = loaded
		query = ""
		loadPage(1)
	}

	fun search(newQuery: String) {
		if (_selectedSource.value == null) {
			return
		}
		if (newQuery == query && _animes.value.isNotEmpty()) {
			return
		}
		query = newQuery
		loadPage(1)
	}

	fun loadMore() {
		if (isLoading.value || !_hasNextPage.value) {
			return
		}
		loadPage(currentPage + 1)
	}

	fun refresh() {
		loadPage(1)
	}

	/**
	 * Only episodes worth resuming from (B8 rule) whose source is still
	 * installed — tapping one opens its details screen, which needs the
	 * source to load episodes.
	 */
	private fun filterContinueWatching(rows: List<VideoHistoryEntity>): List<VideoHistoryEntity> {
		val installed = _sources.value.map { it.source.id }.toSet()
		return rows.filter { it.isResumable() && it.sourceId in installed }
	}

	private fun catalogueSource(): AnimeCatalogueSource? =
		_selectedSource.value?.source as? AnimeCatalogueSource

	private fun loadPage(page: Int) {
		val source = catalogueSource() ?: return
		val searchQuery = query
		launchLoadingJob(Dispatchers.IO) {
			val result = if (searchQuery.isBlank()) {
				repository.getAnimeList(source, page)
			} else {
				repository.searchAnime(source, page, searchQuery)
			}
			currentPage = page
			_hasNextPage.value = result.hasNextPage
			_animes.value = if (page == 1) result.animes else _animes.value + result.animes
		}
	}

	companion object {
		/** How many recent episodes the "Continue watching" section shows. */
		private const val CONTINUE_WATCHING_LIMIT = 10
	}
}
