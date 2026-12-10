package org.draken.usagi.video

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import org.draken.usagi.BuildConfig
import org.draken.usagi.R
import org.draken.usagi.core.network.BaseHttpClient
import org.json.JSONArray
import tsuki.util.await
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** One extension listed by an Aniyomi repo index (`index.min.json`). */
data class RepoExtensionEntry(
	val name: String,
	val pkg: String,
	val apkFileName: String,
	val lang: String,
	val code: Long,
	val version: String,
	val nsfw: Boolean,
	val sourceNames: List<String>,
	val apkUrl: String,
)

/**
 * Fetches Aniyomi extension repos and installs their APKs (B7).
 *
 * The repo list is pre-seeded with Floppa's own `shiawase-anime-repo` and
 * stored in SharedPreferences, so more repos can be added from the
 * extensions screen. An index is a JSON array of
 * `{name, pkg, apk, lang, code, version, nsfw, sources[]}` — there is no
 * icon field in this repo's index (verified 2026-12-10), so the list shows
 * text only. APKs are assumed to sit in an `apk/` folder next to the index
 * file, the Aniyomi repo convention
 * (e.g. `.../repo/apk/aniyomi-id.anichin-v14.2.apk`).
 *
 * Installs go through the system installer ([createInstallIntent]), the
 * same shape the app updater uses — no custom PackageInstaller session.
 */
@Singleton
class VideoExtensionRepo @Inject constructor(
	@BaseHttpClient private val okHttp: OkHttpClient,
	@ApplicationContext private val context: Context,
) {

	companion object {
		/** Floppa's own repo (B7 brief: "pakai repo punya saya yang kemarin aja"). */
		const val DEFAULT_REPO_URL =
			"https://raw.githubusercontent.com/fluxxex90etc/shiawase-anime-repo/repo/index.min.json"

		private const val PREFS_REPOS = "video_extension_repos"
		private const val KEY_REPO_URLS = "repo_urls"
		private const val MIME_APK = "application/vnd.android.package-archive"
		private const val DOWNLOAD_DIR = "video-extensions"

		/**
		 * Never offered for install: Sanka was dropped by Floppa
		 * ("Sanka lupakan saja", 2026-11-29) and the MovieBox fix is blocked
		 * (2026-11-29). They stay in the repo index, they just never get an
		 * Install button here.
		 */
		private val BLOCKED_PACKAGES = setOf(
			"eu.kanade.tachiyomi.animeextension.id.sanka",
			"eu.kanade.tachiyomi.animeextension.id.moviebox",
		)
	}

	private val prefs by lazy {
		context.getSharedPreferences(PREFS_REPOS, Context.MODE_PRIVATE)
	}

	fun repoUrls(): Set<String> =
		prefs.getStringSet(KEY_REPO_URLS, null) ?: setOf(DEFAULT_REPO_URL)

	/** Adds a repo URL (validated) and persists it. Throws on a bad URL. */
	fun addRepoUrl(rawUrl: String) {
		val url = rawUrl.trim()
		if (!url.startsWith("http://") && !url.startsWith("https://")) {
			throw IllegalArgumentException(context.getString(R.string.video_extensions_invalid_repo_url))
		}
		prefs.edit().putStringSet(KEY_REPO_URLS, repoUrls() + url).apply()
	}

	/** All extensions from all known repos, merged by package (newest code wins). */
	suspend fun fetchEntries(): List<RepoExtensionEntry> {
		val merged = linkedMapOf<String, RepoExtensionEntry>()
		var lastError: Exception? = null
		for (url in repoUrls()) {
			runCatching { fetchRepo(url) }.onSuccess { entries ->
				for (entry in entries) {
					val prev = merged[entry.pkg]
					if (prev == null || entry.code > prev.code) {
						merged[entry.pkg] = entry
					}
				}
			}.onFailure {
				lastError = it as? Exception ?: Exception(it)
			}
		}
		if (merged.isEmpty()) {
			throw lastError ?: IOException("Empty extension repo")
		}
		return merged.values
			.filter { it.pkg !in BLOCKED_PACKAGES }
			.sortedBy { it.name }
	}

	/** Installed versionCode of a package, or null if it is not installed. */
	@Suppress("DEPRECATION")
	fun installedCode(pkg: String): Long? {
		val pm = context.packageManager
		val info = runCatching {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
				pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
			} else {
				pm.getPackageInfo(pkg, 0)
			}
		}.getOrNull() ?: return null
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			info.longVersionCode
		} else {
			@Suppress("DEPRECATION")
			info.versionCode.toLong()
		}
	}

	/** Downloads an extension APK into the app cache dir. */
	suspend fun downloadApk(entry: RepoExtensionEntry): File = withContext(Dispatchers.IO) {
		val dir = File(context.cacheDir, DOWNLOAD_DIR).apply { mkdirs() }
		val file = File(dir, "${entry.pkg}-${entry.code}.apk")
		val request = Request.Builder().get().url(entry.apkUrl).build()
		okHttp.newCall(request).await().use { response ->
			if (!response.isSuccessful) {
				throw IOException("HTTP ${response.code} for ${entry.apkUrl}")
			}
			file.sink().buffer().use { sink ->
				sink.writeAll(response.body.source())
			}
		}
		file
	}

	/** System install intent for a downloaded APK (same shape as the app updater). */
	fun createInstallIntent(apkFile: File): Intent {
		val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", apkFile)
		return Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
			setDataAndType(uri, MIME_APK)
			addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
			putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
		}
	}

	private suspend fun fetchRepo(url: String): List<RepoExtensionEntry> = withContext(Dispatchers.IO) {
		val request = Request.Builder().get().url(url).build()
		val json = okHttp.newCall(request).await().use { response ->
			if (!response.isSuccessful) {
				throw IOException("HTTP ${response.code} for $url")
			}
			response.body.string()
		}
		parseRepo(json, url.substringBeforeLast('/') + "/apk/")
	}

	private fun parseRepo(json: String, apkBaseUrl: String): List<RepoExtensionEntry> {
		val array = JSONArray(json)
		val entries = mutableListOf<RepoExtensionEntry>()
		for (i in 0 until array.length()) {
			val obj = array.optJSONObject(i) ?: continue
			val pkg = obj.optString("pkg").trim()
			val apk = obj.optString("apk").trim()
			if (pkg.isEmpty() || apk.isEmpty()) continue
			val sourceNames = mutableListOf<String>()
			val sources = obj.optJSONArray("sources")
			if (sources != null) {
				for (j in 0 until sources.length()) {
					sources.optJSONObject(j)?.optString("name")
						?.takeIf { it.isNotBlank() }?.let { sourceNames += it }
				}
			}
			entries += RepoExtensionEntry(
				name = obj.optString("name").removePrefix("Aniyomi: ").trim().ifEmpty { pkg },
				pkg = pkg,
				apkFileName = apk,
				lang = obj.optString("lang"),
				code = obj.optLong("code", 0),
				version = obj.optString("version"),
				nsfw = obj.optInt("nsfw", 0) == 1,
				sourceNames = sourceNames,
				apkUrl = apkBaseUrl + apk,
			)
		}
		return entries
	}
}
