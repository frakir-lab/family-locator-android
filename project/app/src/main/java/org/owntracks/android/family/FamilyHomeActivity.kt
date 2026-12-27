package org.owntracks.android.family

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.owntracks.android.BuildConfig
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.theme.OwnTracksTheme

/**
 * Family Locator's home: opening the app goes straight to the family map (the website, signed in
 * with this phone's own login). Coming back from the map shows whether sharing is on.
 */
@AndroidEntryPoint
class FamilyHomeActivity : AppCompatActivity(), ServiceStarter by ServiceStarter.Impl() {
  @Inject lateinit var preferences: Preferences
  @Inject lateinit var requirementsChecker: RequirementsChecker

  private var opening by mutableStateOf(false)
  private var sharingOk by mutableStateOf(true)

  /** The map was handed to Chrome and hasn't been closed yet. */
  private var mapOpen = false
  /** The map has covered this screen (so coming back here means it was closed). */
  private var leftForMap = false
  /** Sent to the background after the map closed: opening the app again goes back to the map. */
  private var minimized = false
  /** What the tapped alert was about; used once. */
  private var alertUrl: String? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
    )
    super.onCreate(savedInstanceState)
    if (!preferences.setupCompleted) {
      startActivity(Intent(this, FamilySetupActivity::class.java))
      finish()
      return
    }
    // Make sure sharing is running (the old start screen did this; after an update or a force stop
    // nothing else might).
    startService(this)
    val familyName =
        getSharedPreferences("family_setup", Context.MODE_PRIVATE).getString("familyName", null)
    setContent {
      OwnTracksTheme {
        FamilyHomeScreen(
            familyName = familyName,
            sharingOk = sharingOk,
            opening = opening,
            onOpenMap = ::openFamilyMap,
            onFixSharing = { startActivity(Intent(this, FamilySetupActivity::class.java)) },
        )
      }
    }
    if (savedInstanceState == null) {
      alertUrl = intent.getStringExtra(FamilyAlertNotifier.EXTRA_URL)
      openFamilyMap()
    }
  }

  override fun onResume() {
    super.onResume()
    sharingOk =
        requirementsChecker.hasLocationPermissions() &&
            requirementsChecker.hasBackgroundLocationPermission()
    when {
      minimized -> {
        // Opened again from the launcher or recent apps: straight back to the map.
        minimized = false
        openFamilyMap()
      }
      leftForMap -> {
        // Back from the map. When sharing is fine there's nothing to show here, so step aside like
        // the Home button does (sharing keeps running in the background). Otherwise stay and show
        // what to fix.
        leftForMap = false
        mapOpen = false
        if (sharingOk) {
          minimized = true
          moveTaskToBack(true)
        }
      }
    }
  }

  override fun onStop() {
    super.onStop()
    if (mapOpen) leftForMap = true
  }

  private fun openFamilyMap() {
    if (opening) return
    opening = true
    lifecycleScope.launch {
      val base = BuildConfig.FAMILY_SITE_URL
      val url =
          FamilyWeb.signInUrl(base, preferences.username, preferences.password) ?: FamilyWeb.mapUrl(base)
      mapOpen = true
      FamilyWeb.open(this@FamilyHomeActivity, FamilyWeb.withAlert(url, alertUrl))
      alertUrl = null
      opening = false
    }
  }
}

@Composable
private fun FamilyHomeScreen(
    familyName: String?,
    sharingOk: Boolean,
    opening: Boolean,
    onOpenMap: () -> Unit,
    onFixSharing: () -> Unit,
) {
  val family = familyName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.family_your_family)
  Column(
      Modifier.fillMaxSize()
          .background(FamilyColors.Page)
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Title(R.string.family_home_title)
    if (sharingOk) {
      Notice(stringResource(R.string.family_home_sharing, family), ok = true)
    } else {
      Notice(stringResource(R.string.family_home_paused))
      PrimaryButton(stringResource(R.string.family_home_fix), onClick = onFixSharing)
    }
    if (opening) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(28.dp), color = FamilyColors.Accent, strokeWidth = 3.dp)
        Body(stringResource(R.string.family_home_opening))
      }
    } else if (sharingOk) {
      PrimaryButton(stringResource(R.string.family_home_open_map), onClick = onOpenMap)
    } else {
      SecondaryText(stringResource(R.string.family_home_open_map), onOpenMap)
    }
    Body(stringResource(R.string.familyAppVersion, BuildConfig.VERSION_NAME))
  }
}
