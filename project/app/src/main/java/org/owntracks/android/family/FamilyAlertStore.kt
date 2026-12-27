package org.owntracks.android.family

import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * What this phone needs to get alerts. Kept out of Android's backups (noBackupFilesDir): a new phone
 * must not take over the old one's push address and keys.
 */
@Serializable
data class FamilyAlertState(
    val privateKey: String = "",
    val publicKey: String = "",
    val auth: String = "",
    /** The server's public key; Google only accepts pushes signed with it. */
    val serverKey: String? = null,
    /** Names this sign-up at Google; a new one gives a new address. */
    val pushId: String = "",
    val endpoint: String? = null,
    val requestedAt: Long = 0,
    /** Answer to the server's silent test push, until the server has it. */
    val check: String? = null,
    /** Alerts shown here that the server doesn't know about yet. */
    val receipts: List<String> = emptyList(),
    /** Alerts already shown, so one that arrives twice shows once. */
    val shownIds: List<String> = emptyList(),
    /** Alarm volume to put back after the siren. */
    val volumeBefore: Int? = null,
)

class FamilyAlertStore(private val file: File) {
  private val json = Json { ignoreUnknownKeys = true }
  private var cached: FamilyAlertState? = null

  @Synchronized
  fun read(): FamilyAlertState =
      cached
          ?: (try {
                if (file.exists()) json.decodeFromString<FamilyAlertState>(file.readText()) else FamilyAlertState()
              } catch (e: IOException) {
                Timber.w(e, "Alert state unreadable")
                FamilyAlertState()
              } catch (e: IllegalArgumentException) {
                Timber.w(e, "Alert state unreadable")
                FamilyAlertState()
              })
              .also { cached = it }

  @Synchronized
  fun update(change: (FamilyAlertState) -> FamilyAlertState): FamilyAlertState {
    val before = read()
    val after = change(before)
    if (after == before) return before
    cached = after
    try {
      val temp = File(file.path + ".tmp")
      temp.writeText(json.encodeToString(FamilyAlertState.serializer(), after))
      // Android replaces the old file; Windows (unit tests) needs it gone first.
      if (!temp.renameTo(file) && !(file.delete() && temp.renameTo(file))) throw IOException("rename failed")
    } catch (e: IOException) {
      Timber.w(e, "Alert state not saved")
    }
    return after
  }

  /** True the first time only. */
  fun markShown(id: String): Boolean {
    var first = false
    update {
      first = id !in it.shownIds
      if (first) it.copy(shownIds = (it.shownIds + id).takeLast(KEEP_IDS)) else it
    }
    return first
  }

  private companion object {
    const val KEEP_IDS = 200
  }
}
