package com.charmera.app.ui.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaType

/**
 * Minimal confirmation dialog for deleting single or multiple phone media items with a
 * remembered "Also delete from Charmera" checkbox.
 */
@Composable
fun DeleteMediaDialog(
  items: List<PhoneMediaItem>,
  initialAlsoDeleteFromCharmera: Boolean,
  onConfirm: (alsoDeleteFromCharmera: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var alsoDeleteFromCharmera by rememberSaveable { mutableStateOf(initialAlsoDeleteFromCharmera) }

  val title = when {
    items.size > 1 -> "Delete ${items.size} items?"
    items.firstOrNull()?.type == MediaType.Video -> "Delete video?"
    else -> "Delete photo?"
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = title,
        style = CharmeraTheme.type.title,
      )
    },
    text = {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .defaultMinSize(minHeight = CharmeraSpacing.Xl * 2)
          .clip(CharmeraShapes.Input)
          .toggleable(
            value = alsoDeleteFromCharmera,
            role = Role.Checkbox,
            onValueChange = { alsoDeleteFromCharmera = it },
          )
          .padding(vertical = CharmeraSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      ) {
        Checkbox(
          checked = alsoDeleteFromCharmera,
          onCheckedChange = null,
          colors = CheckboxDefaults.colors(
            checkedColor = colors.accent,
            uncheckedColor = colors.inkSecondary,
            checkmarkColor = colors.accentContent,
          ),
        )
        Text(
          text = "Also delete from Charmera",
          style = CharmeraTheme.type.body,
          color = colors.inkPrimary,
          modifier = Modifier.weight(1f),
        )
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(alsoDeleteFromCharmera) }) {
        Text(
          text = if (items.size > 1) "Delete (${items.size})" else "Delete",
          style = CharmeraTheme.type.label,
          color = colors.statusError,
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
