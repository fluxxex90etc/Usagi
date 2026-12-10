package org.draken.usagi.video.data

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * One watched episode of an anime from a video source.
 *
 * Identity is the natural key ([sourceId], [animeUrl], [episodeUrl]): the same
 * episode watched again updates the row instead of duplicating it. [positionMs]
 * is the resume position (B8 writes it from the player); [durationMs] is the
 * episode length in ms when known (0 otherwise) so a progress percent can be
 * derived. [createdAt]/[updatedAt] are epoch millis; [updatedAt] is the last
 * time the episode was watched.
 */
@Entity(
	tableName = TABLE_VIDEO_HISTORY,
	primaryKeys = ["source_id", "anime_url", "episode_url"],
)
data class VideoHistoryEntity(
	@ColumnInfo(name = "source_id") val sourceId: Long,
	@ColumnInfo(name = "anime_url") val animeUrl: String,
	@ColumnInfo(name = "anime_title") val animeTitle: String,
	@ColumnInfo(name = "anime_thumbnail") val animeThumbnail: String?,
	@ColumnInfo(name = "episode_url") val episodeUrl: String,
	@ColumnInfo(name = "episode_name") val episodeName: String,
	@ColumnInfo(name = "episode_number") val episodeNumber: Float,
	@ColumnInfo(name = "position_ms") val positionMs: Long,
	@ColumnInfo(name = "duration_ms") val durationMs: Long,
	@ColumnInfo(name = "created_at") val createdAt: Long,
	@ColumnInfo(name = "updated_at") val updatedAt: Long,
)
