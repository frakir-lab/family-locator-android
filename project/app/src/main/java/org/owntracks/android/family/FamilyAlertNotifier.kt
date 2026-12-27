package org.owntracks.android.family

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import java.util.concurrent.TimeUnit
import org.owntracks.android.R
import timber.log.Timber

/** Puts an alert on the screen, with the sound that belongs to it. */
object FamilyAlertNotifier {
  const val EXTRA_URL = "familyAlertUrl"
  private const val TAG = "family-alert"
  private val SIREN_MAX_AGE_MS = TimeUnit.HOURS.toMillis(1)

  /** An SOS that arrives long after it was sent (phone was off) shows normally, without the siren. */
  fun soundsSiren(alert: FamilyAlert, now: Long): Boolean = alert.kind == "sos" && now - alert.at < SIREN_MAX_AGE_MS

  fun channelFor(alert: FamilyAlert, now: Long): String =
      when {
        soundsSiren(alert, now) -> FamilyAlertChannels.SOS
        alert.kind == "place" -> FamilyAlertChannels.PLACES
        else -> FamilyAlertChannels.OTHER
      }

  /** False when Android won't show it (notifications or this kind turned off). */
  fun show(context: Context, alert: FamilyAlert): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    FamilyAlertChannels.ensure(context, manager)
    val now = System.currentTimeMillis()
    val siren = soundsSiren(alert, now)
    val channel = channelFor(alert, now)
    if (siren &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) {
      return false // SOS alerts are switched off: the sender must not see "on the phone of …"
    }
    val id = alert.id.hashCode()
    try {
      val notification = builder(context, alert, channel, siren).build()
      if (siren) {
        // Repeats the sound until someone touches the notification or [FamilySiren.LENGTH_MS] is over.
        notification.flags = notification.flags or NotificationCompat.FLAG_INSISTENT
        FamilySiren.raiseVolume(context)
      }
      manager.notify(TAG, id, notification)
      if (siren) {
        Handler(Looper.getMainLooper())
            .postDelayed({ quieten(context.applicationContext, manager, alert, channel, id) }, FamilySiren.LENGTH_MS)
      }
    } catch (e: SecurityException) {
      Timber.w(e, "Alert not shown")
      return false
    }
    // Another kind switched off in Android's settings is the person's choice, so it counts as delivered.
    return true
  }

  /** The siren is over: keep the alert on the screen, silently (unless it was already swiped away). */
  private fun quieten(context: Context, manager: NotificationManager, alert: FamilyAlert, channel: String, id: Int) {
    try {
      if (manager.activeNotifications.any { it.tag == TAG && it.id == id }) {
        // Cancelling is what stops a repeating sound; an update alone doesn't on every phone.
        manager.cancel(TAG, id)
        manager.notify(TAG, id, builder(context, alert, channel, siren = false).setSilent(true).build())
      }
    } catch (e: RuntimeException) {
      Timber.w(e, "Siren not stopped cleanly")
      manager.cancel(TAG, id)
    } finally {
      FamilySiren.done(context)
    }
  }

  private fun builder(context: Context, alert: FamilyAlert, channel: String, siren: Boolean): NotificationCompat.Builder {
    val open =
        PendingIntent.getActivity(
            context,
            alert.id.hashCode(),
            Intent(context, FamilyHomeActivity::class.java)
                .putExtra(EXTRA_URL, alert.url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_owntracks_80)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(if (siren) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (siren) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
    if (alert.at > 0) builder.setWhen(alert.at).setShowWhen(true)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      // Below Android 8 there are no channels: the notification itself has the sound.
      if (siren) {
        builder
            .setSound(FamilySiren.sound(context), AudioManager.STREAM_ALARM)
            .setVibrate(longArrayOf(0, 600, 200, 600, 200, 600))
      } else {
        builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
      }
    }
    return builder
  }
}

/**
 * The SOS siren plays as an alarm, so silent and vibrate modes don't stop it. If the alarm volume is
 * turned down it is raised while the siren sounds, then put back.
 */
object FamilySiren {
  const val LENGTH_MS = 30_000L
  @Volatile private var soundingUntil = 0L

  fun sound(context: Context) = "android.resource://${context.packageName}/${R.raw.sos_siren}".toUri()

  /** The volume to set, or null when it's loud enough already. */
  fun neededVolume(current: Int, max: Int): Int? = ((max * 3 + 3) / 4).takeIf { current < it }

  fun raiseVolume(context: Context) {
    soundingUntil = System.currentTimeMillis() + LENGTH_MS
    val audio = context.getSystemService(AudioManager::class.java) ?: return
    try {
      val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
      val needed = neededVolume(current, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)) ?: return
      // Saved first (and kept if a second SOS comes in), so it's put back even if the app is stopped.
      FamilyAlerts.store(context).update { it.copy(volumeBefore = it.volumeBefore ?: current) }
      audio.setStreamVolume(AudioManager.STREAM_ALARM, needed, 0)
    } catch (e: SecurityException) {
      Timber.w(e, "Alarm volume not raised") // Do Not Disturb set to total silence
    }
  }

  fun done(context: Context) {
    // A second SOS may still be sounding.
    if (System.currentTimeMillis() >= soundingUntil - 500) {
      soundingUntil = 0
      restoreVolumeIfDone(context)
    }
  }

  fun restoreVolumeIfDone(context: Context) {
    if (System.currentTimeMillis() < soundingUntil) return
    val store = FamilyAlerts.store(context)
    val before = store.read().volumeBefore ?: return
    try {
      context.getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, before, 0)
      store.update { it.copy(volumeBefore = null) }
    } catch (e: SecurityException) {
      Timber.w(e, "Alarm volume not put back yet")
    }
  }
}
