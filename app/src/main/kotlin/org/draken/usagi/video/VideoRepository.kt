package org.draken.usagi.video

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin suspend wrapper around a loaded [AnimeSource] (B3).
 *
 * Every function delegates to the matching suspend API on the source itself
 * ([AnimeCatalogueSource.getPopularAnime],
 * [AnimeSource.getAnimeDetails], [AnimeSource.getEpisodeList],
 * [AnimeSource.getVideoList]); this class adds no caching and no Android UI
 * types, so B4 (browse/detail UI) and B5 (player) can call it directly.
 * Persistence (history / favourites) lives in the Room DAOs, not here.
 *
 * Callers must resolve the source first via [listSources] / [findSource].
 * [VideoExtensionManager.reload] guarantees the Injekt `NetworkHelper` is
 * registered before the first network call (B2).
 */
@Singleton
class VideoRepository @Inject constructor(
	private val extensionManager: VideoExtensionManager,
) {

	/** All currently loaded anime sources from installed extension APKs. */
	fun listSources(): List<LoadedAnimeSource> = extensionManager.listSources()

	/** The loaded source with this [AnimeSource.id], or null if not installed. */
	fun findSource(sourceId: Long): LoadedAnimeSource? =
		extensionManager.listSources().find { it.source.id == sourceId }

	/** The source's browse list (popular page) — the entry point for B4. */
	suspend fun getAnimeList(
		source: AnimeCatalogueSource,
		page: Int,
	): AnimesPage = source.getPopularAnime(page)

	suspend fun searchAnime(
		source: AnimeCatalogueSource,
		page: Int,
		query: String,
		filters: AnimeFilterList = AnimeFilterList(),
	): AnimesPage = source.getSearchAnime(page, query, filters)

	suspend fun getLatestUpdates(
		source: AnimeCatalogueSource,
		page: Int,
	): AnimesPage = source.getLatestUpdates(page)

	suspend fun getAnimeDetails(
		source: AnimeSource,
		anime: SAnime,
	): SAnime = source.getAnimeDetails(anime)

	suspend fun getEpisodeList(
		source: AnimeSource,
		anime: SAnime,
	): List<SEpisode> = source.getEpisodeList(anime)

	suspend fun getVideoList(
		source: AnimeSource,
		episode: SEpisode,
	): List<Video> = source.getVideoList(episode)

	/** Video list for one hoster (extensions-lib 16 hoster flow). */
	suspend fun getVideoList(
		source: AnimeSource,
		hoster: Hoster,
	): List<Video> = source.getVideoList(hoster)

	suspend fun getSeasonList(
		source: AnimeSource,
		anime: SAnime,
	): List<SAnime> = source.getSeasonList(anime)

	suspend fun getHosterList(
		source: AnimeSource,
		episode: SEpisode,
	): List<Hoster> = source.getHosterList(episode)
}
