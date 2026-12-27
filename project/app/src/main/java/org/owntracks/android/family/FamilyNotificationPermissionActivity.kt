package org.owntracks.android.family

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import timber.log.Timber

/**
 * Invisible screen Chrome opens when the family map asks to turn on alerts: shows Android's own
 * "Allow Family Locator to send notifications?" question and tells Chrome the answer.
 * (The same handshake as Google's android-browser-helper, which this app doesn't include.)
 */
class FamilyNotificationPermissionActivity : Activity() {
  private var channelName: String? = null
  private var messenger: Messenger? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    channelName = intent.getStringExtra(EXTRA_CHANNEL_NAME)
    messenger = IntentCompat.getParcelableExtra(intent, EXTRA_MESSENGER, Messenger::class.java)
    if (channelName == null || messenger == null) {
      Timber.w("Notification permission request without a channel or reply messenger")
      finish()
      return
    }
    if (savedInstanceState != null) return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      // No question to ask below Android 13: report what the phone's settings say.
      reply(if (FamilyNotifications.enabled(this, channelName!!)) ALLOW else BLOCK)
      return
    }
    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
  }

  override fun onRequestPermissionsResult(
      requestCode: Int,
      permissions: Array<out String>,
      grantResults: IntArray
  ) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    val index = permissions.indexOf(Manifest.permission.POST_NOTIFICATIONS)
    val granted =
        (index >= 0 && grantResults.getOrNull(index) == PackageManager.PERMISSION_GRANTED) ||
            FamilyNotifications.enabled(this, channelName ?: "")
    val status =
        when {
          granted -> ALLOW
          permissions.isEmpty() -> ASK // interrupted, may ask again
          // Android shows the question again only while it suggests a rationale.
          ActivityCompat.shouldShowRequestPermissionRationale(
              this, Manifest.permission.POST_NOTIFICATIONS) -> ASK
          else -> BLOCK
        }
    FamilyNotifications.setDenied(this, status == BLOCK)
    reply(status)
  }

  private fun reply(status: Int) {
    val message = Message.obtain().apply { data = Bundle().apply { putInt(KEY_PERMISSION_STATUS, status) } }
    try {
      messenger?.send(message)
    } catch (e: RemoteException) {
      Timber.w(e, "Couldn't tell Chrome the notification answer")
    }
    finish()
  }

  companion object {
    const val KEY_PERMISSION_STATUS = "permissionStatus"
    const val ALLOW = 0
    const val BLOCK = 1
    const val ASK = 2
    private const val EXTRA_CHANNEL_NAME = "notificationChannelName"
    private const val EXTRA_MESSENGER = "messenger"

    /** Mutable, so Chrome can add the messenger it wants the answer on. */
    fun pendingIntent(context: Context, channelName: String): PendingIntent {
      val intent =
          Intent(context.applicationContext, FamilyNotificationPermissionActivity::class.java)
              .putExtra(EXTRA_CHANNEL_NAME, channelName)
      val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
      return PendingIntent.getActivity(context.applicationContext, 0, intent, flags)
    }
  }
}

/** Whether the family map's alerts can show, and whether the person said no for good. */
object FamilyNotifications {
  private const val PREFS = "family_twa"
  private const val KEY_DENIED = "notificationsDenied"

  fun enabled(context: Context, channelName: String): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && channelName.isNotEmpty()) {
      val manager = context.getSystemService(NotificationManager::class.java)
      // Same channel id TrustedWebActivityService creates for Chrome's notifications.
      val channel = manager?.getNotificationChannel(channelName.lowercase().replace(' ', '_') + "_channel_id")
      if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
    }
    return true
  }

  fun isDenied(context: Context) =
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DENIED, false)

  fun setDenied(context: Context, denied: Boolean) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DENIED, denied).apply()
  }
}
