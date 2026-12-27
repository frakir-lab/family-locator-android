package org.owntracks.android.family

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Pushes and sign-up answers from Google Play services (only it holds the permission in the manifest). */
class FamilyPushReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val job: Job =
        try {
          when (intent.action) {
            "com.google.android.c2dm.intent.REGISTRATION" ->
                FamilyAlerts.onSignedUp(context, intent.getStringExtra("registration_id"), intent.getStringExtra("error"))
            "com.google.android.c2dm.intent.RECEIVE" ->
                FamilyAlerts.onPush(context, intent.getByteArrayExtra("rawData"))
            else -> null
          }
        } catch (e: RuntimeException) {
          Timber.e(e, "Push not handled")
          null
        } ?: return
    // Keep the phone awake while the server is told; Android allows a receiver about 10 seconds.
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
      try {
        withTimeoutOrNull(9_000) { job.join() }
      } finally {
        pending.finish()
      }
    }
  }
}
