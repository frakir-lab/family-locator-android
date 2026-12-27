package org.owntracks.android.family

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.trusted.Token
import androidx.browser.trusted.TrustedWebActivityIntentBuilder
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.owntracks.android.BuildConfig
import timber.log.Timber

/** Opens the family website (map, people, history, places) full screen, signed in as this phone's person. */
object FamilyWeb {
  /** The open connection to Chrome (kept for the life of the app process; replaced on the next open). */
  private var connection: CustomTabsServiceConnection? = null
  private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

  fun mapUrl(baseUrl: String) = "${baseUrl.trimEnd('/')}/map"

  /**
   * Adds what a tapped alert is about (?person=, ?checkin=, ?shareNow=) to the map or sign-in link.
   * Only these are taken over: any app could send the alert's address here.
   */
  fun withAlert(url: String, alertUrl: String?): Uri {
    val uri = url.toUri()
    val alert = alertUrl?.toUri()?.takeIf { it.isRelative && it.path == "/map" } ?: return uri
    val builder = uri.buildUpon()
    for (key in listOf("person", "checkin", "shareNow")) {
      alert.getQueryParameter(key)?.let { builder.appendQueryParameter(key, it) }
    }
    return builder.build()
  }

  /** Adds ?app=<version> to map and sign-in links so the map's Me tab can show this app's version. */
  private fun withAppVersion(uri: Uri): Uri {
    val path = uri.path ?: return uri
    if (!path.startsWith("/map") && !path.startsWith("/api/location/auth/phone/")) return uri
    if (uri.getQueryParameter("app") != null) return uri
    return uri.buildUpon().appendQueryParameter("app", BuildConfig.VERSION_NAME).build()
  }

  /**
   * A one-time link that signs the browser in, from this phone's own login (the one it shares locations
   * with). Null when offline or the login was replaced; the caller then opens the map page itself.
   */
  suspend fun signInUrl(baseUrl: String, username: String, password: String): String? {
    if (username.isBlank() || password.isBlank()) return null
    val base = baseUrl.trimEnd('/')
    val request =
        Request.Builder()
            .url("$base/api/location/auth/phone")
            .header("Authorization", Credentials.basic(username, password))
            .post(ByteArray(0).toRequestBody())
            .build()
    return withContext(Dispatchers.IO) {
      try {
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            Timber.w("Family map sign-in refused: HTTP %d", response.code)
            return@use null
          }
          val url =
              Json.parseToJsonElement(response.body.string()).jsonObject["url"]?.jsonPrimitive?.contentOrNull
          // Only ever open our own site.
          url?.takeIf { it.startsWith("$base/") }
        }
      } catch (e: IOException) {
        Timber.w(e, "Family map sign-in failed")
        null
      } catch (e: IllegalArgumentException) {
        Timber.w(e, "Family map sign-in reply unreadable")
        null
      }
    }
  }

  /**
   * Full screen in Chrome (a Trusted Web Activity: no address bar once the site's assetlinks.json
   * matches this app). Other browsers show it as a normal tab.
   */
  fun open(activity: Activity, target: Uri) {
    val uri = withAppVersion(target)
    // Notifications may just have been turned on or off.
    FamilyAlerts.sync(activity)
    val browser = CustomTabsClient.getPackageName(activity, listOf(CHROME), false)
    if (browser == null) {
      openPlain(activity, uri)
      return
    }
    // Chrome may then hand the website's notifications to Family Locator (FamilyNotificationService).
    Token.create(browser, activity.packageManager)?.let { FamilyTokenStore(activity).store(it) }
    // Stay connected to Chrome while the map is open (as Google's TwaLauncher does): Chrome links the
    // map to this app through the session, and that link is what lets Chrome ask FamilyNotificationService
    // about notifications. Unbinding right after launch made Chrome forget the app (alerts stayed "blocked").
    val appContext = activity.applicationContext
    connection?.let { old -> runCatching { appContext.unbindService(old) } }
    val newConnection =
        object : CustomTabsServiceConnection() {
          private var launched = false

          override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
            // Chrome reconnects after it restarts: open the map only once per tap.
            if (launched) return
            launched = true
            val session = client.newSession(null)
            try {
              if (session == null) openPlain(activity, uri)
              else TrustedWebActivityIntentBuilder(uri).build(session).launchTrustedWebActivity(activity)
            } catch (e: RuntimeException) {
              Timber.w(e, "Couldn't open the family map full screen")
              openPlain(activity, uri)
            }
          }

          override fun onServiceDisconnected(name: ComponentName) {
            if (connection === this) connection = null
          }
        }
    val bound =
        runCatching { CustomTabsClient.bindCustomTabsService(appContext, browser, newConnection) }
            .getOrDefault(false)
    if (bound) connection = newConnection else openPlain(activity, uri)
  }

  private fun openPlain(activity: Activity, uri: Uri) {
    // This app opens family-map links itself (FamilyLinkActivity), so send the link to a browser
    // explicitly, or it would come straight back here.
    val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
    val browser =
        activity.packageManager
            .resolveActivity(Intent(Intent.ACTION_VIEW, "https://example.com".toUri()), 0)
            ?.activityInfo
            ?.packageName
            ?.takeIf { it != activity.packageName && it != "android" }
    val intent = if (browser != null) view.setPackage(browser) else Intent.createChooser(view, null)
    try {
      activity.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
      Timber.w(e, "No browser to open the family map")
    }
  }

  private const val CHROME = "com.android.chrome"
}
