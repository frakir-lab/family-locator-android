package org.owntracks.android.family

import android.os.Build

/** The Family Locator setup screens, one approval each. */
enum class FamilyStep {
  CONNECT,
  LOCATION,
  BACKGROUND_LOCATION,
  NOTIFICATIONS,
  BATTERY,
  DONE,
}

/** What the phone has granted so far. */
data class Grants(
    val connected: Boolean = false,
    val location: Boolean = false,
    val backgroundLocation: Boolean = false,
    val notifications: Boolean = false,
    val batteryUnrestricted: Boolean = false,
)

/**
 * The screens this phone needs: "all the time" location exists from Android 10, the notification
 * permission from Android 13, and battery optimisation from Android 6 (always, as the app needs 7+).
 */
fun familySteps(sdkInt: Int): List<FamilyStep> =
    FamilyStep.entries.filter {
      when (it) {
        FamilyStep.BACKGROUND_LOCATION -> sdkInt >= Build.VERSION_CODES.Q
        FamilyStep.NOTIFICATIONS -> sdkInt >= Build.VERSION_CODES.TIRAMISU
        else -> true
      }
    }

fun FamilyStep.isDone(grants: Grants): Boolean =
    when (this) {
      FamilyStep.CONNECT -> grants.connected
      FamilyStep.LOCATION -> grants.location
      FamilyStep.BACKGROUND_LOCATION -> grants.backgroundLocation
      FamilyStep.NOTIFICATIONS -> grants.notifications
      FamilyStep.BATTERY -> grants.batteryUnrestricted
      FamilyStep.DONE -> false
    }

/**
 * The first screen from [from] onwards that still needs the person: finished ones and ones they chose
 * to skip are passed over, so each approval takes one tap and coming back from Settings moves on by
 * itself. "All the time" can't be asked for before "while using" is granted.
 */
fun nextStep(
    steps: List<FamilyStep>,
    from: FamilyStep,
    grants: Grants,
    skipped: Set<FamilyStep>,
): FamilyStep {
  val start = steps.indexOf(from).coerceAtLeast(0)
  for (step in steps.drop(start)) {
    if (step == FamilyStep.CONNECT && !grants.connected) return step
    if (step == FamilyStep.BACKGROUND_LOCATION && !grants.location) continue
    if (!step.isDone(grants) && step !in skipped) return step
  }
  return FamilyStep.DONE
}
