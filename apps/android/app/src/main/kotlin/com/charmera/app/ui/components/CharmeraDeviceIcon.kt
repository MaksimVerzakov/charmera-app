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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.charmera.app.R
import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * Circular Charmera camera icon button built on Material 3 [IconButton] for the top-right header
 * corner (opens Settings). Displays the user's selected 3D Charmera edition thumbnail and a live
 * green connection dot when Charmera is attached.
 */
@Composable
fun CharmeraDeviceIcon(
  isConnected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  edition: BlindBoxEdition = CharmeraTheme.colors.edition,
  contentDescriptionText: String? = null,
) {
  val context = LocalContext.current
  val colors = CharmeraTheme.colors
  val badgeSize = CharmeraSizes.DeviceBadge
  val resolvedDescription = contentDescriptionText ?: if (isConnected) {
    "Open Charmera settings, camera connected"
  } else {
    "Open Charmera settings, camera disconnected"
  }

  val thumbPath = Charmera3dAssetSpec.thumbnailAssetPath(edition)
  val thumbBitmap = remember(thumbPath) {
    Charmera3dBitmapCache.getOrDecode(context, thumbPath)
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
        if (thumbBitmap != null) {
          Image(
            bitmap = thumbBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
              .fillMaxSize()
              .padding(CharmeraSpacing.Xs / 2),
          )
        } else {
          Image(
            painter = painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }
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
