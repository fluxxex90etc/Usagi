package org.draken.usagi.video.ui

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.appcompat.widget.SearchView
import androidx.core.view.MenuProvider
import org.draken.usagi.R

/**
 * Toolbar menu for [VideoExploreFragment]: a single search action (B4).
 * Submitting a query calls [onSearchSubmit]; live filtering is intentionally
 * not done — every keystroke would hit the source's network search.
 */
class VideoExploreMenuProvider(
	private val onSearchSubmit: (String) -> Unit,
) : MenuProvider {

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_video_explore, menu)
		val searchView = menu.findItem(R.id.action_search)?.actionView as? SearchView ?: return
		searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
			override fun onQueryTextSubmit(query: String?): Boolean {
				onSearchSubmit(query.orEmpty())
				searchView.clearFocus()
				return true
			}

			override fun onQueryTextChange(newText: String?): Boolean = false
		})
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false
}
