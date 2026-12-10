package org.draken.usagi.video.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoFavouriteDao {

	/** Insert a favourite, or replace the row with the same (source, anime) key. */
	@Upsert
	suspend fun upsert(entry: VideoFavouriteEntity)

	@Query(
		"DELETE FROM $TABLE_VIDEO_FAVOURITES WHERE source_id = :sourceId AND anime_url = :animeUrl",
	)
	suspend fun delete(
		sourceId: Long,
		animeUrl: String,
	)

	@Query(
		"SELECT EXISTS(SELECT 1 FROM $TABLE_VIDEO_FAVOURITES " +
			"WHERE source_id = :sourceId AND anime_url = :animeUrl)",
	)
	suspend fun isFavourite(
		sourceId: Long,
		animeUrl: String,
	): Boolean

	@Query("SELECT * FROM $TABLE_VIDEO_FAVOURITES ORDER BY created_at DESC")
	suspend fun findAll(): List<VideoFavouriteEntity>

	@Query("SELECT * FROM $TABLE_VIDEO_FAVOURITES ORDER BY created_at DESC")
	fun observeAll(): Flow<List<VideoFavouriteEntity>>

	@Query("DELETE FROM $TABLE_VIDEO_FAVOURITES")
	suspend fun deleteAll()
}
