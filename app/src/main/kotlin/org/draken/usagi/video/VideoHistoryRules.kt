package org.draken.usagi.video

import org.draken.usagi.video.data.VideoHistoryEntity

/**
 * Resume rules for video history (B8). One place so the player (which writes
 * positions), the details screen (which resumes from them) and the episode
 * list (which shows the "Resume • N%" hint) all agree.
 */

/** A position shorter than this is not worth resuming from — start at 0. */
const val VIDEO_RESUME_MIN_POSITION_MS = 10_000L

/**
 * Watching past this fraction of a known duration counts as having finished
 * the episode: the next open starts from 0 and the saved position is reset.
 */
const val VIDEO_RESUME_END_FRACTION = 0.9

/** Whether [positionMs] into an episode of [durationMs] counts as finished. */
fun isFinishedPosition(positionMs: Long, durationMs: Long): Boolean =
	durationMs > 0 && positionMs >= (durationMs * VIDEO_RESUME_END_FRACTION).toLong()

/**
 * The position playback should resume from for this row, or 0 to start from
 * the beginning: too short to matter, or already (essentially) finished.
 */
fun VideoHistoryEntity.resumePositionMs(): Long {
	if (positionMs <= VIDEO_RESUME_MIN_POSITION_MS) return 0L
	if (isFinishedPosition(positionMs, durationMs)) return 0L
	return positionMs
}

/** Whether this row holds a position worth resuming from. */
fun VideoHistoryEntity.isResumable(): Boolean = resumePositionMs() > 0L
