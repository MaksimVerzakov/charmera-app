package com.charmera.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

@Composable
fun CharmeraOnboardingSheetContent(
  onGetStarted: () -> Unit,
  onTryDemoRoll: () -> Unit,
) {
  val colors = CharmeraTheme.colors

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
  ) {
    CharmeraStatusBadge(
      label = "KODAK FLING 1987 INSPIRED · OFFLINE-FIRST",
      tone = StatusBadgeTone.Warning,
      showDot = true,
    )

    Column(verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs)) {
      Text(
        text = "Welcome to Companion for Charmera",
        style = CharmeraTheme.type.display,
        color = colors.inkPrimary,
      )
      Text(
        text = "Plug in your Kodak Charmera via USB-C or microSD reader to browse shots, fix broken capture dates, play AVI clips, and save everything cleanly to your phone.",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )
    }

    CharmeraSpecCard(
      title = "How It Works",
      rows = listOf(
        SpecRow("1 · Connect", "Plug in USB-C & grant read-only /DCIM access"),
        SpecRow("2 · Fix Dates", "Lossless EXIF repair so shots never save as 'today'"),
        SpecRow("3 · Play AVI", "Watch 30fps MJPEG+PCM clips & save as MP4"),
        SpecRow("4 · One-Way Sync", "Auto-import new shots · never deletes phone media"),
        SpecRow("5 · Privacy", "100% offline · zero internet permission"),
      ),
    )

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = CharmeraSpacing.Lg),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      CharmeraPillButton(
        text = "Get Started",
        onClick = onGetStarted,
        variant = CharmeraButtonVariant.Primary,
        modifier = Modifier.fillMaxWidth(),
      )
      CharmeraPillButton(
        text = "Try Demo Roll First",
        onClick = onTryDemoRoll,
        variant = CharmeraButtonVariant.Outlined,
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}
