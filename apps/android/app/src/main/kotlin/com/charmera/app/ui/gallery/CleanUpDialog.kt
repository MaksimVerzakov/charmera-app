package com.charmera.app.ui.gallery

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.charmera.app.data.sync.CameraCleanupPlan
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/** Asks before anything is deleted from the camera. Files without a phone copy stay unless the user opts in. */
@Composable
fun CleanUpDialog(
  plan: CameraCleanupPlan,
  onConfirm: (deleteAll: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var deleteAll by remember(plan) { mutableStateOf(false) }
  val targetCount = if (deleteAll) plan.allItems.size else plan.syncedItems.size
  val targetSizeLabel = formatCleanupBytes(if (deleteAll) plan.allBytes else plan.reclaimableBytes)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Clean up Charmera?",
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
        onClick = { onConfirm(deleteAll) },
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
      TextButton(onClick = onDismiss) {
        Text(
          text = "Cancel",
          style = CharmeraTheme.type.label,
          color = colors.inkPrimary,
        )
      }
    },
  )
}
