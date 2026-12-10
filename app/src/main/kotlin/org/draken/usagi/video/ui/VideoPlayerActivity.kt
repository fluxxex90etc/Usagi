package org.draken.usagi.video.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.AndroidEntryPoint
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.SerializableVideo.Companion.serialize
import eu.kanade.tachiyomi.animesource.model.SerializableVideo.Companion.toVideoList
import eu.kanade.tachiyomi.animesource.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.draken.usagi.R
import org.draken.usagi.core.ui.BaseActivity
import org.draken.usagi.databinding.ActivityVideoPlayerBinding
import org.draken.usagi.video.data.VideoHistoryDao
import org.draken.usagi.video.data.VideoHistoryEntity
import org.draken.usagi.video.isFinishedPosition
import javax.inject.Inject

/**
 * Media3 video player for the video section (B5).
 *
 * Plays one [Video] from the list passed via [newIntent] (the whole list
 * travels as JSON so the quality can be switched in-player). The stream URL
 * and its HTTP headers come straight from the extension's [Video] — the host
 * just forwards them (Shiawase lesson: `Referer` must be the embed URL for
 * VidBasic/MyAsianTV; the extension already puts the right headers in
 * [Video.headers]). Subtitles come from [Video.subtitleTracks] and are
 * selectable through the PlayerView controller; a subtitle track that fails
 * to load never stops the video itself.
 *
 * Watch history is written here (B8): the position is saved every
 * [SAVE_INTERVAL_MS] while playing and once when the player is left, into
 * [VideoHistoryDao]; the resume position arrives via the intent
 * ([EXTRA_RESUME_POSITION]) and is applied on a fresh start. Rotation keeps
 * the current quality + position via `savedInstanceState`.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class VideoPlayerActivity : BaseActivity<ActivityVideoPlayerBinding>() {

	private var player: ExoPlayer? = null
	// Kept so each Video's headers can be applied before its MediaItem is
	// set (Media3 1.8.1 has no per-item headers on RequestMetadata).
	private var okHttpDataSourceFactory: OkHttpDataSource.Factory? = null
	private var videos: List<Video> = emptyList()
	private var currentIndex: Int = 0
	private var playbackPosition: Long = 0L
	private var playWhenReady: Boolean = true

	@Inject
	lateinit var historyDao: VideoHistoryDao

	// History identity for the playing episode (B8): carried by the intent
	// from the details screen. When absent (no episode context), nothing is
	// saved and playback simply starts at 0.
	private var historySourceId: Long = 0L
	private var historyAnimeUrl: String? = null
	private var historyAnimeTitle: String? = null
	private var historyAnimeThumbnail: String? = null
	private var historyEpisodeUrl: String? = null
	private var historyEpisodeName: String? = null
	private var historyEpisodeNumber: Float = 0f

	/** Last known episode length in ms (0 = unknown); kept across release. */
	private var playbackDurationMs: Long = 0L

	/** Own IO scope for history writes (no lifecycle-runtime-ktx in the app). */
	private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val saveHandler = Handler(Looper.getMainLooper())
	private val periodicSaveRunnable = Runnable {
		saveHistory()
		schedulePeriodicSave()
	}

	/** Current playback position in ms (what B8 saves to history). */
	val currentPositionMs: Long get() = player?.currentPosition ?: playbackPosition

	private val playerListener = object : Player.Listener {
		override fun onPlayerError(error: PlaybackException) {
			// Only surface the error when playback has actually stopped
			// (STATE_IDLE). A subtitle-only failure leaves the player
			// running, so it must not show an error or tear anything down.
			if (player?.playbackState == Player.STATE_IDLE) {
				Toast.makeText(
					this@VideoPlayerActivity,
					R.string.video_player_error,
					Toast.LENGTH_LONG,
				).show()
			}
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val json = intent.getStringExtra(EXTRA_VIDEOS).orEmpty()
		videos = if (json.isBlank()) emptyList() else json.toVideoList()
		currentIndex = savedInstanceState?.getInt(EXTRA_INDEX)
			?: intent.getIntExtra(EXTRA_INDEX, 0)
		playbackPosition = savedInstanceState?.getLong(EXTRA_POSITION)
			?: intent.getLongExtra(EXTRA_RESUME_POSITION, 0L)
		playWhenReady = savedInstanceState?.getBoolean(EXTRA_PLAY_WHEN_READY) ?: true
		historySourceId = intent.getLongExtra(EXTRA_SOURCE_ID, 0L)
		historyAnimeUrl = intent.getStringExtra(EXTRA_ANIME_URL)
		historyAnimeTitle = intent.getStringExtra(EXTRA_ANIME_TITLE)
		historyAnimeThumbnail = intent.getStringExtra(EXTRA_ANIME_THUMBNAIL)
		historyEpisodeUrl = intent.getStringExtra(EXTRA_EPISODE_URL)
		historyEpisodeName = intent.getStringExtra(EXTRA_EPISODE_NAME)
		historyEpisodeNumber = intent.getFloatExtra(EXTRA_EPISODE_NUMBER, 0f)
		val title = intent.getStringExtra(EXTRA_TITLE)
		val current = videos.getOrNull(currentIndex)
		if (current == null || !current.isPlayable()) {
			Toast.makeText(this, R.string.video_player_error, Toast.LENGTH_SHORT).show()
			finish()
			return
		}
		setContentView(ActivityVideoPlayerBinding.inflate(layoutInflater))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		this.title = title ?: current.displayLabel()
		viewBinding.playerView.setShowSubtitleButton(true)
	}

	override fun onStart() {
		super.onStart()
		initializePlayer()
		schedulePeriodicSave()
	}

	override fun onStop() {
		saveHandler.removeCallbacks(periodicSaveRunnable)
		releasePlayer()
		saveHistory()
		super.onStop()
	}

	override fun onDestroy() {
		saveHandler.removeCallbacks(periodicSaveRunnable)
		ioScope.cancel()
		super.onDestroy()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		outState.putLong(EXTRA_POSITION, currentPositionMs)
		outState.putInt(EXTRA_INDEX, currentIndex)
		outState.putBoolean(EXTRA_PLAY_WHEN_READY, player?.playWhenReady ?: playWhenReady)
		super.onSaveInstanceState(outState)
	}

	/**
	 * System bars (BaseActivity is edge-to-edge, mirrors DetailsActivity):
	 * keep the toolbar below the status bar and the player controller above
	 * the navigation bar. The insets are returned unconsumed.
	 */
	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		viewBinding.toolbar.updatePadding(top = barsInsets.top)
		viewBinding.playerView.updatePadding(bottom = barsInsets.bottom)
		return insets
	}

	override fun onCreateOptionsMenu(menu: Menu): Boolean {
		videos.forEachIndexed { index, video ->
			menu.add(MENU_GROUP_QUALITY, index, Menu.NONE, video.displayLabel()).apply {
				isCheckable = true
				isChecked = index == currentIndex
			}
		}
		menu.add(MENU_GROUP_ACTIONS, MENU_EXTERNAL, Menu.NONE, R.string.video_open_external)
		return true
	}

	override fun onPrepareOptionsMenu(menu: Menu): Boolean {
		videos.indices.forEach { index ->
			menu.findItem(index)?.isChecked = index == currentIndex
		}
		return super.onPrepareOptionsMenu(menu)
	}

	override fun onOptionsItemSelected(item: MenuItem): Boolean {
		return when {
			item.groupId == MENU_GROUP_QUALITY -> {
				switchQuality(item.itemId)
				true
			}
			item.itemId == MENU_EXTERNAL -> {
				openInExternalPlayer()
				true
			}
			else -> super.onOptionsItemSelected(item)
		}
	}

	private fun initializePlayer() {
		if (player != null) return
		val current = videos.getOrNull(currentIndex) ?: return
		val dataSourceFactory = OkHttpDataSource.Factory(
			OkHttpClient.Builder()
				.connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
				.readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
				.build(),
		)
		okHttpDataSourceFactory = dataSourceFactory
		val exoPlayer = ExoPlayer.Builder(this)
			.setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
			.build()
		exoPlayer.addListener(playerListener)
		viewBinding.playerView.player = exoPlayer
		applyVideoHeaders(current)
		exoPlayer.setMediaItem(buildMediaItem(current), playbackPosition)
		exoPlayer.prepare()
		exoPlayer.playWhenReady = playWhenReady
		player = exoPlayer
	}

	private fun releasePlayer() {
		val exoPlayer = player ?: return
		playbackPosition = exoPlayer.currentPosition
		playbackDurationMs = exoPlayer.duration.takeIf { it > 0 } ?: playbackDurationMs
		playWhenReady = exoPlayer.playWhenReady
		exoPlayer.removeListener(playerListener)
		exoPlayer.release()
		viewBinding.playerView.player = null
		player = null
	}

	/** Schedules the next periodic history save while the player is alive. */
	private fun schedulePeriodicSave() {
		if (player == null) return
		saveHandler.removeCallbacks(periodicSaveRunnable)
		saveHandler.postDelayed(periodicSaveRunnable, SAVE_INTERVAL_MS)
	}

	/**
	 * Writes the current watch position to [VideoHistoryDao] (B8).
	 *
	 * Called every [SAVE_INTERVAL_MS] while playing and once when the player
	 * is left ([onStop]). Best-effort: a failed write never interrupts
	 * playback. A position of 0 is not saved (opening an episode and leaving
	 * immediately creates no row); a position past
	 * `VIDEO_RESUME_END_FRACTION` of a known duration is saved as 0, marking
	 * the episode finished so the next open starts from the beginning.
	 */
	private fun saveHistory() {
		val episodeUrl = historyEpisodeUrl?.takeIf { it.isNotBlank() } ?: return
		val animeUrl = historyAnimeUrl?.takeIf { it.isNotBlank() } ?: return
		if (historySourceId == 0L) return
		val positionMs = currentPositionMs
		val durationMs = player?.duration?.takeIf { it > 0 } ?: playbackDurationMs
		if (durationMs > 0) playbackDurationMs = durationMs
		val finished = isFinishedPosition(positionMs, durationMs)
		val positionToSave = if (finished) 0L else positionMs
		if (positionToSave == 0L && !finished) return
		val now = System.currentTimeMillis()
		ioScope.launch {
			runCatching {
				val existing = historyDao.find(historySourceId, animeUrl, episodeUrl)
				historyDao.upsert(
					VideoHistoryEntity(
						sourceId = historySourceId,
						animeUrl = animeUrl,
						animeTitle = historyAnimeTitle.orEmpty(),
						animeThumbnail = historyAnimeThumbnail,
						episodeUrl = episodeUrl,
						episodeName = historyEpisodeName.orEmpty(),
						episodeNumber = historyEpisodeNumber,
						positionMs = positionToSave,
						durationMs = durationMs,
						createdAt = existing?.createdAt ?: now,
						updatedAt = now,
					),
				)
			}
		}
	}

	/** Switches quality, keeping the current position. */
	private fun switchQuality(index: Int) {
		if (index == currentIndex || index !in videos.indices) return
		val position = player?.currentPosition ?: playbackPosition
		currentIndex = index
		player?.let {
			applyVideoHeaders(videos[index])
			it.setMediaItem(buildMediaItem(videos[index]), position)
			it.prepare()
			it.playWhenReady = true
		}
		playbackPosition = position
		playWhenReady = true
		invalidateOptionsMenu()
	}

	/** Opens the current video in an external player (headers cannot be
	 * forwarded through ACTION_VIEW, so hosts that need a Referer may fail
	 * there — this is only a fallback). */
	private fun openInExternalPlayer() {
		val video = videos.getOrNull(currentIndex) ?: return
		val intent = Intent(Intent.ACTION_VIEW).apply {
			setDataAndType(video.videoUrl.toUri(), "video/*")
		}
		try {
			startActivity(Intent.createChooser(intent, getString(R.string.video_open_external)))
		} catch (_: ActivityNotFoundException) {
			Toast.makeText(this, R.string.video_no_external_player, Toast.LENGTH_SHORT).show()
		}
	}

	/**
	 * Applies a Video's HTTP headers to the OkHttp data source (Media3 1.8.1
	 * has no per-item headers on MediaItem.RequestMetadata, so headers ride
	 * on the data source as default request properties instead). Called
	 * before every setMediaItem, so a quality switch to another hoster picks
	 * up that Video's headers (e.g. the embed-URL Referer VidBasic needs).
	 */
	private fun applyVideoHeaders(video: Video) {
		val headers = video.headers?.toMultimap()
			?.entries
			?.associate { it.key to (it.value.firstOrNull().orEmpty()) }
			.orEmpty()
		okHttpDataSourceFactory?.setDefaultRequestProperties(headers)
	}

	private fun buildMediaItem(video: Video): MediaItem {
		val subtitles = video.subtitleTracks
			.filter { it.url.isNotBlank() }
			.mapIndexed { index, track ->
				MediaItem.SubtitleConfiguration.Builder(track.url.toUri())
					.setMimeType(subtitleMimeType(track.url))
					.setLanguage(track.lang.ifBlank { null })
					.setSelectionFlags(if (index == 0) C.SELECTION_FLAG_AUTOSELECT else 0)
					.build()
			}
		return MediaItem.Builder()
			.setUri(video.videoUrl)
			.setSubtitleConfigurations(subtitles)
			.build()
	}

	private fun subtitleMimeType(url: String): String {
		val path = url.substringBefore('?').substringBefore('#').lowercase()
		return when {
			path.endsWith(".vtt") -> MimeTypes.TEXT_VTT
			path.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
			path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
			else -> MimeTypes.TEXT_VTT
		}
	}

	private fun Video.isPlayable(): Boolean =
		videoUrl.isNotBlank() && videoUrl != "null"

	companion object {
		const val EXTRA_VIDEOS = "videos"
		const val EXTRA_INDEX = "selected_index"
		const val EXTRA_TITLE = "title"
		const val EXTRA_SOURCE_ID = "source_id"
		const val EXTRA_ANIME_URL = "anime_url"
		const val EXTRA_ANIME_TITLE = "anime_title"
		const val EXTRA_ANIME_THUMBNAIL = "anime_thumbnail"
		const val EXTRA_EPISODE_URL = "episode_url"
		const val EXTRA_EPISODE_NAME = "episode_name"
		const val EXTRA_EPISODE_NUMBER = "episode_number"
		const val EXTRA_RESUME_POSITION = "resume_position"
		private const val EXTRA_POSITION = "position"
		private const val EXTRA_PLAY_WHEN_READY = "play_when_ready"
		private const val SAVE_INTERVAL_MS = 15_000L
		private const val MENU_GROUP_QUALITY = 0
		private const val MENU_GROUP_ACTIONS = 1
		private const val MENU_EXTERNAL = 10000

		fun newIntent(
			context: Context,
			videos: List<Video>,
			selectedIndex: Int,
			title: String?,
			sourceId: Long = 0L,
			anime: SAnime? = null,
			episode: SEpisode? = null,
			resumePositionMs: Long = 0L,
		): Intent =
			Intent(context, VideoPlayerActivity::class.java)
				.putExtra(EXTRA_VIDEOS, videos.serialize())
				.putExtra(EXTRA_INDEX, selectedIndex)
				.putExtra(EXTRA_TITLE, title)
				.putExtra(EXTRA_SOURCE_ID, sourceId)
				.putExtra(EXTRA_ANIME_URL, anime?.url)
				.putExtra(EXTRA_ANIME_TITLE, anime?.title)
				.putExtra(EXTRA_ANIME_THUMBNAIL, anime?.thumbnail_url)
				.putExtra(EXTRA_EPISODE_URL, episode?.url)
				.putExtra(EXTRA_EPISODE_NAME, episode?.name)
				.putExtra(EXTRA_EPISODE_NUMBER, episode?.episode_number ?: 0f)
				.putExtra(EXTRA_RESUME_POSITION, resumePositionMs)
	}
}
