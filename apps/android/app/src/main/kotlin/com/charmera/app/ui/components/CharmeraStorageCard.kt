package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SdStorage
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
import com.charmera.app.ui.gallery.isBusy
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.fat32.Fat32StorageStats

/** Space used on the camera, with a subtle clean-up action. Shows nothing without a connected camera. */
@Composable
fun CharmeraStorageCard(
  isDeviceConnected: Boolean,
  cameraStorageStats: Fat32StorageStats?,
  cleanupState: CameraCleanupUiState,
  canCleanUp: Boolean,
  onCleanUpCharmera: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (!isDeviceConnected) return
  val colors = CharmeraTheme.colors

  CharmeraCard(modifier = modifier) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = CharmeraSpacing.Lg, top = CharmeraSpacing.Lg, end = CharmeraSpacing.Xl),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Box(
        modifier = Modifier.size(width = CharmeraSizes.DeviceBadge, height = CharmeraSpacing.Xl),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.SdStorage,
          contentDescription = null,
          tint = colors.inkPrimary,
          modifier = Modifier.size(CharmeraSizes.IconLg),
        )
      }
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      ) {
        Text(
          text = if (cameraStorageStats != null) {
            "${cameraStorageStats.usedPercent}% of ${formatStorageCapacity(cameraStorageStats.totalBytes)} used"
          } else {
            "Charmera connected"
          },
          style = CharmeraTheme.type.title,
          color = colors.inkPrimary,
        )

        val barModifier = Modifier
          .fillMaxWidth()
          .height(CharmeraSpacing.Sm)
        if (cleanupState is CameraCleanupUiState.Scanning) {
          LinearProgressIndicator(
            modifier = barModifier,
            color = colors.accent,
            trackColor = colors.borderHairline,
            strokeCap = StrokeCap.Round,
          )
        } else {
          val fraction = if (cleanupState is CameraCleanupUiState.Cleaning) {
            cleanupState.done.toFloat() / cleanupState.total.coerceAtLeast(1)
          } else {
            cameraStorageStats?.usedFraction
          }
          if (fraction != null) {
            LinearProgressIndicator(
              progress = { fraction.coerceIn(0f, 1f) },
              modifier = barModifier,
              color = colors.accent,
              trackColor = colors.borderHairline,
              strokeCap = StrokeCap.Round,
              drawStopIndicator = {},
            )
          }
        }

        val detail = when (cleanupState) {
          is CameraCleanupUiState.Scanning -> "Checking files on Charmera..."
          is CameraCleanupUiState.Cleaning -> "Deleting ${cleanupState.done + 1} of ${cleanupState.total}"
          else -> cameraStorageStats?.let {
            "${formatCleanupBytes(it.usedBytes)} of ${formatStorageCapacity(it.totalBytes)}"
          }
        }
        if (detail != null) {
          Text(
            text = detail,
            style = CharmeraTheme.type.body,
            color = colors.inkSecondary,
          )
        }
        when (cleanupState) {
          is CameraCleanupUiState.Completed -> Text(
            text = cleanupState.message,
            style = CharmeraTheme.type.body,
            color = colors.statusSuccess,
          )
          is CameraCleanupUiState.Error -> Text(
            text = cleanupState.message,
            style = CharmeraTheme.type.body,
            color = colors.statusError,
          )
          else -> Unit
        }
      }
    }

    val enabled = canCleanUp && !cleanupState.isBusy
    TextButton(
      onClick = onCleanUpCharmera,
      enabled = enabled,
      modifier = Modifier
        .align(Alignment.End)
        .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Xs),
    ) {
      Text(
        text = "Clean up Charmera",
        style = CharmeraTheme.type.label,
        color = if (enabled) colors.inkPrimary else colors.inkSecondary,
      )
    }
  }
}
