package org.draken.usagi.video

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import org.draken.tsukimix.core.parser.external.ExtensionBridge
import org.draken.usagi.core.exceptions.PluginLoadException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A loaded anime source from an installed Aniyomi extension APK.
 */
data class LoadedAnimeSource(
	val source: AnimeSource,
	val packageName: String,
	val extensionName: String,
	val versionName: String,
	val isNsfw: Boolean,
)

/**
 * Discovers installed Aniyomi anime extensions and loads their [AnimeSource]s.
 *
 * B2: before any source is loaded, [reload] calls
 * [org.draken.tsukimix.core.parser.external.ExtensionBridge.initialize], which
 * registers TsukiMix's concrete [eu.kanade.tachiyomi.network.NetworkHelper]
 * ([org.draken.tsukimix.core.parser.external.ExtensionNetworkHelper], built from
 * the manga `@MangaHttpClient` plus the WebView user-agent) in Injekt — the same
 * instance the manga extensions already use. That is what makes
 * `AnimeHttpSource.network` (resolved via `injectLazy()`) work for video
 * sources. The call is idempotent, so it is safe even after the manga runtime
 * already initialized the bridge at app start.
 *
 * No UI, no player, no database yet. Not wired into any UI.
 *
 * Call [listSources] off the main thread; loading an extension dex can do I/O.
 * Follows the same shape as MangaDynamicRepository: a Hilt [Singleton] with the
 * application [Context] injected. Not wired into any UI yet.
 */
@Singleton
class VideoExtensionManager @Inject constructor(
	@ApplicationContext private val context: Context,
	private val injektBridge: ExtensionBridge,
) {

	companion object {
		private const val TAG = "VideoExtensionManager"

		/** Feature an APK declares to mark itself as an Aniyomi anime extension. */
		private const val EXTENSION_FEATURE = "tachiyomi.animeextension"

		/** Meta-data keys in the extension manifest. */
		private const val METADATA_SOURCE_CLASS = "tachiyomi.animeextension.class"
		private const val METADATA_SOURCE_FACTORY = "tachiyomi.animeextension.factory"
		private const val METADATA_NSFW = "tachiyomi.animeextension.nsfw"

		/** Supported extensions-lib version range (same as Kototoro/Shiawase). */
		const val LIB_VERSION_MIN = 12.0
		const val LIB_VERSION_MAX = 16.0
	}

	private val _loadErrors = mutableListOf<PluginLoadException>()

	/** Per-package / per-class failures from the last scan. */
	val loadErrors: List<PluginLoadException>
		get() = _loadErrors.toList()

	private var cachedSources: List<LoadedAnimeSource>? = null

	/**
	 * Returns the anime sources from all installed extensions.
	 * The result is cached; call [reload] to re-scan (e.g. after installing an extension).
	 */
	fun listSources(): List<LoadedAnimeSource> {
		cachedSources?.let { return it }
		return reload()
	}

	/** Re-scans installed packages and reloads every anime extension. */
	fun reload(): List<LoadedAnimeSource> {
		// B2: make sure the Injekt NetworkHelper is registered before any source
		// is instantiated — a source's first fetch resolves it via injectLazy().
		// Idempotent: a no-op once the manga runtime already initialized it.
		injektBridge.initialize()
		_loadErrors.clear()
		val sources = mutableListOf<LoadedAnimeSource>()
		val packages = runCatching { getInstalledPackages(context.packageManager) }.getOrElse { e ->
			Log.e(TAG, "Failed to query installed packages", e)
			_loadErrors += PluginLoadException("package-manager", e)
			cachedSources = emptyList()
			return emptyList()
		}
		for (pkg in packages) {
			if (!isExtensionPackage(pkg)) continue
			runCatching {
				sources += loadSourcesForPackage(pkg)
			}.onFailure { e ->
				Log.e(TAG, "Failed to load extension ${pkg.packageName}", e)
				_loadErrors += PluginLoadException(pkg.packageName, e)
			}
		}
		cachedSources = sources
		return sources
	}

	@Suppress("DEPRECATION")
	private fun getInstalledPackages(pm: PackageManager): List<PackageInfo> {
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
		} else {
			pm.getInstalledPackages(PackageManager.GET_META_DATA)
		}
	}

	private fun isExtensionPackage(pkg: PackageInfo): Boolean {
		val hasFeature = pkg.reqFeatures?.any { it.name == EXTENSION_FEATURE } == true
		val metaData = pkg.applicationInfo?.metaData
		val hasMetaData = metaData?.containsKey(METADATA_SOURCE_CLASS) == true ||
			metaData?.containsKey(METADATA_SOURCE_FACTORY) == true
		val looksLikeExtension = pkg.packageName.contains("animeextension")
		return hasFeature || (looksLikeExtension && hasMetaData)
	}

	private fun loadSourcesForPackage(pkg: PackageInfo): List<LoadedAnimeSource> {
		val appInfo = pkg.applicationInfo
			?: throw IllegalStateException("No ApplicationInfo for ${pkg.packageName}")
		val versionName = pkg.versionName
			?: throw IllegalStateException("No versionName for ${pkg.packageName}")
		val libVersion = versionName.substringBefore('.').toDoubleOrNull()
			?: throw IllegalStateException("Invalid lib version format: $versionName")
		if (libVersion < LIB_VERSION_MIN || libVersion > LIB_VERSION_MAX) {
			throw IllegalStateException(
				"Incompatible lib version: $libVersion (supported: $LIB_VERSION_MIN-$LIB_VERSION_MAX)",
			)
		}
		val metaData = appInfo.metaData
			?: throw IllegalStateException("No meta-data in manifest for ${pkg.packageName}")
		val extensionName = context.packageManager.getApplicationLabel(appInfo).toString()
		val isNsfw = metaData.getBoolean(METADATA_NSFW, false)
		val classNames = listOfNotNull(
			metaData.getString(METADATA_SOURCE_CLASS),
			metaData.getString(METADATA_SOURCE_FACTORY),
		).flatMap { it.split(",") }.map { it.trim() }.filter { it.isNotEmpty() }
		if (classNames.isEmpty()) {
			throw IllegalStateException("No source class specified in manifest for ${pkg.packageName}")
		}

		val classLoader = VideoPluginClassLoader(
			dexPath = appInfo.sourceDir,
			optimizedDirectory = context.codeCacheDir.absolutePath,
			librarySearchPath = appInfo.nativeLibraryDir,
			parent = context.classLoader,
		)

		val loaded = mutableListOf<LoadedAnimeSource>()
		for (rawName in classNames) {
			val className = when {
				rawName.startsWith(".") -> pkg.packageName + rawName
				rawName.contains(".") -> rawName
				else -> "${pkg.packageName}.$rawName"
			}
			runCatching {
				val clazz = classLoader.loadClass(className)
				val instance = instantiate(clazz)
					?: throw IllegalStateException("Cannot instantiate $className")
				when (instance) {
					is AnimeSource -> loaded += LoadedAnimeSource(
						source = instance,
						packageName = pkg.packageName,
						extensionName = extensionName,
						versionName = versionName,
						isNsfw = isNsfw,
					)

					is AnimeSourceFactory -> for (source in instance.createSources()) {
						loaded += LoadedAnimeSource(
							source = source,
							packageName = pkg.packageName,
							extensionName = extensionName,
							versionName = versionName,
							isNsfw = isNsfw,
						)
					}

					else -> Log.w(TAG, "Unknown instance type: $className (${instance.javaClass})")
				}
			}.onFailure { e ->
				Log.e(TAG, "Failed to load source class $className from ${pkg.packageName}", e)
				_loadErrors += PluginLoadException("${pkg.packageName}:$className", e)
			}
		}
		return loaded
	}

	private fun instantiate(clazz: Class<*>): Any? {
		// Kotlin `object` singletons expose a public static INSTANCE field.
		runCatching { clazz.getField("INSTANCE").get(null) }.getOrNull()?.let { return it }
		return runCatching {
			clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
		}.getOrNull()
	}
}
