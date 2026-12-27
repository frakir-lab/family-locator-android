package org.owntracks.android.family

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.owntracks.android.BuildConfig
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageConfiguration
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.RequirementsChecker
import timber.log.Timber

enum class FirstLocation {
  NOT_STARTED,
  WAITING,
  ARRIVED,
  SLOW,
}

data class FamilySetupState(
    val steps: List<FamilyStep>,
    val step: FamilyStep = FamilyStep.CONNECT,
    val grants: Grants = Grants(),
    val connecting: Boolean = false,
    val error: String? = null,
    val name: String? = null,
    val familyName: String? = null,
    val firstLocation: FirstLocation = FirstLocation.NOT_STARTED,
    /**
     * Setup was already finished and no new link was opened: the person came back only to turn
     * sharing back on (for example "Allow all the time"). There's no first location to wait for.
     */
    val repair: Boolean = false,
) {
  val stepNumber: Int
    get() = steps.indexOf(step) + 1
}

/** Drives the Family Locator setup: connect from a setup link, then one approval per screen. */
@HiltViewModel
class FamilySetupViewModel
@Inject
constructor(
    private val preferences: Preferences,
    private val parser: Parser,
    private val requirementsChecker: RequirementsChecker,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
  private val api = FamilySetupApi(BuildConfig.FAMILY_SITE_URL)
  private val store: SharedPreferences =
      context.getSharedPreferences("family_setup", Context.MODE_PRIVATE)
  private val skipped = mutableSetOf<FamilyStep>()
  private var pollJob: Job? = null

  private val mutableState =
      MutableStateFlow(
          FamilySetupState(
              steps = familySteps(Build.VERSION.SDK_INT),
              name = store.getString(KEY_NAME, null),
              familyName = store.getString(KEY_FAMILY, null),
              repair = preferences.setupCompleted,
          ),
      )
  val state: StateFlow<FamilySetupState> = mutableState.asStateFlow()

  init {
    refresh()
  }

  /** Re-reads what's granted (it can change in Settings) and moves past anything already done. */
  fun refresh() {
    val grants = currentGrants()
    mutableState.update {
      val step =
          if (it.step == FamilyStep.DONE) FamilyStep.DONE
          else nextStep(it.steps, it.step, grants, skipped)
      it.copy(grants = grants, step = step)
    }
    if (state.value.step == FamilyStep.DONE) onReachedDone()
  }

  fun skip(step: FamilyStep) {
    skipped += step
    refresh()
  }

  /** Connects with a setup link (opened from the link itself, or pasted). */
  fun connect(linkOrToken: String) {
    val token =
        SetupLink.token(linkOrToken, BuildConfig.FAMILY_SITE_HOST)
            ?: linkOrToken.trim().takeIf { TOKEN.matches(it) }
    if (token == null) {
      mutableState.update { it.copy(error = BAD_LINK_ERROR) }
      return
    }
    if (state.value.connecting) return
    mutableState.update {
      it.copy(
          connecting = true,
          error = null,
          step = FamilyStep.CONNECT,
          firstLocation = FirstLocation.NOT_STARTED,
          repair = false,
      )
    }
    // A new link means a new phone password: go through Connect (and anything not granted) again.
    preferences.setupCompleted = false
    viewModelScope.launch {
      when (val issued = api.issue(token)) {
        is FamilySetupApi.Result.Failed ->
            mutableState.update { it.copy(connecting = false, error = issued.message) }
        is FamilySetupApi.Result.Ok -> {
          val imported = importConfiguration(issued.value.configJson)
          if (!imported) {
            mutableState.update { it.copy(connecting = false, error = BAD_LINK_ERROR) }
            return@launch
          }
          store.edit {
            putString(KEY_TOKEN, token)
            putString(KEY_ISSUED_AT, issued.value.issuedAt)
            putBoolean(KEY_CONNECTED, true)
          }
          (api.info(token) as? FamilySetupApi.Result.Ok)?.value?.let { info ->
            store.edit {
              putString(KEY_NAME, info.name)
              putString(KEY_FAMILY, info.familyName)
            }
            mutableState.update { it.copy(name = info.name, familyName = info.familyName) }
          }
          mutableState.update { it.copy(connecting = false) }
          refresh()
        }
      }
    }
  }

  /** The screen sent the first location; wait for the family site to receive it. */
  fun onFirstLocationRequested() {
    val token = store.getString(KEY_TOKEN, null)
    val issuedAt =
        store.getString(KEY_ISSUED_AT, null)?.let { runCatching { Instant.parse(it) }.getOrNull() }
    if (token == null || issuedAt == null) {
      // Never leave the spinner running: without the saved link there's nothing to check.
      Timber.w("Family setup: no saved link to check the first location")
      mutableState.update { it.copy(firstLocation = FirstLocation.SLOW) }
      return
    }
    pollJob?.cancel()
    mutableState.update { it.copy(firstLocation = FirstLocation.WAITING) }
    pollJob =
        viewModelScope.launch {
          val deadline = System.currentTimeMillis() + FIRST_LOCATION_TIMEOUT_MS
          while (System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            val info =
                when (val r = api.info(token)) {
                  is FamilySetupApi.Result.Ok -> r
                  is FamilySetupApi.Result.Failed -> {
                    Timber.w("Family setup: first-location check failed: %s", r.message)
                    continue
                  }
                }
            val last = info.value.lastReceivedAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
            if (last != null && !last.isBefore(issuedAt.minusSeconds(5))) {
              mutableState.update { it.copy(firstLocation = FirstLocation.ARRIVED) }
              return@launch
            }
          }
          mutableState.update { it.copy(firstLocation = FirstLocation.SLOW) }
        }
  }

  private fun onReachedDone() {
    preferences.setupCompleted = true
  }

  private suspend fun importConfiguration(configJson: String): Boolean =
      withContext(Dispatchers.IO) {
        try {
          val message = parser.fromJson(configJson.toByteArray()) as? MessageConfiguration
          if (message == null) {
            false
          } else {
            preferences.importConfiguration(message)
            true
          }
        } catch (e: Exception) {
          Timber.e(e, "Family setup configuration couldn't be imported")
          false
        }
      }

  private fun currentGrants(): Grants {
    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return Grants(
        connected = store.getBoolean(KEY_CONNECTED, false),
        location = requirementsChecker.hasLocationPermissions(),
        backgroundLocation = requirementsChecker.hasBackgroundLocationPermission(),
        notifications = requirementsChecker.hasNotificationPermissions(),
        batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName),
    )
  }

  companion object {
    private val TOKEN = Regex("^[A-Za-z0-9_-]{32}$")
    private const val KEY_TOKEN = "token"
    private const val KEY_ISSUED_AT = "issuedAt"
    private const val KEY_CONNECTED = "connected"
    private const val KEY_NAME = "name"
    private const val KEY_FAMILY = "familyName"
    private const val POLL_MS = 5_000L
    private const val FIRST_LOCATION_TIMEOUT_MS = 90_000L
    const val BAD_LINK_ERROR =
        "That isn't a Family Locator setup link. Open the link your family admin sent you, or copy it from the message and paste it here."
  }
}
