package com.charmera.app.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import com.charmera.app.R
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraCard
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.gallery.CameraCleanupUiState
import com.charmera.app.ui.gallery.formatCleanupBytes
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * Minimal Settings sheet opened from the top-right Charmera icon in the header.
 * Uses standard Material 3 TopAppBar, OutlinedCard (via CharmeraCard), FilterChip,
 * LinearProgressIndicator, and AlertDialog styled with Kodak Charmera tokens:
 * 1. Select your Charmera (Blind-Box colorway)
 * 2. Sync status
 * 3. Clean up Charmera button (safely deletes ONLY already-synced files after confirmation)
 * 4. App version footer
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CharmeraSettingsSheet(
  selectedEdition: BlindBoxEdition,
  syncState: SyncUiState,
  isDeviceConnected: Boolean,
  appVersionName: String,
  cleanupState: CameraCleanupUiState,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onSyncNow: () -> Unit,
  onCancelSync: () -> Unit,
  onCleanUpCharmera: () -> Unit,
  onConfirmCleanUp: () -> Unit,
  onDismissCleanUp: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val canSyncNow = isDeviceConnected || syncState.hasConnectedCamera
  val isCleanupBusy = cleanupState is CameraCleanupUiState.Scanning || cleanupState is CameraCleanupUiState.Cleaning

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceCanvas,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .navigationBarsPadding(),
    ) {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = colors.surfaceCanvas,
          titleContentColor = colors.inkPrimary,
          actionIconContentColor = colors.inkPrimary,
        ),
        title = {
          Text(
            text = "Settings",
            style = CharmeraTheme.type.headline,
            color = colors.inkPrimary,
          )
        },
        actions = {
          IconButton(onClick = onClose) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Close settings",
              tint = colors.inkPrimary,
            )
          }
        },
      )

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
      ) {
        // 1. Select your Charmera
        CharmeraCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(CharmeraSpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
            ) {
              // Colored colorway ring framing a crisp white canvas so the camera icon stays high-contrast on all 7 editions
              Box(
                modifier = Modifier
                  .size(CharmeraSpacing.Xxl + CharmeraSpacing.Lg)
                  .clip(CharmeraShapes.Full)
                  .background(selectedEdition.headerBg)
                  .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full)
                  .padding(CharmeraSpacing.Xs),
                contentAlignment = Alignment.Center,
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxSize()
                    .clip(CharmeraShapes.Full)
                    .background(colors.surfaceCanvas),
                  contentAlignment = Alignment.Center,
                ) {
                  Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                  )
                }
              }
              Text(
                text = "Select your Charmera",
                style = CharmeraTheme.type.title,
                color = colors.inkPrimary,
                modifier = Modifier.weight(1f),
              )
            }

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
              verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
            ) {
              BlindBoxEdition.entries.forEach { edition ->
                val isSelected = edition == selectedEdition
                FilterChip(
                  selected = isSelected,
                  onClick = { onSelectEdition(edition) },
                  shape = CharmeraShapes.Pill,
                  label = {
                    Text(
                      text = edition.displayName,
                      style = CharmeraTheme.type.label,
                    )
                  },
                  leadingIcon = {
                    Box(
                      modifier = Modifier
                        .size(CharmeraSpacing.Md)
                        .clip(CharmeraShapes.Full)
                        .background(edition.headerBg)
                        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full),
                    )
                  },
                  colors = FilterChipDefaults.filterChipColors(
                    containerColor = colors.surfaceCanvas,
                    labelColor = colors.inkPrimary,
                    selectedContainerColor = colors.inkPrimary,
                    selectedLabelColor = colors.inkInverse,
                  ),
                  border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = colors.borderHairline,
                    selectedBorderColor = colors.inkPrimary,
                    borderWidth = CharmeraBorders.Hairline,
                    selectedBorderWidth = CharmeraBorders.Emphasis,
                  ),
                )
              }
            }
          }
        }

        // 2. Sync status
        CharmeraCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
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
                    syncState.isRunning -> syncState.progressText ?: "Syncing..."
                    canSyncNow -> syncState.settings.lastSyncSummary ?: "Connected"
                    else -> syncState.settings.lastSyncSummary ?: "Not connected"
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
                  color = colors.inkPrimary,
                  trackColor = colors.borderHairline,
                )
              } else {
                LinearProgressIndicator(
                  modifier = Modifier.fillMaxWidth(),
                  color = colors.inkPrimary,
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
                  enabled = !isCleanupBusy,
                  variant = CharmeraButtonVariant.Primary,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }

        // 3. Clean up Charmera
        CharmeraCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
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
                    "Remove synced files from Charmera."
                  } else {
                    "Connect Charmera to clean up."
                  },
                  style = CharmeraTheme.type.body,
                  color = colors.inkSecondary,
                )
              }
            }

            when (cleanupState) {
              CameraCleanupUiState.Scanning -> {
                Text(
                  text = "Checking synced files on Charmera...",
                  style = CharmeraTheme.type.monoMeta,
                  color = colors.inkPrimary,
                )
                LinearProgressIndicator(
                  modifier = Modifier.fillMaxWidth(),
                  color = colors.inkPrimary,
                  trackColor = colors.borderHairline,
                )
              }
              is CameraCleanupUiState.Cleaning -> {
                val frac = if (cleanupState.total > 0) {
                  (cleanupState.done.toFloat() / cleanupState.total.toFloat()).coerceIn(0f, 1f)
                } else {
                  0f
                }
                Text(
                  text = "Cleaning ${cleanupState.done + 1}/${cleanupState.total} · ${cleanupState.currentFileName}",
                  style = CharmeraTheme.type.monoMeta,
                  color = colors.inkPrimary,
                )
                LinearProgressIndicator(
                  progress = { frac },
                  modifier = Modifier.fillMaxWidth(),
                  color = colors.inkPrimary,
                  trackColor = colors.borderHairline,
                )
              }
              else -> {
                CharmeraPillButton(
                  text = "Clean up Charmera",
                  onClick = onCleanUpCharmera,
                  enabled = canSyncNow && !syncState.isRunning && !isCleanupBusy,
                  variant = CharmeraButtonVariant.Outlined,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }

            when (cleanupState) {
              is CameraCleanupUiState.Completed -> {
                Text(
                  text = cleanupState.message,
                  style = CharmeraTheme.type.body,
                  color = colors.statusSuccess,
                )
              }
              is CameraCleanupUiState.Error -> {
                Text(
                  text = cleanupState.message,
                  style = CharmeraTheme.type.body,
                  color = colors.statusError,
                )
              }
              else -> Unit
            }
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

  if (cleanupState is CameraCleanupUiState.ConfirmReady) {
    val plan = cleanupState.plan
    val count = plan.syncedItems.size
    val sizeLabel = formatCleanupBytes(plan.reclaimableBytes)
    val unsyncedNote = if (plan.unsyncedCount > 0) {
      " ${plan.unsyncedCount} unsynced kept."
    } else {
      ""
    }
    AlertDialog(
      onDismissRequest = onDismissCleanUp,
      title = {
        Text(
          text = "Clean up Charmera?",
          style = CharmeraTheme.type.title,
        )
      },
      text = {
        val fileLabel = if (count == 1) "synced file" else "synced files"
        Text(
          text = "Remove $count $fileLabel ($sizeLabel) from Charmera? Phone copies aren't affected.$unsyncedNote",
          style = CharmeraTheme.type.body,
        )
      },
      confirmButton = {
        TextButton(onClick = onConfirmCleanUp) {
          Text(
            text = "Delete ($count)",
            style = CharmeraTheme.type.label,
            color = colors.statusError,
          )
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissCleanUp) {
          Text(
            text = "Cancel",
            style = CharmeraTheme.type.label,
          )
        }
      },
    )
  }
}
