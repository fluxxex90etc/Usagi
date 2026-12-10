package org.draken.usagi.video.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usagi.R
import org.draken.usagi.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usagi.core.ui.BaseActivity
import org.draken.usagi.core.ui.dialog.buildAlertDialog
import org.draken.usagi.core.util.ext.observe
import org.draken.usagi.core.util.ext.observeEvent
import org.draken.usagi.databinding.ActivityVideoExtensionsBinding

/**
 * Video extensions installer (B7). Lists the extensions from Floppa's
 * shiawase-anime-repo (plus any repo added via the menu), downloads the APK
 * and hands it to the system installer. Installed state is read from the
 * PackageManager, so an extension installed outside the app shows as
 * installed too. Coming back from the installer reloads the sources, so a
 * new source appears on the NONTON tab without restarting the app.
 */
@AndroidEntryPoint
class VideoExtensionsActivity : BaseActivity<ActivityVideoExtensionsBinding>() {

	private val viewModel: VideoExtensionsViewModel by viewModels()
	private var adapter: VideoExtensionAdapter? = null
	private var pendingInstallPkg: String? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityVideoExtensionsBinding.inflate(layoutInflater))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		title = getString(R.string.video_extensions)
		adapter = VideoExtensionAdapter { item -> viewModel.install(item) }
		with(viewBinding.recyclerView) {
			adapter = this@VideoExtensionsActivity.adapter
			layoutManager = LinearLayoutManager(this@VideoExtensionsActivity)
			setHasFixedSize(true)
		}
		viewModel.extensions.observe(this) { items ->
			adapter?.submitList(items)
			updateEmptyState()
		}
		viewModel.isLoading.observe(this) { updateEmptyState() }
		viewModel.onError.observeEvent(
			this,
			SnackbarErrorObserver(viewBinding.recyclerView, null),
		)
		viewModel.installReady.observeEvent(this, ::onInstallReady)
	}

	override fun onResume() {
		super.onResume()
		pendingInstallPkg?.let {
			pendingInstallPkg = null
			viewModel.onInstallReturned()
		}
	}

	override fun onDestroy() {
		adapter = null
		super.onDestroy()
	}

	override fun onCreateOptionsMenu(menu: Menu): Boolean {
		menu.add(Menu.NONE, MENU_REFRESH, Menu.NONE, R.string.video_extensions_refresh)
		menu.add(Menu.NONE, MENU_ADD_REPO, Menu.NONE, R.string.video_extensions_add_repo)
		return true
	}

	override fun onOptionsItemSelected(item: MenuItem): Boolean {
		return when (item.itemId) {
			MENU_REFRESH -> {
				viewModel.refresh()
				true
			}

			MENU_ADD_REPO -> {
				showAddRepoDialog()
				true
			}

			else -> super.onOptionsItemSelected(item)
		}
	}

	/**
	 * System bars (BaseActivity is edge-to-edge, mirrors VideoDetailsActivity):
	 * keep the toolbar below the status bar and the list above the navigation bar.
	 */
	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		viewBinding.toolbar.updatePadding(top = barsInsets.top)
		viewBinding.recyclerView.updatePadding(bottom = barsInsets.bottom)
		return insets
	}

	private fun updateEmptyState() {
		val isEmpty = (adapter?.itemCount ?: 0) == 0
		val isLoading = viewModel.isLoading.value
		with(viewBinding) {
			progressBar.isVisible = isLoading && isEmpty
			textViewEmpty.isVisible = !isLoading && isEmpty
		}
	}

	private fun onInstallReady(ready: VideoInstallReady) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
			Toast.makeText(this, R.string.video_extensions_allow_install, Toast.LENGTH_LONG).show()
			startActivity(
				Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()),
			)
			return
		}
		pendingInstallPkg = ready.item.entry.pkg
		startActivity(viewModel.installIntent(ready.apkFile))
	}

	private fun showAddRepoDialog() {
		val input = AppCompatEditText(this).apply {
			hint = getString(R.string.video_extensions_repo_url_hint)
			inputType = InputType.TYPE_TEXT_VARIATION_URI
			setSingleLine()
		}
		val margin = resources.getDimensionPixelSize(R.dimen.margin_normal)
		val container = FrameLayout(this).apply {
			setPadding(margin, margin / 2, margin, 0)
			addView(
				input,
				FrameLayout.LayoutParams(
					FrameLayout.LayoutParams.MATCH_PARENT,
					FrameLayout.LayoutParams.WRAP_CONTENT,
				),
			)
		}
		buildAlertDialog(this) {
			setTitle(R.string.video_extensions_add_repo)
			setView(container)
			setPositiveButton(R.string.add) { _, _ ->
				viewModel.addRepo(input.text?.toString().orEmpty())
			}
			setNegativeButton(R.string.close, null)
		}.show()
	}

	companion object {
		private const val MENU_REFRESH = 1
		private const val MENU_ADD_REPO = 2
	}
}
