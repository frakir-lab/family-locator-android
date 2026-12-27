package org.owntracks.android.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.data.EndpointState

class OfflineNoticeTest {
  private val notice = OfflineNotice()

  private fun at(minutes: Double, state: EndpointState) =
      notice.onState(state, (minutes * 60_000).toLong())

  @Test
  fun `shows only after five minutes without a successful send`() {
    assertFalse(at(0.0, EndpointState.ERROR))
    assertFalse(at(1.0, EndpointState.CONNECTING))
    assertFalse(at(4.9, EndpointState.ERROR))
    assertTrue(at(5.0, EndpointState.ERROR))
    assertTrue("no flicker while retrying", at(5.1, EndpointState.CONNECTING))
    assertFalse("a send got through", at(5.2, EndpointState.IDLE))
  }

  @Test
  fun `a successful send starts the wait over`() {
    at(0.0, EndpointState.ERROR)
    at(4.0, EndpointState.IDLE)
    assertFalse(at(6.0, EndpointState.ERROR))
    assertTrue(at(11.0, EndpointState.ERROR))
  }

  @Test
  fun `a broken setup shows at once`() {
    assertTrue(at(0.0, EndpointState.ERROR_CONFIGURATION))
  }
}
