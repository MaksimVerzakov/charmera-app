package com.charmera.app.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SyncTimeFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

@Composable
fun SyncScreen(
  uiState: SyncUiState,
  activeCameraSource: MediaSourceKind?,
  onToggleAutoSync: (Boolean) -> Unit,
  onToggleSkipDeleted: (Boolean) -> Unit,
  onSyncNow: () -> Unit,
  onCancelSync: () -> Unit,
  onSelectCameraFolder: () -> Unit,
  onClearHistory: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val canSyncNow = activeCameraSource != null || uiState.hasPersistedCameraFolder

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.surfaceCanvas)
      .verticalScroll(rememberScrollState())
      .padding(CharmeraSpacing.Lg),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
  ) {
    // Primary One-Way Sync Control Panel
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(CharmeraShapes.Panel)
        .background(colors.surfaceSpec)
        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
        .padding(CharmeraSpacing.Xl),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "One-Way Auto-Sync",
          style = CharmeraTheme.type.headline,
          color = colors.inkPrimary,
        )
        CharmeraStatusBadge(
          label = when {
            uiState.isRunning -> "SYNCING"
            uiState.settings.autoSyncOnConnect -> "AUTO ON"
            else -> "MANUAL"
          },
          tone = when {
            uiState.isRunning -> StatusBadgeTone.Warning
            uiState.settings.autoSyncOnConnect -> StatusBadgeTone.Success
            else -> StatusBadgeTone.Neutral
          },
          showDot = true,
        )
      }

      Text(
        text = "Copies only new Charmera photos (EXIF repaired) and AVI clips (transcoded to MP4) to your phone. Clearing your camera never deletes phone media.",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )

      if (uiState.isRunning) {
        val frac = uiState.progressFraction
        if (frac != null) {
          LinearProgressIndicator(
            progress = { frac },
            modifier = Modifier.fillMaxWidth(),
            color = colors.brandYellow,
            trackColor = colors.borderHairline,
          )
        } else {
          LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = colors.brandYellow,
            trackColor = colors.borderHairline,
          )
        }
        Text(
          text = (uiState.progressText ?: "Syncing...").uppercase(),
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkPrimary,
        )
      }

      if (uiState.lastWorkerError != null) {
        CharmeraStatusBadge(
          label = uiState.lastWorkerError,
          tone = StatusBadgeTone.Error,
        )
      }

      if (uiState.isRunning) {
        CharmeraPillButton(
          text = "Cancel Sync",
          onClick = onCancelSync,
          variant = CharmeraButtonVariant.Outlined,
          modifier = Modifier.fillMaxWidth(),
        )
      } else if (canSyncNow) {
        CharmeraPillButton(
          text = if (activeCameraSource == MediaSourceKind.DemoRoll) "Sync Demo Roll Now" else "Sync Camera Now",
          onClick = onSyncNow,
          variant = CharmeraButtonVariant.Primary,
          modifier = Modifier.fillMaxWidth(),
        )
      } else {
        CharmeraPillButton(
          text = "Select Camera Folder to Sync",
          onClick = onSelectCameraFolder,
          variant = CharmeraButtonVariant.Accent,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      HorizontalDivider(thickness = CharmeraBorders.Hairline, color = colors.borderHairline)

      SyncToggleRow(
        title = "Auto-Sync on Connect",
        subtitle = "Automatically import new shots whenever Charmera connects.",
        checked = uiState.settings.autoSyncOnConnect,
        onCheckedChange = onToggleAutoSync,
      )

      HorizontalDivider(thickness = CharmeraBorders.Hairline, color = colors.borderHairline)

      SyncToggleRow(
        title = "Skip Deleted Phone Items",
        subtitle = "Do not re-import shots you previously synced and deleted from your phone.",
        checked = uiState.settings.skipDeletedFromPhone,
        onCheckedChange = onToggleSkipDeleted,
      )
    }

    val lastSyncTime = uiState.settings.lastSyncEpochMs?.let { ms ->
      Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(SyncTimeFormatter)
    } ?: "Never"

    CharmeraSpecCard(
      title = "Sync Ledger Status",
      rows = listOf(
        SpecRow("Saved in Ledger", "${uiState.history.size} item(s)", monoValue = true),
        SpecRow("Last Sync", lastSyncTime, monoValue = true),
        SpecRow("Last Result", uiState.settings.lastSyncSummary ?: "No sync runs yet"),
        SpecRow("Direction", "Camera → Phone (Strictly Read-Only)"),
        SpecRow("Empty Card Rule", "Never Deletes Phone Media"),
      ),
    )

    // Sync History List
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(CharmeraShapes.Panel)
        .background(colors.surfaceSpec)
        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
        .padding(CharmeraSpacing.Xl),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Sync History",
          style = CharmeraTheme.type.title,
          color = colors.inkPrimary,
        )
        if (uiState.history.isNotEmpty() && !uiState.isRunning) {
          CharmeraPillButton(
            text = "Reset Ledger",
            onClick = onClearHistory,
            variant = CharmeraButtonVariant.Outlined,
          )
        }
      }

      if (uiState.history.isEmpty()) {
        Text(
          text = "No shots synced yet. Tap Sync Camera Now or save individual photos and videos from the Camera tab.",
          style = CharmeraTheme.type.body,
          color = colors.inkSecondary,
        )
      } else {
        uiState.history.take(30).forEachIndexed { idx, entry ->
          if (idx > 0) {
            HorizontalDivider(thickness = CharmeraBorders.Hairline, color = colors.borderHairline)
          }
          SyncHistoryRow(entry = entry)
        }
      }
    }
  }
}

@Composable
private fun SyncToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  val colors = CharmeraTheme.colors
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .padding(end = CharmeraSpacing.Md),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
    ) {
      Text(
        text = title,
        style = CharmeraTheme.type.title,
        color = colors.inkPrimary,
      )
      Text(
        text = subtitle,
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(
        checkedThumbColor = colors.inkPrimary,
        checkedTrackColor = colors.brandYellow,
        uncheckedThumbColor = colors.inkSecondary,
        uncheckedTrackColor = colors.surfaceCanvas,
      ),
    )
  }
}

@Composable
private fun SyncHistoryRow(entry: SyncHistoryEntry) {
  val colors = CharmeraTheme.colors
  val shotFormatted = Instant.ofEpochMilli(entry.shotEpochMs)
    .atZone(ZoneId.systemDefault())
    .format(SyncTimeFormatter)

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .padding(end = CharmeraSpacing.Sm),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
    ) {
      Text(
        text = entry.displayName,
        style = CharmeraTheme.type.body,
        color = colors.inkPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "SHOT $shotFormatted · ${entry.relativePath}",
        style = CharmeraTheme.type.monoMeta,
        color = colors.inkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    CharmeraStatusBadge(
      label = if (entry.type == MediaType.Video) "MP4" else "JPG",
      tone = if (entry.type == MediaType.Video) StatusBadgeTone.Video else StatusBadgeTone.Success,
      showDot = entry.type == MediaType.Video,
    )
  }
}
