package org.draken.usagi.video.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.draken.usagi.databinding.ItemVideoHistoryBinding
import org.draken.usagi.video.data.VideoHistoryEntity

/**
 * Horizontal "Continue watching" rows for [VideoExploreFragment] (B9).
 * Each row shows the anime cover, its title and the watched episode with
 * the resume percent; tapping it opens the anime's details screen, where
 * the episode's "Resume • N%" hint (B8) takes over.
 */
class VideoHistoryAdapter(
	private val onClick: (VideoHistoryEntity) -> Unit,
) : ListAdapter<VideoHistoryEntity, VideoHistoryAdapter.ViewHolder>(DIFF_CALLBACK) {

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val binding = ItemVideoHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
		return ViewHolder(binding)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		holder.bind(getItem(position))
	}

	inner class ViewHolder(
		private val binding: ItemVideoHistoryBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		init {
			binding.root.setOnClickListener {
				val position = bindingAdapterPosition
				if (position != RecyclerView.NO_POSITION) {
					onClick(getItem(position))
				}
			}
		}

		fun bind(row: VideoHistoryEntity) {
			binding.imageViewCover.setImageAsync(row.animeThumbnail)
			binding.textViewTitle.text = row.animeTitle
			binding.textViewEpisode.text = if (row.durationMs > 0) {
				"${row.episodeName} • ${row.positionMs * 100 / row.durationMs}%"
			} else {
				row.episodeName
			}
		}
	}

	companion object {
		private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<VideoHistoryEntity>() {
			override fun areItemsTheSame(oldItem: VideoHistoryEntity, newItem: VideoHistoryEntity): Boolean =
				oldItem.sourceId == newItem.sourceId &&
					oldItem.animeUrl == newItem.animeUrl &&
					oldItem.episodeUrl == newItem.episodeUrl

			override fun areContentsTheSame(oldItem: VideoHistoryEntity, newItem: VideoHistoryEntity): Boolean =
				oldItem == newItem
		}
	}
}
