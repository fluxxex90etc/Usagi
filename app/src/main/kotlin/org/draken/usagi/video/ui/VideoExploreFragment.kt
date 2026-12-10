package org.draken.usagi.video.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import eu.kanade.tachiyomi.animesource.model.SAnime
import org.draken.usagi.R
import org.draken.usagi.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usagi.core.nav.router
import org.draken.usagi.core.ui.BaseFragment
import org.draken.usagi.core.ui.util.RecyclerViewOwner
import org.draken.usagi.core.ui.util.SpanSizeResolver
import org.draken.usagi.core.util.ext.addMenuProvider
import org.draken.usagi.core.util.ext.consumeAllSystemBarsInsets
import org.draken.usagi.core.util.ext.observe
import org.draken.usagi.core.util.ext.observeEvent
import org.draken.usagi.core.util.ext.systemBarsInsets
import org.draken.usagi.databinding.FragmentVideoExploreBinding
import org.draken.usagi.list.ui.adapter.TypedListSpacingDecoration
import org.draken.usagi.video.LoadedAnimeSource
import org.draken.usagi.video.data.VideoHistoryEntity

/**
 * Browse video sources (B4). Mirrors [org.draken.usagi.explore.ui.ExploreFragment]:
 * a source picker, a cover grid fed by [VideoExploreViewModel], toolbar search,
 * endless scroll. Tapping a title opens [VideoDetailsActivity].
 *
 * Shown as the NONTON bottom-nav tab (B6) in MainActivity.
 */
@AndroidEntryPoint
class VideoExploreFragment :
	BaseFragment<FragmentVideoExploreBinding>(),
	RecyclerViewOwner {

	private val viewModel by viewModels<VideoExploreViewModel>()
	private var adapter: VideoAnimeAdapter? = null
	private var historyAdapter: VideoHistoryAdapter? = null
	private var spanSizeResolver: SpanSizeResolver? = null

	/** Re-tapping the NONTON tab scrolls the grid to top (B9, mirrors ExploreFragment). */
	override val recyclerView: RecyclerView?
		get() = viewBinding?.recyclerView

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	): FragmentVideoExploreBinding = FragmentVideoExploreBinding.inflate(inflater, container, false)

	override fun onViewBindingCreated(
		binding: FragmentVideoExploreBinding,
		savedInstanceState: Bundle?,
	) {
		super.onViewBindingCreated(binding, savedInstanceState)
		adapter = VideoAnimeAdapter { anime ->
			val selected = viewModel.selectedSource.value ?: return@VideoAnimeAdapter
			router.openVideoDetails(selected.source.id, anime)
		}
		with(binding.recyclerView) {
			adapter = this@VideoExploreFragment.adapter
			setHasFixedSize(true)
			layoutManager = GridLayoutManager(requireContext(), GRID_SPAN_COUNT)
			spanSizeResolver = SpanSizeResolver(
				this,
				resources.getDimensionPixelSize(R.dimen.explore_grid_width),
			).also { it.attach() }
			addItemDecoration(TypedListSpacingDecoration(context, false))
			addOnScrollListener(object : RecyclerView.OnScrollListener() {
				override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
					val layoutManager = recyclerView.layoutManager as? GridLayoutManager ?: return
					val itemCount = adapter?.itemCount ?: 0
					if (layoutManager.findLastVisibleItemPosition() >= itemCount - LOAD_MORE_THRESHOLD) {
						viewModel.loadMore()
					}
				}
			})
		}
		historyAdapter = VideoHistoryAdapter { row ->
			router.openVideoDetails(row.sourceId, row.toAnime())
		}
		with(binding.recyclerViewContinue) {
			adapter = this@VideoExploreFragment.historyAdapter
			setHasFixedSize(true)
			layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
		}
		viewModel.continueWatching.observe(viewLifecycleOwner) { rows ->
			historyAdapter?.submitList(rows)
			viewBinding?.layoutContinueWatching?.isVisible = rows.isNotEmpty()
		}
		binding.spinnerSource.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
			override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
				val selected = viewModel.sources.value.getOrNull(position) ?: return
				if (viewModel.selectedSource.value?.source?.id != selected.source.id) {
					viewModel.selectSource(selected)
				}
			}

			override fun onNothingSelected(parent: AdapterView<*>) = Unit
		}
		addMenuProvider(VideoExploreMenuProvider(viewModel::search) { router.openVideoExtensions() })
		viewModel.sources.observe(viewLifecycleOwner, ::onSourcesChanged)
		viewModel.animes.observe(viewLifecycleOwner) { animes ->
			adapter?.submitList(animes)
			updateEmptyState()
		}
		viewModel.isLoading.observe(viewLifecycleOwner) { updateEmptyState() }
		viewModel.onError.observeEvent(
			viewLifecycleOwner,
			SnackbarErrorObserver(binding.recyclerView, this),
		)
	}

	override fun onResume() {
		super.onResume()
		// B7: re-read the source list when coming back from the extensions
		// screen — a newly installed extension appears without restarting.
		viewModel.loadSources()
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val barsInsets = insets.systemBarsInsets
		val basePadding = v.resources.getDimensionPixelOffset(R.dimen.list_spacing_normal)
		viewBinding?.recyclerView?.setPadding(
			// left =
			barsInsets.left + basePadding,
			// top =
			basePadding,
			// right =
			barsInsets.right + basePadding,
			// bottom =
			barsInsets.bottom + basePadding,
		)
		return insets.consumeAllSystemBarsInsets()
	}

	override fun onDestroyView() {
		spanSizeResolver?.detach()
		spanSizeResolver = null
		adapter = null
		historyAdapter = null
		super.onDestroyView()
	}

	/** Minimal [SAnime] seed from a history row; details reload from the source. */
	private fun VideoHistoryEntity.toAnime(): SAnime = SAnime.create().apply {
		url = animeUrl
		title = animeTitle
		thumbnail_url = animeThumbnail
	}

	private fun onSourcesChanged(sources: List<LoadedAnimeSource>) {
		val binding = viewBinding ?: return
		val names = sources.map { "${it.source.name} (${it.source.lang})" }
		val spinnerAdapter = ArrayAdapter(
			requireContext(),
			android.R.layout.simple_spinner_item,
			names,
		).apply {
			setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
		}
		binding.spinnerSource.adapter = spinnerAdapter
		val selectedId = viewModel.selectedSource.value?.source?.id
		val index = sources.indexOfFirst { it.source.id == selectedId }.takeIf { it >= 0 } ?: 0
		binding.spinnerSource.setSelection(index, false)
		updateEmptyState()
	}

	private fun updateEmptyState() {
		val binding = viewBinding ?: return
		val isLoading = viewModel.isLoading.value
		val isEmpty = viewModel.animes.value.isEmpty()
		binding.progressBar.isVisible = isLoading && isEmpty
		binding.textViewEmpty.isVisible = !isLoading && isEmpty
		if (binding.textViewEmpty.isVisible) {
			binding.textViewEmpty.text = getString(
				if (viewModel.sources.value.isEmpty()) {
					R.string.video_no_sources_text
				} else {
					R.string.video_no_results
				},
			)
		}
	}

	companion object {
		/** Starting span count; [SpanSizeResolver] adjusts it to the screen width. */
		private const val GRID_SPAN_COUNT = 3

		/** Load the next page when this many items are left below the viewport. */
		private const val LOAD_MORE_THRESHOLD = 6
	}
}
