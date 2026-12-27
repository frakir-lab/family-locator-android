package org.owntracks.android.family

import org.junit.Assert.assertEquals
import org.junit.Test

class FamilySetupStepsTest {
  private val all = familySteps(34)

  @Test
  fun `screens depend on the Android version`() {
    assertEquals(
        listOf(
            FamilyStep.CONNECT,
            FamilyStep.LOCATION,
            FamilyStep.BACKGROUND_LOCATION,
            FamilyStep.NOTIFICATIONS,
            FamilyStep.BATTERY,
            FamilyStep.DONE,
        ),
        all,
    )
    assertEquals(
        listOf(FamilyStep.CONNECT, FamilyStep.LOCATION, FamilyStep.BATTERY, FamilyStep.DONE),
        familySteps(28),
    )
  }

  @Test
  fun `not connected stays on connect`() {
    assertEquals(FamilyStep.CONNECT, nextStep(all, FamilyStep.CONNECT, Grants(), emptySet()))
  }

  @Test
  fun `connected moves to the first approval still needed`() {
    assertEquals(
        FamilyStep.LOCATION,
        nextStep(all, FamilyStep.CONNECT, Grants(connected = true), emptySet()),
    )
    assertEquals(
        FamilyStep.BATTERY,
        nextStep(
            all,
            FamilyStep.CONNECT,
            Grants(connected = true, location = true, backgroundLocation = true, notifications = true),
            emptySet(),
        ),
    )
  }

  @Test
  fun `everything granted finishes`() {
    assertEquals(
        FamilyStep.DONE,
        nextStep(all, FamilyStep.LOCATION, Grants(true, true, true, true, true), emptySet()),
    )
  }

  @Test
  fun `skipped screens are passed over, and all the time needs while using first`() {
    val connected = Grants(connected = true)
    assertEquals(
        FamilyStep.NOTIFICATIONS,
        nextStep(all, FamilyStep.LOCATION, connected, setOf(FamilyStep.LOCATION)),
    )
    assertEquals(
        FamilyStep.BACKGROUND_LOCATION,
        nextStep(all, FamilyStep.LOCATION, connected.copy(location = true), emptySet()),
    )
  }

  @Test
  fun `a screen before the current one isn't shown again`() {
    assertEquals(
        FamilyStep.BATTERY,
        nextStep(all, FamilyStep.BATTERY, Grants(connected = true), emptySet()),
    )
  }
}
