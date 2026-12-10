package org.draken.usagi.video.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoHistoryDao {

	/** Insert a row, or replace the row with the same (source, anime, episode) key. */
	@Upsert
	suspend fun upsert(entry: VideoHistoryEntity)

	@Query(
		"SELECT * FROM $TABLE_VIDEO_HISTORY " +
			"WHERE source_id = :sourceId AND anime_url = :animeUrl AND episode_url = :episodeUrl",
	)
	suspend fun find(
		sourceId: Long,
		animeUrl: String,
		episodeUrl: String,
	): VideoHistoryEntity?

	/** Most recently watched episodes first (the "Lanjutkan" list in B8). */
	@Query("SELECT * FROM $TABLE_VIDEO_HISTORY ORDER BY updated_at DESC LIMIT :limit")
	suspend fun findRecent(limit: Int): List<VideoHistoryEntity>

	@Query("SELECT * FROM $TABLE_VIDEO_HISTORY ORDER BY updated_at DESC LIMIT :limit")
	fun observeRecent(limit: Int): Flow<List<VideoHistoryEntity>>

	/** All watched episodes of one anime, in episode order. */
	@Query(
		"SELECT * FROM $TABLE_VIDEO_HISTORY " +
			"WHERE source_id = :sourceId AND anime_url = :animeUrl ORDER BY episode_number ASC",
	)
	suspend fun findForAnime(
		sourceId: Long,
		animeUrl: String,
	): List<VideoHistoryEntity>

	@Query(
		"DELETE FROM $TABLE_VIDEO_HISTORY " +
			"WHERE source_id = :sourceId AND anime_url = :animeUrl AND episode_url = :episodeUrl",
	)
	suspend fun delete(
		sourceId: Long,
		animeUrl: String,
		episodeUrl: String,
	)

	@Query("DELETE FROM $TABLE_VIDEO_HISTORY WHERE source_id = :sourceId AND anime_url = :animeUrl")
	suspend fun deleteForAnime(
		sourceId: Long,
		animeUrl: String,
	)

	@Query("DELETE FROM $TABLE_VIDEO_HISTORY")
	suspend fun deleteAll()
}
