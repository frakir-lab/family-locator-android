package org.owntracks.android.services

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import org.owntracks.android.data.EndpointState

/**
 * Decides when the always-on notification says "Can't reach the family map": only after sending has
 * failed for a while, because one failed try (a tunnel, a dead spot) fixes itself.
 */
class OfflineNotice(private val after: Duration = 5.minutes) {
  private var failingSince: Long? = null

  /**
   * @param elapsedMs a clock that never jumps, such as SystemClock.elapsedRealtime()
   * @return whether to show the notice now
   */
  fun onState(state: EndpointState, elapsedMs: Long): Boolean {
    when (state) {
      EndpointState.IDLE -> failingSince = null // the last send got through
      EndpointState.ERROR -> if (failingSince == null) failingSince = elapsedMs
      EndpointState.ERROR_CONFIGURATION -> return true // doesn't fix itself
      else -> {} // connecting: still whatever it was
    }
    return failingSince?.let { elapsedMs - it >= after.inWholeMilliseconds } ?: false
  }
}
