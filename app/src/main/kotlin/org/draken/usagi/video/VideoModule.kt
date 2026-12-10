package org.draken.usagi.video

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import org.draken.usagi.video.data.VideoDatabase
import org.draken.usagi.video.data.VideoFavouriteDao
import org.draken.usagi.video.data.VideoHistoryDao
import javax.inject.Singleton

/**
 * Hilt wiring for the video section (B3).
 *
 * Provides the separate [VideoDatabase] plus its DAOs. [VideoRepository] and
 * [VideoExtensionManager] are `@Singleton` classes with `@Inject`
 * constructors, so Hilt binds them without a provider here. The manga
 * [org.draken.usagi.core.db.MangaDatabase] is untouched.
 */
@Module
@InstallIn(SingletonComponent::class)
interface VideoModule {

	companion object {

		@Provides
		@Singleton
		fun provideVideoDatabase(
			@ApplicationContext context: Context,
		): VideoDatabase = VideoDatabase(context)

		@Provides
		@Singleton
		fun provideVideoHistoryDao(
			database: VideoDatabase,
		): VideoHistoryDao = database.videoHistoryDao()

		@Provides
		@Singleton
		fun provideVideoFavouriteDao(
			database: VideoDatabase,
		): VideoFavouriteDao = database.videoFavouriteDao()
	}
}
