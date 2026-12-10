package org.draken.usagi.video.ui

import android.content.Intent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.draken.usagi.core.ui.BaseViewModel
import org.draken.usagi.core.util.ext.EventFlow
import org.draken.usagi.core.util.ext.MutableEventFlow
import org.draken.usagi.core.util.ext.call
import org.draken.usagi.video.RepoExtensionEntry
import org.draken.usagi.video.VideoExtensionManager
import org.draken.usagi.video.VideoExtensionRepo
import java.io.File
import javax.inject.Inject

/** One row in the extensions list: a repo entry plus its install state. */
data class VideoExtensionItem(
	val entry: RepoExtensionEntry,
	val installedCode: Long?,
	val state: VideoExtensionState,
)

enum class VideoExtensionState {
	NOT_INSTALLED,
	INSTALLED,
	UPDATE_AVAILABLE,
	DOWNLOADING,
}

/** The downloaded APK, ready for the activity to fire the install intent. */
data class VideoInstallReady(
	val item: VideoExtensionItem,
	val apkFile: File,
)

/**
 * Video extensions screen state (B7).
 *
 * The list merges the repo index ([VideoExtensionRepo.fetchEntries]) with
 * the installed state from the PackageManager, so an extension installed
 * outside the app still shows as installed, and a repo version newer than
 * the installed one offers an update. Installs download the APK and emit
 * [installReady] — the activity owns the install intent because it needs
 * an Activity context. Errors surface through [BaseViewModel.onError].
 */
@HiltViewModel
class VideoExtensionsViewModel @Inject constructor(
	private val repo: VideoExtensionRepo,
	private val extensionManager: VideoExtensionManager,
) : BaseViewModel() {

	private val _extensions = MutableStateFlow<List<VideoExtensionItem>>(emptyList())
	val extensions: StateFlow<List<VideoExtensionItem>> = _extensions.asStateFlow()

	private val _installReady = MutableEventFlow<VideoInstallReady>()
	val installReady: EventFlow<VideoInstallReady> get() = _installReady

	init {
		refresh()
	}

	/** Re-fetches the repo index and merges it with the installed state. */
	fun refresh() {
		launchLoadingJob(Dispatchers.IO) {
			_extensions.value = loadItems()
		}
	}

	/** Adds a repo URL, then reloads the list. Bad URLs surface via onError. */
	fun addRepo(url: String) {
		launchLoadingJob(Dispatchers.IO) {
			repo.addRepoUrl(url)
			_extensions.value = loadItems()
		}
	}

	/** Downloads the APK, then asks the activity to fire the install intent. */
	fun install(item: VideoExtensionItem) {
		if (item.state == VideoExtensionState.DOWNLOADING) return
		setState(item.entry.pkg, VideoExtensionState.DOWNLOADING)
		launchJob(Dispatchers.IO) {
			try {
				val file = repo.downloadApk(item.entry)
				setState(item.entry.pkg, stateFor(item.entry, item.installedCode))
				_installReady.call(VideoInstallReady(item, file))
			} catch (e: Exception) {
				setState(item.entry.pkg, stateFor(item.entry, item.installedCode))
				throw e
			}
		}
	}

	/** System install intent for a downloaded APK. */
	fun installIntent(apkFile: File): Intent = repo.createInstallIntent(apkFile)

	/**
	 * Called when the activity comes back from the system installer: re-scans
	 * installed extensions so the new source is visible on the NONTON tab
	 * without restarting the app, then refreshes the installed states.
	 */
	fun onInstallReturned() {
		launchJob(Dispatchers.IO) {
			extensionManager.reload()
			_extensions.value = _extensions.value.map { item ->
				val installed = repo.installedCode(item.entry.pkg)
				item.copy(installedCode = installed, state = stateFor(item.entry, installed))
			}
		}
	}

	private suspend fun loadItems(): List<VideoExtensionItem> =
		repo.fetchEntries().map { entry ->
			val installed = repo.installedCode(entry.pkg)
			VideoExtensionItem(entry, installed, stateFor(entry, installed))
		}

	private fun stateFor(entry: RepoExtensionEntry, installedCode: Long?): VideoExtensionState =
		when {
			installedCode == null -> VideoExtensionState.NOT_INSTALLED
			entry.code > installedCode -> VideoExtensionState.UPDATE_AVAILABLE
			else -> VideoExtensionState.INSTALLED
		}

	private fun setState(pkg: String, state: VideoExtensionState) {
		_extensions.value = _extensions.value.map { item ->
			if (item.entry.pkg == pkg) item.copy(state = state) else item
		}
	}
}
