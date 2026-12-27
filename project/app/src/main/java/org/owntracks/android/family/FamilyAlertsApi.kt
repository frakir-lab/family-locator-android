package org.owntracks.android.family

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber

/** One alert, the same from a push or from a check-in. A push can also be only a silent [check]. */
@Serializable
data class FamilyAlert(
    val id: String = "",
    val receipt: String = "",
    val kind: String = "other",
    val title: String = "",
    val body: String = "",
    val url: String = "/map",
    /** When it happened (milliseconds). */
    val at: Long = 0,
    val check: String? = null,
) {
  companion object {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): FamilyAlert? =
        try {
          json.decodeFromString<FamilyAlert>(text)
        } catch (e: IllegalArgumentException) {
          Timber.w(e, "Alert unreadable")
          null
        }
  }
}

/** Tells the family server how this phone gets alerts and what it showed; gets the ones still waiting. */
class FamilyAlertsApi(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build(),
) {
  @Serializable
  data class Reply(
      val vapidPublicKey: String,
      val alerts: List<FamilyAlert> = emptyList(),
      /** The push address stopped working: get a new one. */
      val renew: Boolean = false,
      val pushReady: Boolean = false,
  )

  private val json = Json { ignoreUnknownKeys = true }

  suspend fun sync(
      username: String,
      password: String,
      state: FamilyAlertState,
      notifications: Boolean,
      appVersion: String,
  ): Reply? {
    val body = buildJsonObject {
      state.endpoint?.let { put("endpoint", it) }
      put("p256dh", state.publicKey)
      put("auth", state.auth)
      put("notifications", notifications)
      put("appVersion", appVersion)
      state.check?.let { put("check", it) }
      putJsonArray("shown") { state.receipts.forEach { add(it) } }
    }
    val request =
        Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/location/alerts/phone")
            .header("Authorization", Credentials.basic(username, password))
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    return withContext(Dispatchers.IO) {
      try {
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            Timber.w("Alert check refused: HTTP %d", response.code)
            null
          } else {
            json.decodeFromString<Reply>(response.body.string())
          }
        }
      } catch (e: IOException) {
        Timber.w("Alert check failed: %s", e.javaClass.simpleName)
        null
      } catch (e: IllegalArgumentException) {
        Timber.w(e, "Alert check reply unreadable")
        null
      }
    }
  }
}
