package org.owntracks.android.family

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import org.owntracks.android.BuildConfig
import timber.log.Timber

/**
 * The map's "Open settings" button (familylocator://notification-settings): opens Family Locator's
 * notification settings, and when the person comes back, reopens the map so Chrome checks again
 * and the map can finish turning alerts on (?alerts=on).
 */
class FamilyNotificationSettingsActivity : Activity() {
  private var settingsOpened = false
  private var mapOpening = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    settingsOpened = savedInstanceState?.getBoolean(KEY_OPENED) ?: false
    if (settingsOpened) return
    val appSettings =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
          Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        }
    try {
      startActivity(appSettings)
    } catch (e: ActivityNotFoundException) {
      Timber.w(e, "No notification settings screen")
      startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }
    settingsOpened = true
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putBoolean(KEY_OPENED, settingsOpened)
  }

  override fun onRestart() {
    super.onRestart()
    // Back from Settings: reopen the map full screen (Chrome re-reads the app's permission on launch).
    // Finish only once the map covers this screen: FamilyWeb.open binds to Chrome first.
    mapOpening = true
    // Tell the map whether notifications are now on, so it can tell "still off" from "Chrome hasn't caught up".
    val on = if (NotificationManagerCompat.from(this).areNotificationsEnabled()) 1 else 0
    FamilyWeb.open(this, "${BuildConfig.FAMILY_SITE_URL.trimEnd('/')}/map?alerts=on&on=$on".toUri())
  }

  override fun onStop() {
    super.onStop()
    if (mapOpening) finish()
  }

  private companion object {
    const val KEY_OPENED = "settingsOpened"
  }
}
