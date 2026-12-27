package org.owntracks.android.family

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.browser.trusted.Token
import androidx.browser.trusted.TokenStore
import androidx.browser.trusted.TrustedWebActivityCallbackRemote
import androidx.browser.trusted.TrustedWebActivityService
import androidx.core.net.toUri
import org.owntracks.android.R

/**
 * Lets the family website (open full screen in Chrome) show its alerts as Family Locator
 * notifications: Chrome asks this service whether notifications are allowed and hands them over.
 * Without it Chrome shows them itself, with its own permission and a "Chrome will show
 * notifications" notice.
 */
class FamilyNotificationService : TrustedWebActivityService() {
  override fun getTokenStore(): TokenStore = FamilyTokenStore(this)

  override fun onAreNotificationsEnabled(channelName: String): Boolean =
      FamilyNotifications.enabled(this, channelName)

  /**
   * Gives SOS and arrivals/departures their own channels (own sound, shown in Android's settings as
   * "SOS alerts" and "Arrivals and departures"); everything else stays on Chrome's channel.
   */
  override fun onNotifyNotificationWithChannel(
      platformTag: String,
      platformId: Int,
      notification: Notification,
      channelName: String
  ): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      return super.onNotifyNotificationWithChannel(platformTag, platformId, notification, channelName)
    }
    val text = notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    val channelId =
        FamilyAlertChannels.channelFor(text)
            ?: return super.onNotifyNotificationWithChannel(platformTag, platformId, notification, channelName)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      return false
    }
    val manager = getSystemService(NotificationManager::class.java) ?: return false
    if (!manager.areNotificationsEnabled()) return false
    FamilyAlertChannels.ensure(this, manager)
    val builder = Notification.Builder.recoverBuilder(this, notification).setChannelId(channelId)
    if (channelId == FamilyAlertChannels.SOS) builder.setCategory(Notification.CATEGORY_ALARM)
    manager.notify(platformTag, platformId, builder.build())
    return true
  }

  /**
   * Chrome asks here before the map's "Turn on" question: is it allowed, blocked, or may we ask?
   * "Ask" makes Chrome open [FamilyNotificationPermissionActivity], Android's own question.
   * Without these answers Chrome reports alerts as blocked whenever the app's notifications are off.
   */
  override fun onExtraCommand(
      commandName: String,
      args: Bundle,
      callbackRemote: TrustedWebActivityCallbackRemote?
  ): Bundle? {
    val channelName = args.getString("notificationChannelName")
    if (channelName.isNullOrEmpty()) return Bundle.EMPTY
    return when (commandName) {
      "checkNotificationPermission" -> {
        val enabled = FamilyNotifications.enabled(this, channelName)
        if (enabled) FamilyNotifications.setDenied(this, false)
        val status =
            when {
              enabled -> FamilyNotificationPermissionActivity.ALLOW
              Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || FamilyNotifications.isDenied(this) ->
                  FamilyNotificationPermissionActivity.BLOCK
              else -> FamilyNotificationPermissionActivity.ASK
            }
        Bundle().apply {
          putInt(FamilyNotificationPermissionActivity.KEY_PERMISSION_STATUS, status)
          putBoolean(SUCCESS, true)
        }
      }
      "getNotificationPermissionRequestPendingIntent" ->
          Bundle().apply {
            putParcelable(
                "notificationPermissionRequestPendingIntent",
                FamilyNotificationPermissionActivity.pendingIntent(this@FamilyNotificationService, channelName))
            putBoolean(SUCCESS, true)
          }
      else -> Bundle.EMPTY
    }
  }

  private companion object {
    const val SUCCESS = "success"
  }
}

/** Remembers which browser the app opened the map in, so only that browser may use the service. */
class FamilyTokenStore(context: Context) : TokenStore {
  private val prefs = context.getSharedPreferences("family_twa", Context.MODE_PRIVATE)

  override fun store(token: Token?) {
    prefs
        .edit()
        .apply {
          if (token == null) remove(KEY) else putString(KEY, Base64.encodeToString(token.serialize(), Base64.NO_WRAP))
        }
        .apply()
  }

  override fun load(): Token? =
      prefs.getString(KEY, null)?.let {
        runCatching { Token.deserialize(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull()
      }

  private companion object {
    const val KEY = "verifiedBrowser"
  }
}

/** The app's own alert channels (sound and importance are fixed once created; people can change them in Settings). */
object FamilyAlertChannels {
  // v2: own siren sound (a channel's sound can't change once created, so a new id).
  const val SOS = "family_sos_siren"
  const val PLACES = "family_places"
  const val OTHER = "family_other"

  /** Matches the website's messages: "🚨 SOS from …", "<name> arrived at …", "<name> left …". */
  fun channelFor(text: String): String? =
      when {
        Regex("^\\s*🚨\\s*SOS\\b").containsMatchIn(text) -> SOS
        Regex(" (arrived at|left) .+").containsMatchIn(text) -> PLACES
        else -> null
      }

  fun ensure(context: Context, manager: NotificationManager) {
    val packageName = context.packageName
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    manager.deleteNotificationChannel("family_sos")
    if (manager.getNotificationChannel(SOS) == null) {
      val alarm = "android.resource://$packageName/${R.raw.sos_siren}".toUri()
      manager.createNotificationChannel(
          NotificationChannel(SOS, "SOS alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When someone in the family taps SOS. Loud, on purpose."
            setSound(
                alarm,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 200, 600, 200, 600, 200, 600)
          })
    }
    if (manager.getNotificationChannel(PLACES) == null) {
      manager.createNotificationChannel(
          NotificationChannel(PLACES, "Arrivals and departures", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When someone arrives at or leaves a saved place."
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
            enableVibration(true)
          })
    }
    if (manager.getNotificationChannel(OTHER) == null) {
      manager.createNotificationChannel(
          NotificationChannel(OTHER, "Other family alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Check-ins, finished drives, low battery and questions from the family."
            enableVibration(true)
          })
    }
  }
}
