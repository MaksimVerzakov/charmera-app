package com.charmera.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.charmera.app.R
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * Circular Charmera camera icon button built on Material 3 [IconButton] for the top-right header
 * corner (opens Settings). Displays a live green connection dot when Charmera is attached.
 */
@Composable
fun CharmeraDeviceIcon(
  isConnected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  contentDescriptionText: String? = null,
) {
  val colors = CharmeraTheme.colors
  val badgeSize = CharmeraSpacing.Xxl + CharmeraSpacing.Sm // 40dp visual circle inside 48dp IconButton
  val resolvedDescription = contentDescriptionText ?: if (isConnected) {
    "Open Charmera settings, camera connected"
  } else {
    "Open Charmera settings, camera disconnected"
  }

  IconButton(
    onClick = onClick,
    modifier = modifier.semantics {
      contentDescription = resolvedDescription
    },
  ) {
    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier = Modifier
          .size(badgeSize)
          .clip(CharmeraShapes.Full)
          .background(colors.surfaceCanvas)
          .border(
            width = CharmeraBorders.Emphasis,
            color = colors.headerContent,
            shape = CharmeraShapes.Full,
          ),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(id = R.drawable.ic_launcher_foreground),
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      }

      if (isConnected) {
        Box(
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(CharmeraSpacing.Xs)
            .size(CharmeraSpacing.Md)
            .clip(CharmeraShapes.Full)
            .background(colors.statusSuccess)
            .border(
              width = CharmeraBorders.Emphasis,
              color = colors.surfaceCanvas,
              shape = CharmeraShapes.Full,
            ),
        )
      }
    }
  }
}
