package org.draken.usagi.video.data

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * One anime the user favourited in the video section.
 *
 * Identity is the natural key ([sourceId], [animeUrl]). Kept deliberately
 * separate from the manga favourites table: video anime have no manga row to
 * point at, and their identity is (source, url), not a manga id.
 */
@Entity(
	tableName = TABLE_VIDEO_FAVOURITES,
	primaryKeys = ["source_id", "anime_url"],
)
data class VideoFavouriteEntity(
	@ColumnInfo(name = "source_id") val sourceId: Long,
	@ColumnInfo(name = "anime_url") val animeUrl: String,
	@ColumnInfo(name = "anime_title") val animeTitle: String,
	@ColumnInfo(name = "anime_thumbnail") val animeThumbnail: String?,
	@ColumnInfo(name = "created_at") val createdAt: Long,
)
