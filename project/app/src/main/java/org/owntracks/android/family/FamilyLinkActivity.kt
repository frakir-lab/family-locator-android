package org.owntracks.android.family

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Opens Family Locator for links to the family map (https://<family site>/map and friends).
 *
 * Chrome only hands a site's notifications to an app that opens links to that site's pages
 * (it checks for a VIEW + BROWSABLE activity before asking FamilyNotificationService). Without
 * this, map alerts stayed "blocked" in Chrome even with the app's notifications on.
 * Tapping such a link simply opens the app as if from its icon.
 */
class FamilyLinkActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    packageManager.getLaunchIntentForPackage(packageName)?.let {
      startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    }
    finish()
  }
}
