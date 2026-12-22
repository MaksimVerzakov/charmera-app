package com.charmera.app.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.charmera.app.R
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * Minimal Settings sheet opened from the top-right Charmera icon in the header.
 * Modeled after Google Photos' clean account sheet on Kodak Charmera's light canvas:
 * 1. Select your Charmera (Blind-Box colorway)
 * 2. Sync status
 * 3. Clean up Charmera button
 * 4. App version footer
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharmeraSettingsSheet(
  selectedEdition: BlindBoxEdition,
  syncState: SyncUiState,
  isDeviceConnected: Boolean,
  appVersionName: String,
  cleanupNotice: String?,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onSyncNow: () -> Unit,
  onCancelSync: () -> Unit,
  onCleanUpCharmera: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val canSyncNow = isDeviceConnected || syncState.hasConnectedCamera

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceCanvas,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      // Top sheet header with right-aligned close button (Google Photos sheet layout)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Settings",
          style = CharmeraTheme.type.headline,
          color = colors.inkPrimary,
        )
        IconButton(onClick = onClose) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "Close settings",
            tint = colors.inkPrimary,
          )
        }
      }

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
      ) {
        // 1. Select your Charmera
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
          ) {
            Box(
              modifier = Modifier
                .size(CharmeraSpacing.Xxl + CharmeraSpacing.Lg)
                .clip(CharmeraShapes.Full)
                .background(selectedEdition.headerBg)
                .border(CharmeraBorders.Emphasis, colors.inkPrimary, CharmeraShapes.Full)
                .padding(CharmeraSpacing.Xs),
              contentAlignment = Alignment.Center,
            ) {
              Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
            }
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
            ) {
              Text(
                text = "Select your Charmera",
                style = CharmeraTheme.type.title,
                color = colors.inkPrimary,
              )
              Text(
                text = selectedEdition.displayName,
                style = CharmeraTheme.type.body,
                color = colors.inkSecondary,
              )
            }
          }

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            BlindBoxEdition.entries.forEach { edition ->
              val isSelected = edition == selectedEdition
              Row(
                modifier = Modifier
                  .clip(CharmeraShapes.Pill)
                  .background(if (isSelected) colors.inkPrimary else colors.surfaceCanvas)
                  .border(
                    width = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline,
                    color = if (isSelected) colors.inkPrimary else colors.borderHairline,
                    shape = CharmeraShapes.Pill,
                  )
                  .clickable(role = Role.RadioButton) { onSelectEdition(edition) }
                  .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
              ) {
                Box(
                  modifier = Modifier
                    .size(CharmeraSpacing.Md)
                    .clip(CharmeraShapes.Full)
                    .background(edition.headerBg)
                    .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full),
                )
                Text(
                  text = edition.displayName,
                  style = CharmeraTheme.type.label,
                  color = if (isSelected) colors.inkInverse else colors.inkPrimary,
                )
              }
            }
          }
        }

        // 2. Sync status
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
          ) {
            val statusIcon = when {
              syncState.isRunning -> Icons.Outlined.Sync
              canSyncNow -> Icons.Outlined.CheckCircle
              else -> Icons.Outlined.UsbOff
            }
            val statusTint = when {
              syncState.isRunning -> colors.inkPrimary
              canSyncNow -> colors.statusSuccess
              else -> colors.inkSecondary
            }

            Icon(
              imageVector = statusIcon,
              contentDescription = null,
              tint = statusTint,
              modifier = Modifier.size(CharmeraSpacing.Xl),
            )
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
            ) {
              Text(
                text = "Sync status",
                style = CharmeraTheme.type.title,
                color = colors.inkPrimary,
              )
              Text(
                text = when {
                  syncState.isRunning -> syncState.progressText ?: "Syncing from Charmera..."
                  canSyncNow -> syncState.settings.lastSyncSummary ?: "Charmera connected · Up to date"
                  else -> syncState.settings.lastSyncSummary ?: "Not connected · Plug in over USB-C"
                },
                style = CharmeraTheme.type.body,
                color = colors.inkSecondary,
              )
            }
          }

          if (syncState.isRunning) {
            if (syncState.progressFraction != null) {
              LinearProgressIndicator(
                progress = { syncState.progressFraction.coerceIn(0f, 1f) },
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
            CharmeraPillButton(
              text = "Cancel Sync",
              onClick = onCancelSync,
              variant = CharmeraButtonVariant.Outlined,
              modifier = Modifier.fillMaxWidth(),
            )
          } else {
            if (syncState.lastWorkerError != null) {
              Text(
                text = syncState.lastWorkerError,
                style = CharmeraTheme.type.body,
                color = colors.statusError,
              )
            }
            if (canSyncNow) {
              CharmeraPillButton(
                text = "Sync Now",
                onClick = onSyncNow,
                variant = CharmeraButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }

        // 3. Clean up Charmera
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteSweep,
              contentDescription = null,
              tint = colors.inkPrimary,
              modifier = Modifier.size(CharmeraSpacing.Xl),
            )
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
            ) {
              Text(
                text = "Clean up Charmera",
                style = CharmeraTheme.type.title,
                color = colors.inkPrimary,
              )
              Text(
                text = if (canSyncNow) {
                  "Delete photos and videos from your Charmera that are already synced to this phone."
                } else {
                  "Connect your Charmera over USB-C to clean up already-synced files."
                },
                style = CharmeraTheme.type.body,
                color = colors.inkSecondary,
              )
            }
          }

          CharmeraPillButton(
            text = "Clean up Charmera",
            onClick = onCleanUpCharmera,
            enabled = canSyncNow && !syncState.isRunning,
            variant = CharmeraButtonVariant.Outlined,
            modifier = Modifier.fillMaxWidth(),
          )

          if (cleanupNotice != null) {
            Text(
              text = cleanupNotice,
              style = CharmeraTheme.type.body,
              color = colors.inkSecondary,
            )
          }
        }

        Spacer(modifier = Modifier.weight(1f))
      }

      // 4. App version at the bottom
      Text(
        text = "Version $appVersionName",
        style = CharmeraTheme.type.monoMeta,
        color = colors.inkSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier
          .fillMaxWidth()
          .padding(vertical = CharmeraSpacing.Lg),
      )
    }
  }
}
