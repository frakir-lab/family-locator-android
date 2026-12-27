package org.owntracks.android.family

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Where every app notification goes when tapped: the launcher screen, which opens (or brings back)
 * the family map. Never OwnTracks' own map.
 */
object FamilyLaunch {
  fun intent(context: Context): Intent =
      Intent(context, FamilyHomeActivity::class.java)
          .setAction(Intent.ACTION_MAIN)
          .addCategory(Intent.CATEGORY_LAUNCHER)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

  fun pendingIntent(context: Context, requestCode: Int = 0): PendingIntent =
      PendingIntent.getActivity(
          context,
          requestCode,
          intent(context),
          PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
}
