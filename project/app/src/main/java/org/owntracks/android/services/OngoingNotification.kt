package org.owntracks.android.services

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_CHANNEL_ONGOING
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_ID_ONGOING
import org.owntracks.android.R
import org.owntracks.android.data.EndpointStatus
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.family.FamilyLaunch
import timber.log.Timber

@OptIn(ExperimentalTime::class)
class OngoingNotification(private val context: Context, initialMode: MonitoringMode) {
  data class ServiceNotificationState(
      val title: String,
      val content: String,
      val subText: String,
      val notificationHigherPriority: Boolean,
  )

  private val offlineNotice = OfflineNotice()
  private val notificationManagerCompat = NotificationManagerCompat.from(context)
  // Tapping the notification opens the family map (through the launcher screen), not OwnTracks' map.
  private val resultPendingIntent by lazy { FamilyLaunch.pendingIntent(context) }
  private val publishPendingIntent by lazy {
    PendingIntent.getService(
        context,
        0,
        Intent(context, BackgroundService::class.java)
            .setAction(BackgroundService.INTENT_ACTION_SEND_LOCATION_USER),
        BackgroundService.UPDATE_CURRENT_INTENT_FLAGS,
    )
  }
  private var serviceNotificationState =
      ServiceNotificationState(
          context.getString(R.string.familyOngoingTitle),
          "",
          "",
          false,
      )

  private val notificationBuilder =
      NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ONGOING)
          .setOngoing(true)
          .setContentIntent(resultPendingIntent)
          .setStyle(NotificationCompat.BigTextStyle())
          .addAction(
              R.drawable.ic_baseline_publish_24,
              context.getString(R.string.familyOngoingSendNow),
              publishPendingIntent,
          )
          .setSmallIcon(R.drawable.ic_owntracks_80)
          .setSound(null, AudioManager.STREAM_NOTIFICATION)
          .setColor(context.getColor(R.color.OTPrimaryBlue))
          .setCategory(NotificationCompat.CATEGORY_SERVICE)
          .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

  fun getNotification() =
      notificationBuilder
          .setContentTitle(serviceNotificationState.title)
          .setContentText(serviceNotificationState.content)
          .setWhen(Clock.System.now().toEpochMilliseconds())
          .setSubText(serviceNotificationState.subText)
          .setPriority(
              if (serviceNotificationState.notificationHigherPriority) {
                NotificationCompat.PRIORITY_DEFAULT
              } else {
                NotificationCompat.PRIORITY_MIN
              },
          )
          .build()

  private fun updateNotification() {
    if (
        ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    ) {
      notificationManagerCompat.notify(NOTIFICATION_ID_ONGOING, getNotification())
    } else {
      Timber.w(
          "Tried to update ongoing notification with $this but notification permissions were missing",
      )
    }
  }

  fun setEndpointState(endpointState: EndpointStatus, host: String) {
    val notificationContent =
        // Plain words for the family; no server names, error codes or coordinates.
        if (offlineNotice.onState(endpointState.state, SystemClock.elapsedRealtime())) {
          context.getString(R.string.familyOngoingOffline)
        } else {
          context.getString(R.string.familyOngoingOk)
        }
    serviceNotificationState = serviceNotificationState.copy(content = notificationContent)
    updateNotification()
  }

  private fun getMonitoringLabel(monitoringMode: MonitoringMode) = context.run {
    when (monitoringMode) {
      MonitoringMode.Quiet -> getString(R.string.monitoring_quiet)
      MonitoringMode.Manual -> getString(R.string.monitoring_manual)
      MonitoringMode.Significant -> getString(R.string.monitoring_significant)
      MonitoringMode.Move -> getString(R.string.monitoring_move)
    }
  }

  /** The monitoring mode is a technical detail; the notification doesn't show it. */
  @Suppress("UNUSED_PARAMETER")
  fun setMonitoringMode(monitoringMode: MonitoringMode) {}

  /** OwnTracks put the address or coordinates here; the title stays "Sharing your location". */
  @Suppress("UNUSED_PARAMETER")
  fun setTitle(title: String) {}
}
