package org.draken.usagi.video.ui

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import eu.kanade.tachiyomi.animesource.model.SEpisode
import org.draken.usagi.R
import org.draken.usagi.core.util.ext.textAndVisible
import org.draken.usagi.databinding.ItemVideoEpisodeBinding
import org.draken.usagi.video.data.VideoHistoryEntity
import org.draken.usagi.video.isResumable
import java.util.Date

/** One episode row: the episode plus its watched row, if any (B4). */
data class VideoEpisodeItem(
	val episode: SEpisode,
	val history: VideoHistoryEntity?,
)

/**
 * Episode list for [VideoDetailsActivity] (B4).
 *
 * The subtitle is a light resume indicator (B8): "Resume • 42%" when the
 * episode was watched part-way (see [isResumable] for the thresholds),
 * otherwise the upload date or the scanlator, when the source provides one.
 */
class VideoEpisodeAdapter(
	private val onClick: (SEpisode) -> Unit,
) : ListAdapter<VideoEpisodeItem, VideoEpisodeAdapter.ViewHolder>(DIFF_CALLBACK) {

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val binding = ItemVideoEpisodeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
		return ViewHolder(binding)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		holder.bind(getItem(position))
	}

	inner class ViewHolder(
		private val binding: ItemVideoEpisodeBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		init {
			binding.root.setOnClickListener {
				val position = bindingAdapterPosition
				if (position != RecyclerView.NO_POSITION) {
					onClick(getItem(position).episode)
				}
			}
		}

		fun bind(item: VideoEpisodeItem) {
			val context = binding.root.context
			binding.textViewTitle.text = item.episode.name
			val history = item.history
			binding.textViewDescription.textAndVisible = when {
				history != null && history.isResumable() -> {
					val percent = if (history.durationMs > 0) {
						(history.positionMs * 100 / history.durationMs).toInt()
					} else {
						null
					}
					if (percent != null) {
						context.getString(R.string.video_resume_percent, percent)
					} else {
						context.getString(R.string.video_resume)
					}
				}

				item.episode.date_upload > 0 -> DateFormat.getDateFormat(context)
					.format(Date(item.episode.date_upload))

				!item.episode.scanlator.isNullOrBlank() -> item.episode.scanlator

				else -> null
			}
		}
	}

	companion object {
		private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<VideoEpisodeItem>() {
			override fun areItemsTheSame(oldItem: VideoEpisodeItem, newItem: VideoEpisodeItem): Boolean =
				oldItem.episode.url == newItem.episode.url

			override fun areContentsTheSame(oldItem: VideoEpisodeItem, newItem: VideoEpisodeItem): Boolean =
				oldItem == newItem
		}
	}
}
