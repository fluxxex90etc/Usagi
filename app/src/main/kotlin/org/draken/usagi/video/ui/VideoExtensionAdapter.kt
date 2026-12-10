package org.draken.usagi.video.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.draken.usagi.R
import org.draken.usagi.core.util.ext.textAndVisible
import org.draken.usagi.databinding.ItemVideoExtensionBinding

/**
 * Extension list for [VideoExtensionsActivity] (B7): name + version / lang /
 * sources on the left, an Install / Update / Installed button on the right.
 */
class VideoExtensionAdapter(
	private val onInstallClick: (VideoExtensionItem) -> Unit,
) : ListAdapter<VideoExtensionItem, VideoExtensionAdapter.ViewHolder>(DIFF_CALLBACK) {

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val binding = ItemVideoExtensionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
		return ViewHolder(binding)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		holder.bind(getItem(position))
	}

	inner class ViewHolder(
		private val binding: ItemVideoExtensionBinding,
	) : RecyclerView.ViewHolder(binding.root) {

		init {
			binding.buttonAction.setOnClickListener {
				val position = bindingAdapterPosition
				if (position != RecyclerView.NO_POSITION) {
					onInstallClick(getItem(position))
				}
			}
		}

		fun bind(item: VideoExtensionItem) {
			val context = binding.root.context
			val entry = item.entry
			binding.textViewTitle.text = entry.name
			val subtitle = buildString {
				if (entry.version.isNotBlank()) append("v${entry.version}")
				if (entry.lang.isNotBlank()) {
					if (isNotEmpty()) append(" • ")
					append(entry.lang)
				}
				if (entry.sourceNames.isNotEmpty()) {
					if (isNotEmpty()) append(" • ")
					append(entry.sourceNames.joinToString(", "))
				}
				if (entry.nsfw) {
					if (isNotEmpty()) append(" • ")
					append(context.getString(R.string.video_extensions_nsfw))
				}
			}
			binding.textViewDescription.textAndVisible = subtitle.ifBlank { null }
			binding.buttonAction.apply {
				when (item.state) {
					VideoExtensionState.NOT_INSTALLED -> {
						setText(R.string.video_extensions_install)
						isEnabled = true
					}

					VideoExtensionState.UPDATE_AVAILABLE -> {
						setText(R.string.video_extensions_update)
						isEnabled = true
					}

					VideoExtensionState.INSTALLED -> {
						setText(R.string.video_extensions_installed)
						isEnabled = false
					}

					VideoExtensionState.DOWNLOADING -> {
						setText(R.string.video_extensions_downloading)
						isEnabled = false
					}
				}
			}
		}
	}

	companion object {
		private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<VideoExtensionItem>() {
			override fun areItemsTheSame(oldItem: VideoExtensionItem, newItem: VideoExtensionItem): Boolean =
				oldItem.entry.pkg == newItem.entry.pkg

			override fun areContentsTheSame(oldItem: VideoExtensionItem, newItem: VideoExtensionItem): Boolean =
				oldItem == newItem
		}
	}
}
