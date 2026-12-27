package org.owntracks.android.family

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.owntracks.android.BuildConfig
import org.owntracks.android.preferences.Preferences
import timber.log.Timber

/**
 * The family's alerts (SOS, arrivals, …), shown by this app itself so they have the app's own sounds.
 *
 * Google Play services wakes the phone for an alert. The app signs up for that with the family
 * server's public key, the way browsers do, so there is no Firebase project. If a push gets lost, the
 * app also collects waiting alerts at every check-in (about every 5 minutes).
 */
object FamilyAlerts {
  @EntryPoint
  @InstallIn(SingletonComponent::class)
  interface Dependencies {
    fun preferences(): Preferences
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val mutex = Mutex()
  private val api by lazy { FamilyAlertsApi(BuildConfig.FAMILY_SITE_URL) }
  @Volatile private var storeInstance: FamilyAlertStore? = null

  fun store(context: Context): FamilyAlertStore =
      storeInstance
          ?: synchronized(this) {
            storeInstance
                ?: FamilyAlertStore(File(context.applicationContext.noBackupFilesDir, "family_alerts.json"))
                    .also { storeInstance = it }
          }

  /** Reports to the server, shows what's waiting and signs up for pushes when needed. */
  fun sync(context: Context): Job {
    val app = context.applicationContext
    return scope.launch {
      try {
        mutex.withLock { syncNow(app) }
      } catch (e: RuntimeException) {
        // Alerts must never take location sharing down with them.
        Timber.e(e, "Alert check failed")
      }
    }
  }

  private suspend fun syncNow(context: Context) {
    val preferences =
        EntryPointAccessors.fromApplication(context, Dependencies::class.java).preferences()
    if (!preferences.setupCompleted || preferences.username.isBlank() || preferences.password.isBlank()) return
    FamilySiren.restoreVolumeIfDone(context)
    val store = store(context)
    if (store.read().privateKey.isEmpty()) {
      val keys = FamilyPushCrypto.newKeys()
      store.update {
        it.copy(
            privateKey = keys.privateKey.base64(),
            publicKey = keys.publicKey.base64(),
            auth = keys.auth.base64(),
            endpoint = null,
        )
      }
    }
    // Twice at most: the second time only to tell the server about alerts the first one brought.
    for (round in 1..2) {
      val sent = store.read()
      val reply =
          api.sync(
              preferences.username,
              preferences.password,
              sent,
              NotificationManagerCompat.from(context).areNotificationsEnabled(),
              BuildConfig.VERSION_NAME,
          ) ?: return
      val newKey = sent.serverKey != reply.vapidPublicKey
      store.update {
        it.copy(
            serverKey = reply.vapidPublicKey,
            check = if (it.check == sent.check) null else it.check,
            receipts = it.receipts - sent.receipts.toSet(),
            // A new address can have come in meanwhile: only drop the one the server refused.
            endpoint = if (newKey || (reply.renew && it.endpoint == sent.endpoint)) null else it.endpoint,
            requestedAt = if (newKey || reply.renew) 0 else it.requestedAt,
        )
      }
      reply.alerts.forEach { show(context, it) }
      if (store.read().receipts.isEmpty()) break
    }
    signUpIfNeeded(context, store)
  }

  /** Shows an alert (once) and remembers to tell the server. */
  private fun show(context: Context, alert: FamilyAlert) {
    if (alert.id.isEmpty()) return
    val store = store(context)
    if (alert.id !in store.read().shownIds) {
      if (!FamilyAlertNotifier.show(context, alert)) return // notifications are off: don't claim it was seen
      store.markShown(alert.id)
    }
    if (alert.receipt.isNotEmpty()) {
      store.update { it.copy(receipts = (it.receipts - alert.receipt + alert.receipt).takeLast(50)) }
    }
  }

  /** A push arrived. Shows it right away, before anything that needs the internet. */
  fun onPush(context: Context, encrypted: ByteArray?): Job {
    val store = store(context)
    val state = store.read()
    if (encrypted != null && state.privateKey.isNotEmpty()) {
      try {
        val keys =
            FamilyPushCrypto.Keys(state.privateKey.unbase64(), state.publicKey.unbase64(), state.auth.unbase64())
        val alert = FamilyAlert.parse(FamilyPushCrypto.decrypt(encrypted, keys))
        if (alert?.check != null) store.update { it.copy(check = alert.check) }
        else if (alert != null) show(context, alert)
      } catch (e: GeneralSecurityException) {
        Timber.w(e, "Push not readable")
      } catch (e: IllegalArgumentException) {
        Timber.w(e, "Push not readable")
      }
    }
    return sync(context)
  }

  /** Google's answer to [signUpIfNeeded]. */
  fun onSignedUp(context: Context, registrationId: String?, error: String?): Job? {
    val store = store(context)
    val token = pushToken(registrationId, store.read().pushId)
    if (token == null) {
      Timber.w("No push address from Google: %s", error ?: "not ours")
      return null
    }
    store.update { it.copy(endpoint = PUSH_URL + token) }
    return sync(context)
  }

  /** The answer is "|ID|<our id>|:<token>"; null when it isn't for our latest request. */
  fun pushToken(registrationId: String?, pushId: String): String? {
    if (registrationId == null || pushId.isEmpty()) return null
    val prefix = "|ID|$pushId|"
    if (!registrationId.startsWith(prefix)) return null
    return registrationId.removePrefix(prefix).removePrefix(":").takeIf { it.isNotBlank() }
  }

  private fun signUpIfNeeded(context: Context, store: FamilyAlertStore) {
    val state = store.read()
    val serverKey = state.serverKey ?: return
    val now = System.currentTimeMillis()
    // Abs: a clock that was set back must not block signing up.
    if (state.endpoint != null || kotlin.math.abs(now - state.requestedAt) < SIGN_UP_RETRY_MS) return
    val pushId = UUID.randomUUID().toString().replace("-", "").take(16)
    store.update { it.copy(pushId = pushId, requestedAt = now) }
    // What Google's own library sends, with a public key instead of a Firebase project (as browsers do).
    val request =
        Intent()
            .putExtra("scope", "GCM")
            .putExtra("sender", serverKey)
            .putExtra("subscription", serverKey)
            .putExtra("X-subscription", serverKey)
            .putExtra("subtype", "wp:$pushId")
            .putExtra("X-subtype", "wp:$pushId")
            .putExtra("X-scope", "GCM")
            .putExtra("kid", "|ID|$pushId|")
            // Proves to Play services which app is asking; never sent anywhere.
            .putExtra(
                "app",
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent().setPackage("com.google.example.invalidpackage"),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
    if (!askPlayServices(context, request)) {
      // Older Play services: the answer comes to FamilyPushReceiver.
      try {
        context.sendBroadcast(request.setAction("com.google.iid.TOKEN_REQUEST").setPackage(PLAY_SERVICES))
      } catch (e: RuntimeException) {
        Timber.w(e, "Couldn't ask Google for a push address")
      }
    }
  }

  /** Asks through Play services' own connection, the way that is answered on current phones. */
  private fun askPlayServices(context: Context, request: Intent): Boolean {
    val connection =
        object : ServiceConnection {
          private var open = true

          fun close() {
            if (!open) return
            open = false
            runCatching { context.unbindService(this) }
          }

          override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val message = Message.obtain(null, 1, 1, 0)
            message.replyTo =
                Messenger(
                    Handler(Looper.getMainLooper()) { reply ->
                      val answer = reply.data?.getBundle("data")
                      onSignedUp(context, answer?.getString("registration_id"), answer?.getString("error"))
                      close()
                      true
                    })
            message.data =
                Bundle().apply {
                  putBoolean("oneWay", false)
                  putString("pkg", context.packageName)
                  putBundle("data", request.extras)
                }
            try {
              Messenger(binder).send(message)
              Timber.i("Asked Google for a push address")
            } catch (e: RemoteException) {
              Timber.w(e, "Couldn't ask Google for a push address")
              close()
            }
          }

          override fun onServiceDisconnected(name: ComponentName) = close()
        }
    val bound =
        try {
          context.bindService(
              Intent("com.google.android.c2dm.intent.REGISTER").setPackage(PLAY_SERVICES),
              connection,
              Context.BIND_AUTO_CREATE,
          )
        } catch (e: SecurityException) {
          Timber.w(e, "Play services refused")
          false
        }
    // No answer: let go; the next check-in tries again.
    if (bound) Handler(Looper.getMainLooper()).postDelayed({ connection.close() }, SIGN_UP_TIMEOUT_MS)
    else runCatching { context.unbindService(connection) }
    return bound
  }

  private fun ByteArray.base64() =
      Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

  private fun String.unbase64() = Base64.decode(this, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

  private const val PLAY_SERVICES = "com.google.android.gms"
  private const val PUSH_URL = "https://fcm.googleapis.com/fcm/send/"
  private const val SIGN_UP_TIMEOUT_MS = 60_000L
  private const val SIGN_UP_RETRY_MS = 4 * 60_000L
}
