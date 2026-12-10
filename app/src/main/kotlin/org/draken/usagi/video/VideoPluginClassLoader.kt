package org.draken.usagi.video

import dalvik.system.DexClassLoader

/**
 * Loads classes from an Aniyomi extension APK before delegating to the parent,
 * except for the host-provided API and shared libraries, which must always come
 * from the parent so the extension and the host share the same classes.
 *
 * Mirrors Kototoro's ChildFirstPathClassLoader; the optimized dex directory
 * follows Usagi's own PluginClassLoader usage (codeCacheDir).
 */
class VideoPluginClassLoader(
	dexPath: String,
	optimizedDirectory: String?,
	librarySearchPath: String?,
	parent: ClassLoader,
) : DexClassLoader(dexPath, optimizedDirectory, librarySearchPath, parent) {

	/**
	 * Packages that must always be loaded from the parent ClassLoader:
	 * core platform classes plus the Aniyomi API and libraries the host provides.
	 */
	private val parentPackages = setOf(
		"java.",
		"javax.",
		"kotlin.",
		"kotlinx.",
		"android.",
		"androidx.",
		"org.json.",
		"org.jsoup.",
		"okhttp3.",
		"okio.",
		"rx.",
		"eu.kanade.tachiyomi.animesource.",
		"eu.kanade.tachiyomi.network.",
		"eu.kanade.tachiyomi.torrentutils.",
		"eu.kanade.tachiyomi.util.",
		"uy.kohesive.injekt.",
	)

	private val systemClassLoader: ClassLoader? = getSystemClassLoader()

	override fun loadClass(name: String?, resolve: Boolean): Class<*> {
		if (name == null) return super.loadClass(name, resolve)

		var c = findLoadedClass(name)

		// 1. Try the system class loader (core java/android classes).
		if (c == null && systemClassLoader != null) {
			c = runCatching { systemClassLoader?.loadClass(name) }.getOrNull()
		}

		// 2. Host-provided packages (Animesource API, network, shared libs).
		if (c == null && parentPackages.any { name.startsWith(it) }) {
			c = runCatching { parent?.loadClass(name) }.getOrNull()
		}

		// 3. Try the extension dex first, then fall back to the parent for the rest.
		if (c == null) {
			c = try {
				findClass(name)
			} catch (_: ClassNotFoundException) {
				try {
					parent?.loadClass(name)
				} catch (e: ClassNotFoundException) {
					android.util.Log.w(TAG, "Class not found: $name in both extension dex and parent")
					throw e
				}
			}
		}

		val found = c ?: throw ClassNotFoundException(name)
		if (resolve) {
			resolveClass(found)
		}
		return found
	}

	companion object {
		private const val TAG = "VideoPluginClassLoader"
	}
}
