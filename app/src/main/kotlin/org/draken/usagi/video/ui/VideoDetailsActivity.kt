package org.draken.usagi.video.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import org.draken.usagi.R
import org.draken.usagi.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usagi.core.nav.router
import org.draken.usagi.core.ui.BaseActivity
import org.draken.usagi.core.ui.dialog.buildAlertDialog
import org.draken.usagi.core.util.ext.observe
import org.draken.usagi.core.util.ext.observeEvent
import org.draken.usagi.core.util.ext.textAndVisible
import org.draken.usagi.video.resumePositionMs
import org.draken.usagi.databinding.ActivityVideoDetailsBinding

/**
 * Anime details for the video section (B4). Mirrors
 * [org.draken.usagi.details.ui.DetailsActivity] in shape — cover, title,
 * synopsis, episode list — but only what the video section needs: a
 * favourite toggle backed by the B3 DAO, a resume hint per episode, and a
 * quality list dialog on episode tap (tapping a quality opens the B5 player).
 */
@AndroidEntryPoint
class VideoDetailsActivity : BaseActivity<ActivityVideoDetailsBinding>() {

	private val viewModel: VideoDetailsViewModel by viewModels()
	private var episodeAdapter: VideoEpisodeAdapter? = null
	private var lastEpisode: SEpisode? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityVideoDetailsBinding.inflate(layoutInflater))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		episodeAdapter = VideoEpisodeAdapter { episode ->
			lastEpisode = episode
			viewModel.loadVideos(episode)
		}
		with(viewBinding.recyclerViewEpisodes) {
			adapter = episodeAdapter
			layoutManager = LinearLayoutManager(this@VideoDetailsActivity)
			isNestedScrollingEnabled = false
		}
		episodeAdapter?.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
			override fun onChanged() = updateListState()
			override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = updateListState()
			override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = updateListState()
			override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = updateListState()
			override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) =
				updateListState()
		})
		viewBinding.buttonFavorite.setOnClickListener {
			viewModel.toggleFavourite()
		}
		viewModel.anime.observe(this, ::onAnimeChanged)
		viewModel.sourceName.observe(this) { name ->
			viewBinding.textViewSource.textAndVisible = name
		}
		viewModel.episodes.observe(this) { updateEpisodes() }
		viewModel.history.observe(this) { updateEpisodes() }
		viewModel.isFavourite.observe(this, ::onFavouriteChanged)
		viewModel.isLoading.observe(this, ::onLoadingChanged)
		viewModel.onError.observeEvent(
			this,
			SnackbarErrorObserver(viewBinding.scrollView, null),
		)
		viewModel.videosEvent.observeEvent(this, ::showVideosDialog)
	}

	override fun onResume() {
		super.onResume()
		// The player may have saved a new position while this was behind it.
		viewModel.refreshHistory()
	}

	override fun onDestroy() {
		episodeAdapter = null
		super.onDestroy()
	}

	/**
	 * System bars (BaseActivity is edge-to-edge, mirrors DetailsActivity):
	 * keep the toolbar below the status bar and the scroll content above the
	 * navigation bar. The insets are returned unconsumed.
	 */
	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		viewBinding.toolbar.updatePadding(top = barsInsets.top)
		viewBinding.scrollView.updatePadding(bottom = barsInsets.bottom)
		return insets
	}

	private fun onAnimeChanged(anime: SAnime?) {
		anime ?: return
		title = anime.title
		with(viewBinding) {
			textViewTitle.text = anime.title
			textViewStatus.textAndVisible = statusLabel(anime.status)
			textViewGenre.textAndVisible = anime.getGenres()?.joinToString(" • ")
			textViewDescription.textAndVisible = anime.description?.ifBlank { null }
			imageViewCover.setImageAsync(anime.thumbnail_url)
		}
	}

	private fun onFavouriteChanged(isFavourite: Boolean) {
		viewBinding.buttonFavorite.apply {
			setText(if (isFavourite) R.string.video_favourited else R.string.add_to_favourites)
			setIconResource(if (isFavourite) R.drawable.ic_heart else R.drawable.ic_heart_outline)
		}
	}

	private fun onLoadingChanged(isLoading: Boolean) = updateListState()

	/** Empty/loading state, driven by the adapter's applied item count. */
	private fun updateListState() {
		val isEmpty = (episodeAdapter?.itemCount ?: 0) == 0
		val isLoading = viewModel.isLoading.value
		with(viewBinding) {
			progressBar.isVisible = isLoading && isEmpty
			textViewEmpty.isVisible = !isLoading && isEmpty
		}
	}

	private fun updateEpisodes() {
		val historyByUrl = viewModel.history.value.associateBy { it.episodeUrl }
		episodeAdapter?.submitList(
			viewModel.episodes.value.map { episode ->
				VideoEpisodeItem(episode, historyByUrl[episode.url])
			},
		)
	}

	/**
	 * Quality/hosters list for the tapped episode (B4 proof that
	 * [VideoDetailsViewModel.loadVideos] works end-to-end). Tapping a quality
	 * opens the B5 player with the whole list so the quality can be switched
	 * in-player. Videos without a playable URL are left out of the list.
	 */
	private fun showVideosDialog(videos: List<Video>) {
		val playable = videos.filter { it.videoUrl.isNotBlank() && it.videoUrl != "null" }
		if (playable.isEmpty()) {
			Toast.makeText(this, R.string.video_no_videos, Toast.LENGTH_SHORT).show()
			return
		}
		val episode = lastEpisode
		val resumePositionMs = episode?.let { ep ->
			viewModel.history.value.find { it.episodeUrl == ep.url }?.resumePositionMs() ?: 0L
		} ?: 0L
		buildAlertDialog(this) {
			setTitle(R.string.video_choose_quality)
			setItems(playable.map { it.displayLabel() }.toTypedArray()) { _, which ->
				router.openVideoPlayer(
					playable,
					which,
					episode?.name,
					viewModel.sourceId,
					viewModel.anime.value,
					episode,
					resumePositionMs,
				)
			}
			setNegativeButton(R.string.close, null)
		}.show()
	}

	private fun statusLabel(status: Int): String = when (status) {
		SAnime.ONGOING -> getString(R.string.video_status_ongoing)
		SAnime.COMPLETED -> getString(R.string.video_status_completed)
		SAnime.LICENSED -> getString(R.string.video_status_licensed)
		SAnime.PUBLISHING_FINISHED -> getString(R.string.video_status_publishing_finished)
		SAnime.CANCELLED -> getString(R.string.video_status_cancelled)
		SAnime.ON_HIATUS -> getString(R.string.video_status_on_hiatus)
		else -> getString(R.string.video_status_unknown)
	}

	companion object {
		const val EXTRA_SOURCE_ID = "source_id"
		const val EXTRA_ANIME = "anime"

		fun newIntent(context: Context, sourceId: Long, anime: SAnime): Intent =
			Intent(context, VideoDetailsActivity::class.java)
				.putExtra(EXTRA_SOURCE_ID, sourceId)
				.putExtra(EXTRA_ANIME, anime)
	}
}
