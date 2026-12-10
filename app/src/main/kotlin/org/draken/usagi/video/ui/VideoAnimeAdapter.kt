package org.draken.usagi.video.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import eu.kanade.tachiyomi.animesource.model.SAnime
import org.draken.usagi.databinding.ItemVideoAnimeBinding

/**
 * Grid of anime covers for [VideoExploreFragment] (B4).
 * Covers load through [org.draken.usagi.image.ui.CoverImageView], the same
 * view the manga grid uses, so aspect ratio and placeholders match.
 */
class VideoAnimeAdapter(
	private val onClick: (SAnime) -> Unit,
) : ListAdapter<SAnime, VideoAnimeAdapter.ViewHolder>(DIFF_CALLBACK) {

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val binding = ItemVideoAnimeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
		return ViewHolder(binding)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		holder.bind(getItem(position))
	}

	inner class ViewHolder(
		private val binding: ItemVideoAnimeBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		init {
			binding.root.setOnClickListener {
				val position = bindingAdapterPosition
				if (position != RecyclerView.NO_POSITION) {
					onClick(getItem(position))
				}
			}
		}

		fun bind(anime: SAnime) {
			binding.imageViewCover.setImageAsync(anime.thumbnail_url)
			binding.textViewTitle.text = anime.title
		}
	}

	companion object {
		private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<SAnime>() {
			override fun areItemsTheSame(oldItem: SAnime, newItem: SAnime): Boolean =
				oldItem.url == newItem.url

			override fun areContentsTheSame(oldItem: SAnime, newItem: SAnime): Boolean =
				oldItem.title == newItem.title && oldItem.thumbnail_url == newItem.thumbnail_url
		}
	}
}
