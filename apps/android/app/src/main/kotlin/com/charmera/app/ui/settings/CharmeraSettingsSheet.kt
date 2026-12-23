package com.charmera.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.charmera.app.ui.components.Charmera3dTurntablePicker
import com.charmera.app.ui.components.CharmeraCard
import com.charmera.app.ui.components.CharmeraTopBar
import com.charmera.app.ui.gallery.CameraCleanupUiState
import com.charmera.app.ui.gallery.formatCleanupBytes
import com.charmera.app.ui.gallery.formatStorageCapacity
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.fat32.Fat32StorageStats

/**
 * Minimal live-themed Settings screen opened from the top-right Charmera icon in the header:
 * 1. Select your Charmera (interactive 3D tilt render + bottom visual previews)
 * 2. Unified Charmera connection, storage usage bar, and subtle Sync / Clean up space actions
 *    (cleanup actions only appear while Charmera is connected)
 * 3. Privacy policy link and app version footer
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharmeraSettingsSheet(
  selectedEdition: BlindBoxEdition,
  syncState: SyncUiState,
  isDeviceConnected: Boolean,
  appVersionName: String,
  cleanupState: CameraCleanupUiState,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  cameraStorageStats: Fat32StorageStats? = null,
  onConnectCamera: () -> Unit = {},
  isUsbAttached: Boolean = false,
  onCancelSync: () -> Unit,
  onRetrySync: () -> Unit,
  onCleanUpCharmera: () -> Unit,
  onConfirmCleanUp: (deleteAll: Boolean) -> Unit,
  onDismissCleanUp: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val isCleanupBusy = cleanupState is CameraCleanupUiState.Scanning || cleanupState is CameraCleanupUiState.Cleaning
  var showPrivacyPolicy by rememberSaveable { mutableStateOf(false) }

  if (showPrivacyPolicy) {
    PrivacyPolicyScreen(onBack = { showPrivacyPolicy = false }, modifier = modifier)
    return
  }

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceCanvas,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .navigationBarsPadding(),
    ) {
      CharmeraTopBar(
        title = "Settings",
        navigationIcon = {
          IconButton(onClick = onClose) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = "Back",
              tint = colors.headerContent,
            )
          }
        },
      )

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
      ) {
        // 1. Select your Charmera (3D turntable stage + bottom visual previews)
        CharmeraCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = CharmeraSpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            Text(
              text = "Select your Charmera",
              style = CharmeraTheme.type.title,
              color = colors.inkPrimary,
              modifier = Modifier.padding(horizontal = CharmeraSpacing.Xl),
            )

            Charmera3dTurntablePicker(
              selectedEdition = selectedEdition,
              onSelectEdition = onSelectEdition,
            )
          }
        }

        // 2. Unified Charmera connection, storage indicator & cleanup card (Google-storage style)
        CharmeraCard {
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

            // Subtle right-aligned text action (Clean up space when connected; Connect only when USB attached without permission)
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
                if (syncState.problem != null) {
                  TextButton(onClick = onRetrySync) {
                    Text(
                      text = "Try again",
                      style = CharmeraTheme.type.label,
                      color = colors.inkPrimary,
                    )
                  }
                }
                TextButton(onClick = onCleanUpCharmera) {
                  Text(
                    text = "Clean up space",
                    style = CharmeraTheme.type.label,
                    color = colors.inkPrimary,
                  )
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

        Spacer(modifier = Modifier.weight(1f))
      }

      // 3. Privacy policy, app version & unofficial companion disclaimer
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
      ) {
        TextButton(onClick = { showPrivacyPolicy = true }) {
          Text(
            text = "Privacy policy",
            style = CharmeraTheme.type.label,
            color = colors.inkPrimary,
          )
        }
        Text(
          text = "Version $appVersionName",
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkSecondary,
          textAlign = TextAlign.Center,
        )
        Text(
          text = "Unofficial companion for Kodak Charmera.\nNot affiliated with Eastman Kodak Co. or RETO Production Ltd.",
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkSecondary,
          textAlign = TextAlign.Center,
        )
      }
    }
  }

  if (cleanupState is CameraCleanupUiState.ConfirmReady) {
    val plan = cleanupState.plan
    var deleteAll by remember(plan) { mutableStateOf(false) }
    val targetCount = if (deleteAll) plan.allItems.size else plan.syncedItems.size
    val targetSizeLabel = formatCleanupBytes(if (deleteAll) plan.allBytes else plan.reclaimableBytes)

    AlertDialog(
      onDismissRequest = onDismissCleanUp,
      title = {
        Text(
          text = "Clean up space?",
          style = CharmeraTheme.type.title,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md)) {
          val message = when {
            deleteAll && plan.unsyncedCount > 0 -> {
              "Deletes all ${plan.allItems.size} photos and videos ($targetSizeLabel) from Charmera, including ${plan.unsyncedCount} that aren't on your phone."
            }
            deleteAll -> {
              "Deletes all ${plan.allItems.size} photos and videos ($targetSizeLabel) from Charmera. Phone copies aren't affected."
            }
            plan.syncedItems.isNotEmpty() -> {
              val kept = when (plan.unsyncedCount) {
                0 -> "Phone copies aren't affected."
                1 -> "The other one stays on Charmera because it isn't on your phone."
                else -> "The other ${plan.unsyncedCount} stay on Charmera because they aren't on your phone."
              }
              "Deletes ${plan.syncedItems.size} photos and videos ($targetSizeLabel) that are also on your phone. $kept"
            }
            else -> {
              "Nothing on Charmera is also on your phone, so nothing is deleted by default. Check below to delete all files on Charmera."
            }
          }
          Text(
            text = message,
            style = CharmeraTheme.type.body,
            color = colors.inkPrimary,
          )

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .defaultMinSize(minHeight = CharmeraSpacing.Xl * 2)
              .clip(CharmeraShapes.Input)
              .clickable(role = Role.Checkbox) {
                deleteAll = !deleteAll
              }
              .padding(vertical = CharmeraSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            Checkbox(
              checked = deleteAll,
              onCheckedChange = null,
              colors = CheckboxDefaults.colors(
                checkedColor = colors.accent,
                uncheckedColor = colors.inkSecondary,
                checkmarkColor = colors.accentContent,
              ),
            )
            Text(
              text = "Delete all photos and videos",
              style = CharmeraTheme.type.body,
              color = colors.inkPrimary,
              modifier = Modifier.weight(1f),
            )
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = { onConfirmCleanUp(deleteAll) },
          enabled = targetCount > 0,
        ) {
          Text(
            text = if (targetCount > 0) "Delete ($targetCount)" else "Delete",
            style = CharmeraTheme.type.label,
            color = if (targetCount > 0) colors.statusError else colors.inkSecondary,
          )
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissCleanUp) {
          Text(
            text = "Cancel",
            style = CharmeraTheme.type.label,
            color = colors.inkPrimary,
          )
        }
      },
    )
  }
}
