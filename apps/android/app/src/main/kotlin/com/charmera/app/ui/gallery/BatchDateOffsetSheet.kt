package com.charmera.app.ui.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.date.BatchDateOffsetCalculator
import com.charmera.core.model.CameraMediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BatchDateFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

/**
 * Batch Date-Offset Repair Tool for rolls shot when the Charmera's internal RTC wasn't set.
 * Shifts all selected items by the same delta so exact chronological intervals are preserved.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchDateOffsetSheetContent(
  selectedItems: List<CameraMediaItem>,
  onApplyAndSave: (offsetMillis: Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val sorted = remember(selectedItems) { selectedItems.sortedBy { it.lastModifiedEpochMs } }
  val referenceItem = sorted.firstOrNull() ?: return

  var offsetMillis by remember(referenceItem.id) { mutableLongStateOf(0L) }
  val referenceOriginalMs = referenceItem.lastModifiedEpochMs
  val referenceShiftedMs = BatchDateOffsetCalculator.applyOffset(referenceOriginalMs, offsetMillis)

  val zone = ZoneId.systemDefault()
  val originalStr = Instant.ofEpochMilli(referenceOriginalMs).atZone(zone).format(BatchDateFormatter)
  val shiftedStr = Instant.ofEpochMilli(referenceShiftedMs).atZone(zone).format(BatchDateFormatter)

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
  ) {
    CharmeraStatusBadge(
      label = "UNSET CLOCK REPAIR · ${sorted.size} ITEM(S)",
      tone = StatusBadgeTone.Warning,
      showDot = true,
    )

    Column(verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs)) {
      Text(
        text = "Batch Date-Offset Repair",
        style = CharmeraTheme.type.headline,
        color = colors.inkPrimary,
      )
      Text(
        text = "If your Charmera clock was unset, shift the reference shot to its true time. Every selected photo and video shifts by the exact same delta, preserving shot intervals.",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )
    }

    CharmeraSpecCard(
      title = "Reference: ${referenceItem.displayName}",
      rows = listOf(
        SpecRow("Original Time", originalStr, monoValue = true),
        SpecRow("Shifted Time", shiftedStr, monoValue = true),
        SpecRow("Applied Delta", BatchDateOffsetCalculator.formatOffsetSummary(offsetMillis), monoValue = true),
        SpecRow("Batch Size", "${sorted.size} shot(s) (camera stays read-only)"),
      ),
    )

    // Quick shift controls
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      CharmeraPillButton(
        text = "Set Reference to Now",
        onClick = {
          offsetMillis = BatchDateOffsetCalculator.computeOffsetMillis(
            referenceOriginalEpochMs = referenceOriginalMs,
            desiredTrueEpochMs = System.currentTimeMillis(),
          )
        },
        variant = CharmeraButtonVariant.Accent,
      )
      CharmeraPillButton(
        text = "+1 Day",
        onClick = { offsetMillis += 24L * 3600_000L },
        variant = CharmeraButtonVariant.Outlined,
      )
      CharmeraPillButton(
        text = "-1 Day",
        onClick = { offsetMillis -= 24L * 3600_000L },
        variant = CharmeraButtonVariant.Outlined,
      )
      CharmeraPillButton(
        text = "+1 Hr",
        onClick = { offsetMillis += 3600_000L },
        variant = CharmeraButtonVariant.Outlined,
      )
      CharmeraPillButton(
        text = "-1 Hr",
        onClick = { offsetMillis -= 3600_000L },
        variant = CharmeraButtonVariant.Outlined,
      )
      CharmeraPillButton(
        text = "Reset",
        onClick = { offsetMillis = 0L },
        variant = CharmeraButtonVariant.Outlined,
      )
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = CharmeraSpacing.Lg),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      CharmeraPillButton(
        text = "Cancel",
        onClick = onDismiss,
        variant = CharmeraButtonVariant.Outlined,
        modifier = Modifier.weight(1f),
      )
      CharmeraPillButton(
        text = "Save Shifted (${sorted.size})",
        onClick = { onApplyAndSave(offsetMillis) },
        variant = CharmeraButtonVariant.Primary,
        modifier = Modifier.weight(1f),
      )
    }
  }
}
