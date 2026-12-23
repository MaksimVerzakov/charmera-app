package com.charmera.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.charmera.app.ui.components.CharmeraTopBar
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/** Full privacy policy, bundled as text because the app has no internet permission. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivacyPolicyScreen(
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors

  BackHandler(onBack = onBack)

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceCanvas,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      CharmeraTopBar(
        title = "Privacy policy",
        navigationIcon = {
          IconButton(onClick = onBack) {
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
          .navigationBarsPadding()
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xl),
      ) {
        Text(
          text = PrivacyPolicyText.EFFECTIVE,
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkSecondary,
        )
        PrivacyPolicyText.sections.forEach { section ->
          Column(verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm)) {
            Text(
              text = section.title,
              style = CharmeraTheme.type.title,
              color = colors.inkPrimary,
              modifier = Modifier.semantics { heading() },
            )
            section.paragraphs.forEach { paragraph ->
              Text(
                text = paragraph,
                style = CharmeraTheme.type.body,
                color = colors.inkPrimary,
              )
            }
          }
        }
      }
    }
  }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
internal fun PrivacyPolicyPreview() {
  CharmeraTheme(edition = BlindBoxEdition.entries.first()) {
    PrivacyPolicyScreen(onBack = {})
  }
}
