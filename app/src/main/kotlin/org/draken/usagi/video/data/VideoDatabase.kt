package org.draken.usagi.video.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Separate Room database for the video section (B3).
 *
 * Deliberately NOT part of [org.draken.usagi.core.db.MangaDatabase]: the manga
 * tables are typed `Manga` and the manga DB already carries 28 versions with
 * 27 migrations — adding video tables there would mean a version bump plus a
 * migration for tables the manga code never touches. A separate database
 * (`usagi-video-db`, version 1) keeps the manga DB and its migrations
 * untouched. Any future schema change here needs a 1 -> 2 migration; do not
 * use `fallbackToDestructiveMigration`, history must survive an update.
 */
@Database(
	entities = [VideoHistoryEntity::class, VideoFavouriteEntity::class],
	version = 1,
)
abstract class VideoDatabase : RoomDatabase() {

	abstract fun videoHistoryDao(): VideoHistoryDao

	abstract fun videoFavouriteDao(): VideoFavouriteDao
}

fun VideoDatabase(context: Context): VideoDatabase =
	Room.databaseBuilder(context, VideoDatabase::class.java, "usagi-video-db").build()
