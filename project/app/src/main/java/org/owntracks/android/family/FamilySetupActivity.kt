package org.owntracks.android.family

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.ui.mixins.BackgroundLocationPermissionRequester
import org.owntracks.android.ui.mixins.LocationPermissionRequester
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.theme.OwnTracksTheme

/**
 * Family Locator setup: opened from a setup link (https://<family site>/setup/<token>) or as the
 * first screen. Connects by itself, then asks for one approval per screen.
 */
@AndroidEntryPoint
class FamilySetupActivity : AppCompatActivity(), ServiceStarter by ServiceStarter.Impl() {
  private val viewModel: FamilySetupViewModel by viewModels()

  private val locationPermissionRequester =
      LocationPermissionRequester(this, { viewModel.refresh() }, { viewModel.skip(FamilyStep.LOCATION) })

  private val backgroundLocationPermissionRequester =
      BackgroundLocationPermissionRequester(
          this,
          { viewModel.refresh() },
          { viewModel.refresh() },
      )

  private val notificationPermissionRequest =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.refresh() else viewModel.skip(FamilyStep.NOTIFICATIONS)
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    // Dark system bar icons on the light setup screens, whatever the phone's theme.
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
    )
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) handleLink(intent)

    val actions =
        FamilySetupActions(
            onConnect = viewModel::connect,
            onAllowLocation = {
              locationPermissionRequester.requestLocationPermissions(0, this) { false }
            },
            onAllowBackgroundLocation = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                backgroundLocationPermissionRequester.requestLocationPermissions(this) { false }
              }
            },
            onAllowNotifications = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionRequest.launch(POST_NOTIFICATIONS)
              }
            },
            onAllowBattery = ::askForUnrestrictedBattery,
            onSkip = viewModel::skip,
            onRetryFirstLocation = ::sendFirstLocation,
            onFinish = ::openMap,
        )
    setContent {
      OwnTracksTheme {
        val state by viewModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(state.step, state.firstLocation) {
          if (state.step == FamilyStep.DONE && state.firstLocation == FirstLocation.NOT_STARTED) {
            if (state.repair) backToHome() else sendFirstLocation()
          }
        }
        FamilySetupScreen(state, actions)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleLink(intent)
  }

  override fun onResume() {
    super.onResume()
    // Coming back from Settings: move on if the approval was given there.
    viewModel.refresh()
  }

  private fun handleLink(intent: Intent?) {
    val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
    viewModel.connect(link)
  }

  private fun sendFirstLocation() {
    // Set the service up first (location updates, check-ins, and the sender that empties the queue).
    // A service whose very first start is SEND_LOCATION_USER only queues the location: nothing sends
    // it until something else starts the service properly.
    startService(this)
    startService(this, BackgroundService.INTENT_ACTION_SEND_LOCATION_USER)
    viewModel.onFirstLocationRequested()
  }

  /**
   * Sharing was turned back on (setup was already finished): send a fresh location and go back to the
   * home screen. The saved setup link may have expired or been replaced, so don't wait on it.
   */
  private fun backToHome() {
    startService(this)
    startService(this, BackgroundService.INTENT_ACTION_SEND_LOCATION_USER)
    if (isTaskRoot) openMap() else finish()
  }

  // The app's job is background location sharing, which is what this exemption is for.
  @SuppressLint("BatteryLife")
  private fun askForUnrestrictedBattery() {
    try {
      startActivity(
          Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri()),
      )
    } catch (_: ActivityNotFoundException) {
      try {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
      } catch (_: ActivityNotFoundException) {
        viewModel.skip(FamilyStep.BATTERY)
      }
    }
  }

  private fun openMap() {
    startActivity(
        Intent(this, FamilyHomeActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
        },
    )
    finish()
  }
}
