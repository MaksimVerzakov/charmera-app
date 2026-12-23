package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import com.charmera.app.ui.gallery.CameraCleanupUiState
import com.charmera.app.ui.gallery.formatCleanupBytes
import com.charmera.app.ui.gallery.formatStorageCapacity
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.fat32.Fat32StorageStats

/**
 * Connection, storage and sync card shared by Settings and the empty gallery.
 * "Clean up space" only shows when [onCleanUpCharmera] is given.
 */
@Composable
fun CharmeraConnectionCard(
  syncState: SyncUiState,
  isDeviceConnected: Boolean,
  isUsbAttached: Boolean,
  onConnectCamera: () -> Unit,
  onCancelSync: () -> Unit,
  onSyncNow: () -> Unit,
  modifier: Modifier = Modifier,
  cameraStorageStats: Fat32StorageStats? = null,
  cleanupState: CameraCleanupUiState = CameraCleanupUiState.Idle,
  onCleanUpCharmera: (() -> Unit)? = null,
) {
  val colors = CharmeraTheme.colors
  val isCleanupBusy = cleanupState is CameraCleanupUiState.Scanning || cleanupState is CameraCleanupUiState.Cleaning

  CharmeraCard(modifier = modifier) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(
          start = CharmeraSpacing.Xl,
          end = CharmeraSpacing.Xl,
          top = CharmeraSpacing.Xl,
          bottom = if (isDeviceConnected || syncState.isRunning || isUsbAttached) {
            CharmeraSpacing.Sm
          } else {
            CharmeraSpacing.Xl
          },
        ),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      val isDisconnected = !isDeviceConnected && !syncState.isRunning
      Row(
        verticalAlignment = if (isDisconnected) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
      ) {
        val leadingIcon = when {
          syncState.isRunning -> Icons.Outlined.Sync
          isDeviceConnected -> Icons.Outlined.SdStorage
          else -> Icons.Outlined.Usb
        }

        Icon(
          imageVector = leadingIcon,
          contentDescription = null,
          tint = colors.inkPrimary,
          modifier = Modifier.size(CharmeraSpacing.Xl),
        )

        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        ) {
          val headline = when {
            isDisconnected -> "Connect Charmera"
            cameraStorageStats != null -> {
              "${cameraStorageStats.usedPercent}% of ${formatStorageCapacity(cameraStorageStats.totalBytes)} used"
            }
            else -> "Charmera connected"
          }
          Text(
            text = headline,
            style = CharmeraTheme.type.title,
            color = colors.inkPrimary,
          )

          // Slim rounded storage or active operation progress bar
          when {
            syncState.isRunning -> {
              if (syncState.progressFraction != null) {
                LinearProgressIndicator(
                  progress = { syncState.progressFraction.coerceIn(0f, 1f) },
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(CharmeraSpacing.Sm),
                  color = colors.accent,
                  trackColor = colors.borderHairline,
                  strokeCap = StrokeCap.Round,
                )
              } else {
                LinearProgressIndicator(
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(CharmeraSpacing.Sm),
                  color = colors.accent,
                  trackColor = colors.borderHairline,
                  strokeCap = StrokeCap.Round,
                )
              }
            }
            cleanupState is CameraCleanupUiState.Scanning -> {
              LinearProgressIndicator(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(CharmeraSpacing.Sm),
                color = colors.accent,
                trackColor = colors.borderHairline,
                strokeCap = StrokeCap.Round,
              )
            }
            cleanupState is CameraCleanupUiState.Cleaning -> {
              val frac = if (cleanupState.total > 0) {
                (cleanupState.done.toFloat() / cleanupState.total.toFloat()).coerceIn(0f, 1f)
              } else {
                0f
              }
              LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(CharmeraSpacing.Sm),
                color = colors.accent,
                trackColor = colors.borderHairline,
                strokeCap = StrokeCap.Round,
              )
            }
            isDeviceConnected && cameraStorageStats != null -> {
              LinearProgressIndicator(
                progress = { cameraStorageStats.usedFraction },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(CharmeraSpacing.Sm),
                color = colors.accent,
                trackColor = colors.borderHairline,
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
              )
            }
          }

          val subtitle = when {
            syncState.isRunning -> syncState.progressText ?: "Syncing..."
            cleanupState is CameraCleanupUiState.Scanning -> "Checking files on Charmera..."
            cleanupState is CameraCleanupUiState.Cleaning -> {
              "Cleaning ${cleanupState.done + 1}/${cleanupState.total} · ${cleanupState.currentFileName}"
            }
            isDisconnected && isUsbAttached -> "Tap Connect to allow USB access."
            isDisconnected -> "Plug in over USB-C to sync."
            cameraStorageStats != null -> {
              "${formatCleanupBytes(cameraStorageStats.usedBytes)} of ${formatStorageCapacity(cameraStorageStats.totalBytes)}"
            }
            else -> "Ready to sync"
          }
          Text(
            text = subtitle,
            style = if (!isDisconnected && cameraStorageStats != null && !syncState.isRunning && !isCleanupBusy) {
              CharmeraTheme.type.monoMeta
            } else {
              CharmeraTheme.type.body
            },
            color = colors.inkSecondary,
          )

          if (syncState.problem != null) {
            Text(
              text = syncState.problem,
              style = CharmeraTheme.type.body,
              color = colors.statusError,
            )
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

      // Subtle right-aligned text action (Sync now and Clean up space when connected; Connect only when USB attached without permission)
      if (syncState.isRunning) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onCancelSync) {
            Text(
              text = "Cancel sync",
              style = CharmeraTheme.type.label,
              color = colors.inkPrimary,
            )
          }
        }
      } else if (isDeviceConnected && !isCleanupBusy) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onSyncNow) {
            Text(
              text = if (syncState.problem != null) "Try again" else "Sync now",
              style = CharmeraTheme.type.label,
              color = colors.inkPrimary,
            )
          }
          if (onCleanUpCharmera != null) {
            TextButton(onClick = onCleanUpCharmera) {
              Text(
                text = "Clean up space",
                style = CharmeraTheme.type.label,
                color = colors.inkPrimary,
              )
            }
          }
        }
      } else if (isUsbAttached && !isCleanupBusy) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onConnectCamera) {
            Text(
              text = "Connect",
              style = CharmeraTheme.type.label,
              color = colors.inkPrimary,
            )
          }
        }
      }
    }
  }
}
