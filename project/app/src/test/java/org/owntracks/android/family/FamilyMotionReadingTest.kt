package org.owntracks.android.family

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.services.SignificantMotionSensor.Companion.isFamilyMotionReadingDue

class FamilyMotionReadingTest {
  @Test
  fun `starting to walk takes a reading, then one a minute at most`() {
    assertTrue(isFamilyMotionReadingDue(MonitoringMode.Significant, 0, 5_000))
    assertFalse(isFamilyMotionReadingDue(MonitoringMode.Significant, 5_000, 64_999))
    assertTrue(isFamilyMotionReadingDue(MonitoringMode.Significant, 5_000, 65_000))
  }

  @Test
  fun `no extra readings in Move mode or when sharing is paused`() {
    assertFalse(isFamilyMotionReadingDue(MonitoringMode.Move, 0, 5_000))
    assertFalse(isFamilyMotionReadingDue(MonitoringMode.Quiet, 0, 5_000))
    assertFalse(isFamilyMotionReadingDue(MonitoringMode.Manual, 0, 5_000))
  }
}
