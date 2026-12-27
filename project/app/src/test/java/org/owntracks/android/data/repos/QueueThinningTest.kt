package org.owntracks.android.data.repos

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueThinningTest {
  private fun location(id: Long, atSeconds: Long) = WaitingMessage(id, atSeconds * 1000, true)

  @Test
  fun `keeps the newest location and one per 30 seconds before it`() {
    // One a second for two minutes, newest first (id = second)
    val waiting = (120L downTo 0L).map { location(it, it) }
    val kept = waiting.map { it.id } - idsToThin(waiting).toSet()
    assertEquals(listOf(120L, 90L, 60L, 30L, 0L), kept)
  }

  @Test
  fun `messages that are not locations always stay`() {
    val waiting =
        listOf(location(3, 12), WaitingMessage(2, 11_000, false), location(1, 10))
    assertEquals(listOf(1L), idsToThin(waiting))
  }

  @Test
  fun `points far enough apart, a single point and a clock that jumped back stay`() {
    assertEquals(emptyList<Long>(), idsToThin(listOf(location(2, 40), location(1, 10))))
    assertEquals(emptyList<Long>(), idsToThin(listOf(location(1, 10))))
    assertEquals(emptyList<Long>(), idsToThin(emptyList()))
    assertEquals(emptyList<Long>(), idsToThin(listOf(location(2, 10), location(1, 500))))
  }
}
