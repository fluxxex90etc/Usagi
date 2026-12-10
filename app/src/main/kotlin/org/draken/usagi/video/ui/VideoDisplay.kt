package org.draken.usagi.video.ui

import eu.kanade.tachiyomi.animesource.model.Video

/** Label shown for one [Video] in quality lists (B4 dialog, B5 player menu). */
internal fun Video.displayLabel(): String {
	val base = videoTitle.ifBlank { "Video" }
	return if (resolution != null) "$base (${resolution}p)" else base
}
