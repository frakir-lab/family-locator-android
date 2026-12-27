package org.owntracks.android.data.repos

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** One waiting message, without its content. */
data class WaitingMessage(val id: Long, val timestamp: Long, val isLocation: Boolean)

/** While messages wait (no signal, server away), one location per this long is enough for History. */
val WAITING_LOCATION_GAP: Duration = 30.seconds

/**
 * Which waiting locations to drop so the rest catch up quickly. Always keeps the newest location and
 * everything that isn't a location.
 *
 * @param newestFirst waiting messages, newest first
 */
fun idsToThin(
    newestFirst: List<WaitingMessage>,
    gap: Duration = WAITING_LOCATION_GAP,
): List<Long> {
  var lastKept: Long? = null
  return newestFirst
      .filter { it.isLocation }
      .filter {
        val previous = lastKept
        // A clock that jumped backwards gives a negative gap: keep the point.
        val tooClose = previous != null && previous - it.timestamp in 0 until gap.inWholeMilliseconds
        if (!tooClose) lastKept = it.timestamp
        tooClose
      }
      .map { it.id }
}
