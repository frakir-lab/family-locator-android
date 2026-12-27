package org.owntracks.android.family

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Talks to the family site's phone setup link API (the same one the setup web page uses). */
class FamilySetupApi(
    private val baseUrl: String,
    private val client: OkHttpClient =
        OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
) {
  sealed interface Result<out T> {
    data class Ok<T>(val value: T) : Result<T>

    data class Failed(val message: String) : Result<Nothing>
  }

  /** A fresh phone login for this person, as an OwnTracks configuration. */
  data class Issued(val configJson: String, val issuedAt: String)

  /** Who the link is for, and when their phone last sent a location. */
  data class Info(val name: String, val familyName: String, val lastReceivedAt: String?)

  /** Issues the phone login. Each call replaces the person's previous phone password. */
  suspend fun issue(token: String): Result<Issued> =
      call(Request.Builder().url(url(token)).post(ByteArray(0).toRequestBody()).build()) { json ->
        val config = json.string("configJson")
        val issuedAt = json.string("issuedAt")
        if (config == null || issuedAt == null) null else Issued(config, issuedAt)
      }

  suspend fun info(token: String): Result<Info> =
      call(Request.Builder().url(url(token)).get().build()) { json ->
        val name = json.string("name") ?: return@call null
        Info(name, json.string("familyName") ?: "", json.string("lastReceivedAt"))
      }

  private fun url(token: String) = "${baseUrl.trimEnd('/')}/api/location/phone-setup/$token"

  private suspend fun <T> call(request: Request, read: (JsonObject) -> T?): Result<T> =
      withContext(Dispatchers.IO) {
        try {
          client.newCall(request).execute().use { response ->
            val json = response.jsonOrNull()
            when {
              response.isSuccessful -> read(json ?: JsonObject(emptyMap()))?.let { Result.Ok(it) }
                      ?: Result.Failed(GENERIC_ERROR)
              response.code == 404 -> Result.Failed(EXPIRED_ERROR)
              response.code == 429 -> Result.Failed(TOO_MANY_ERROR)
              else -> Result.Failed(json?.string("error") ?: GENERIC_ERROR)
            }
          }
        } catch (_: IOException) {
          Result.Failed(OFFLINE_ERROR)
        }
      }

  private fun Response.jsonOrNull(): JsonObject? =
      try {
        Json.parseToJsonElement(body.string()).jsonObject
      } catch (_: Exception) {
        null
      }

  private fun JsonObject.string(key: String): String? =
      try {
        this[key]?.jsonPrimitive?.contentOrNull
      } catch (_: IllegalArgumentException) {
        null
      }

  companion object {
    const val EXPIRED_ERROR =
        "This setup link has expired or was replaced. Ask your family admin for a new one."
    const val TOO_MANY_ERROR = "Too many tries. Wait a few minutes, then try again."
    const val OFFLINE_ERROR =
        "Couldn't reach Family Locator. Check that you're online, then try again."
    const val GENERIC_ERROR = "Something went wrong connecting your phone. Try again in a moment."
  }
}
