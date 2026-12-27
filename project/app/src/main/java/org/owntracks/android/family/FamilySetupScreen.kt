package org.owntracks.android.family

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.owntracks.android.R

/** Colours shared with the Family Locator website. */
internal object FamilyColors {
  val Ink = Color(0xFF0F172A)
  val Body = Color(0xFF334155)
  val Muted = Color(0xFF64748B)
  val Accent = Color(0xFF2563EB)
  val Page = Color(0xFFF8FAFC)
  val Track = Color(0xFFE2E8F0)
  val NoticeBg = Color(0xFFFFFBEB)
  val NoticeBorder = Color(0xFFFCD34D)
  val NoticeText = Color(0xFF78350F)
  val OkBg = Color(0xFFECFDF5)
  val OkText = Color(0xFF065F46)
}

data class FamilySetupActions(
    val onConnect: (String) -> Unit = {},
    val onAllowLocation: () -> Unit = {},
    val onAllowBackgroundLocation: () -> Unit = {},
    val onAllowNotifications: () -> Unit = {},
    val onAllowBattery: () -> Unit = {},
    val onSkip: (FamilyStep) -> Unit = {},
    val onRetryFirstLocation: () -> Unit = {},
    val onFinish: () -> Unit = {},
)

@Composable
fun FamilySetupScreen(state: FamilySetupState, actions: FamilySetupActions) {
  Column(
      Modifier.fillMaxSize()
          .background(FamilyColors.Page)
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Progress(state)
    when (state.step) {
      FamilyStep.CONNECT -> ConnectStep(state, actions)
      FamilyStep.LOCATION ->
          ApprovalStep(
              title = R.string.family_location_title,
              body = R.string.family_location_body,
              button = R.string.family_location_button,
              onAllow = actions.onAllowLocation,
          )
      FamilyStep.BACKGROUND_LOCATION ->
          ApprovalStep(
              title = R.string.family_background_title,
              body =
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) R.string.family_background_body
                  else R.string.family_background_body_android10,
              button = R.string.family_background_button,
              onAllow = actions.onAllowBackgroundLocation,
              skipNote = R.string.family_background_skip_note,
              onSkip = { actions.onSkip(FamilyStep.BACKGROUND_LOCATION) },
          )
      FamilyStep.NOTIFICATIONS ->
          ApprovalStep(
              title = R.string.family_notifications_title,
              body = R.string.family_notifications_body,
              button = R.string.family_notifications_button,
              onAllow = actions.onAllowNotifications,
              onSkip = { actions.onSkip(FamilyStep.NOTIFICATIONS) },
          )
      FamilyStep.BATTERY ->
          ApprovalStep(
              title = R.string.family_battery_title,
              body = R.string.family_battery_body,
              button = R.string.family_battery_button,
              onAllow = actions.onAllowBattery,
              skipNote = R.string.family_battery_skip_note,
              onSkip = { actions.onSkip(FamilyStep.BATTERY) },
          )
      FamilyStep.DONE -> DoneStep(state, actions)
    }
  }
}

@Composable
private fun Progress(state: FamilySetupState) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      state.steps.forEachIndexed { index, _ ->
        Box(
            Modifier.weight(1f)
                .height(6.dp)
                .background(
                    if (index < state.stepNumber) FamilyColors.Accent else FamilyColors.Track,
                    RoundedCornerShape(3.dp),
                ),
        )
      }
    }
    Text(
        stringResource(R.string.family_step_of, state.stepNumber, state.steps.size),
        color = FamilyColors.Muted,
        fontSize = 14.sp,
    )
    if (state.step != FamilyStep.CONNECT && !state.familyName.isNullOrBlank()) {
      Text(
          stringResource(R.string.family_connected_to, state.familyName),
          color = FamilyColors.OkText,
          fontSize = 14.sp,
          fontWeight = FontWeight.SemiBold,
      )
    }
  }
}

@Composable
internal fun Title(@StringRes text: Int) {
  Text(
      stringResource(text),
      color = FamilyColors.Ink,
      fontSize = 26.sp,
      lineHeight = 32.sp,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.semantics { heading() },
  )
}

@Composable
internal fun Body(text: String) {
  Text(text, color = FamilyColors.Body, fontSize = 17.sp, lineHeight = 25.sp)
}

@Composable
internal fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
  Button(
      onClick = onClick,
      enabled = enabled,
      modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
      shape = RoundedCornerShape(12.dp),
      colors = ButtonDefaults.buttonColors(containerColor = FamilyColors.Accent, contentColor = Color.White),
  ) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
  }
}

@Composable
internal fun SecondaryText(text: String, onClick: () -> Unit) {
  TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
    Text(text, color = FamilyColors.Body, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
internal fun Notice(text: String, ok: Boolean = false) {
  Text(
      text,
      color = if (ok) FamilyColors.OkText else FamilyColors.NoticeText,
      fontSize = 15.sp,
      lineHeight = 21.sp,
      modifier =
          Modifier.fillMaxWidth()
              .background(if (ok) FamilyColors.OkBg else FamilyColors.NoticeBg, RoundedCornerShape(10.dp))
              .then(
                  if (ok) Modifier
                  else Modifier.border(1.dp, FamilyColors.NoticeBorder, RoundedCornerShape(10.dp)),
              )
              .padding(12.dp)
              .semantics { liveRegion = LiveRegionMode.Polite },
  )
}

@Composable
private fun ColumnScope.ConnectStep(state: FamilySetupState, actions: FamilySetupActions) {
  var link by rememberSaveable { mutableStateOf("") }
  Title(R.string.family_connect_title)
  if (state.connecting) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      CircularProgressIndicator(Modifier.size(28.dp), color = FamilyColors.Accent, strokeWidth = 3.dp)
      Body(stringResource(R.string.family_connecting))
    }
    return
  }
  Body(stringResource(R.string.family_connect_body))
  OutlinedTextField(
      value = link,
      onValueChange = { link = it },
      label = { Text(stringResource(R.string.family_connect_field)) },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
      keyboardActions = KeyboardActions(onGo = { actions.onConnect(link) }),
      colors =
          OutlinedTextFieldDefaults.colors(
              focusedTextColor = FamilyColors.Ink,
              unfocusedTextColor = FamilyColors.Ink,
              focusedBorderColor = FamilyColors.Accent,
              focusedLabelColor = FamilyColors.Accent,
          ),
      modifier = Modifier.fillMaxWidth(),
  )
  state.error?.let { Notice(it) }
  PrimaryButton(stringResource(R.string.family_connect_button), enabled = link.isNotBlank()) {
    actions.onConnect(link)
  }
}

@Composable
private fun ApprovalStep(
    @StringRes title: Int,
    @StringRes body: Int,
    @StringRes button: Int,
    onAllow: () -> Unit,
    @StringRes skipNote: Int? = null,
    onSkip: (() -> Unit)? = null,
) {
  Title(title)
  Body(stringResource(body))
  Spacer(Modifier.height(4.dp))
  PrimaryButton(stringResource(button), onClick = onAllow)
  if (onSkip != null) {
    SecondaryText(stringResource(R.string.family_skip), onSkip)
    skipNote?.let {
      Text(stringResource(it), color = FamilyColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
  }
}

@Composable
private fun DoneStep(state: FamilySetupState, actions: FamilySetupActions) {
  when (state.firstLocation) {
    FirstLocation.ARRIVED -> {
      Title(R.string.family_done_title)
      Body(
          stringResource(
              R.string.family_done_body,
              state.familyName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.family_your_family),
          ),
      )
      Notice(stringResource(R.string.family_done_tip), ok = true)
      PrimaryButton(stringResource(R.string.family_finish), onClick = actions.onFinish)
    }
    FirstLocation.SLOW -> {
      Title(R.string.family_slow_title)
      Body(stringResource(R.string.family_slow_body))
      PrimaryButton(stringResource(R.string.family_try_again), onClick = actions.onRetryFirstLocation)
      SecondaryText(stringResource(R.string.family_finish_anyway), actions.onFinish)
    }
    FirstLocation.NOT_STARTED,
    FirstLocation.WAITING -> {
      Title(R.string.family_sending_title)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(28.dp), color = FamilyColors.Accent, strokeWidth = 3.dp)
        Body(stringResource(R.string.family_sending_body))
      }
      // Always a way out, even if the check is slow (sharing keeps working in the background).
      SecondaryText(stringResource(R.string.family_finish_anyway), actions.onFinish)
    }
  }
}

@Preview(name = "Connect")
@Composable
private fun ConnectPreview() {
  FamilySetupScreen(FamilySetupState(steps = familySteps(34)), FamilySetupActions())
}

@Preview(name = "All the time")
@Composable
private fun BackgroundPreview() {
  FamilySetupScreen(
      FamilySetupState(steps = familySteps(34), step = FamilyStep.BACKGROUND_LOCATION, familyName = "Smith family"),
      FamilySetupActions(),
  )
}
