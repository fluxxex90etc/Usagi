package org.draken.usagi.video.ui

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.draken.usagi.core.ui.BaseViewModel
import org.draken.usagi.core.util.ext.MutableEventFlow
import org.draken.usagi.core.util.ext.call
import org.draken.usagi.video.VideoRepository
import org.draken.usagi.video.data.VideoFavouriteDao
import org.draken.usagi.video.data.VideoFavouriteEntity
import org.draken.usagi.video.data.VideoHistoryDao
import org.draken.usagi.video.data.VideoHistoryEntity
import javax.inject.Inject

/**
 * Detail state for [VideoDetailsActivity] (B4).
 *
 * The anime arrives via intent ([VideoDetailsActivity.EXTRA_ANIME], a
 * [SAnime] — it is [java.io.Serializable]); [load] then fetches the full
 * details + episode list through [VideoRepository] and reads the favourite
 * flag and watched-episode rows from the B3 DAOs. Tapping an episode loads
 * its videos into [videosEvent]; playback itself is B5.
 */
@HiltViewModel
class VideoDetailsViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	private val repository: VideoRepository,
	private val historyDao: VideoHistoryDao,
	private val favouriteDao: VideoFavouriteDao,
) : BaseViewModel() {

	val sourceId: Long = savedStateHandle[VideoDetailsActivity.EXTRA_SOURCE_ID] ?: 0L
	private val initialAnime: SAnime? = savedStateHandle[VideoDetailsActivity.EXTRA_ANIME]

	private val _anime = MutableStateFlow<SAnime?>(initialAnime)
	val anime: StateFlow<SAnime?> = _anime.asStateFlow()

	private val _sourceName = MutableStateFlow<String?>(null)
	val sourceName: StateFlow<String?> = _sourceName.asStateFlow()

	private val _episodes = MutableStateFlow<List<SEpisode>>(emptyList())
	val episodes: StateFlow<List<SEpisode>> = _episodes.asStateFlow()

	private val _history = MutableStateFlow<List<VideoHistoryEntity>>(emptyList())
	val history: StateFlow<List<VideoHistoryEntity>> = _history.asStateFlow()

	private val _isFavourite = MutableStateFlow(false)
	val isFavourite: StateFlow<Boolean> = _isFavourite.asStateFlow()

	/** Videos for the tapped episode, to show in the quality picker dialog. */
	val videosEvent = MutableEventFlow<List<Video>>()

	init {
		load()
	}

	fun load() {
		val anime = initialAnime ?: return
		launchLoadingJob(Dispatchers.IO) {
			val loaded = repository.findSource(sourceId)
				?: error("Video source $sourceId is not installed")
			val source = loaded.source
			_sourceName.value = source.name
			val details = repository.getAnimeDetails(source, anime)
			_anime.value = details
			_episodes.value = repository.getEpisodeList(source, details)
			_history.value = historyDao.findForAnime(sourceId, details.url)
			_isFavourite.value = favouriteDao.isFavourite(sourceId, details.url)
		}
	}

	/** Re-reads the watched rows (the player may have saved while away). */
	fun refreshHistory() {
		val anime = _anime.value ?: return
		launchJob(Dispatchers.IO) {
			_history.value = historyDao.findForAnime(sourceId, anime.url)
		}
	}

	fun toggleFavourite() {
		val anime = _anime.value ?: return
		launchJob(Dispatchers.IO) {
			if (_isFavourite.value) {
				favouriteDao.delete(sourceId, anime.url)
				_isFavourite.value = false
			} else {
				favouriteDao.upsert(
					VideoFavouriteEntity(
						sourceId = sourceId,
						animeUrl = anime.url,
						animeTitle = anime.title,
						animeThumbnail = anime.thumbnail_url,
						createdAt = System.currentTimeMillis(),
					),
				)
				_isFavourite.value = true
			}
		}
	}

	/**
	 * Loads the videos for one episode. The classic path is
	 * [VideoRepository.getVideoList] by episode; if it comes back empty, the
	 * extensions-lib 16 hoster flow is tried ([getHosterList] → first hoster
	 * → [VideoRepository.getVideoList]) so both extension generations work.
	 */
	fun loadVideos(episode: SEpisode) {
		launchLoadingJob(Dispatchers.IO) {
			val loaded = repository.findSource(sourceId) ?: return@launchLoadingJob
			val source = loaded.source
			val videos = repository.getVideoList(source, episode).ifEmpty {
				runCatching {
					val hosters = repository.getHosterList(source, episode)
					val hoster = hosters.firstOrNull() ?: return@ifEmpty emptyList()
					repository.getVideoList(source, hoster)
				}.getOrDefault(emptyList())
			}
			videosEvent.call(videos)
		}
	}
}
