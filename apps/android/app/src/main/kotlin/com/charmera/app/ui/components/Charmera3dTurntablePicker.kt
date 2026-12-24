package com.charmera.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.TextureView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.data.assets.CharmeraMotionTiltMath
import com.charmera.app.ui.components.gl.CharmeraGlController
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

private const val DEFAULT_HERO_YAW_DEG = CharmeraMotionTiltMath.DEFAULT_RESTING_YAW_DEG
private const val DEFAULT_HERO_PITCH_DEG = CharmeraMotionTiltMath.DEFAULT_RESTING_PITCH_DEG

/**
 * Process-scoped bitmap cache for decoded 3D WebP thumbnails (used by the bottom strip,
 * top-right header badge, and headless Compose Preview fallback).
 */
internal object Charmera3dBitmapCache {
  private val cache = object : LruCache<String, ImageBitmap>(16 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
      ((value.width * value.height * 4) / 1024).coerceAtLeast(1)
  }

  fun getOrDecode(context: Context, assetPath: String): ImageBitmap? {
    cache[assetPath]?.let { return it }
    return runCatching {
      context.assets.open(assetPath).use { stream ->
        BitmapFactory.decodeStream(stream)?.asImageBitmap()
      }
    }.getOrNull()?.also { decoded ->
      cache.put(assetPath, decoded)
    }
  }
}

/**
 * Gyroscope-driven 3D Charmera edition selector combining:
 * 1. A real-time 60/120 FPS native OpenGL ES 3.0 [TextureView] hero stage that smoothly tilts in
 *    both left/right yaw and up/down pitch as the user moves the phone in their hand (like a 3D
 *    tilt card), with seamless Compose Preview fallback via `LocalInspectionMode`.
 * 2. A bottom strip of small visual camera previews of the selected camera's series (no variant name text, preserving full
 *    TalkBack accessibility via `contentDescription` and `Role.RadioButton`).
 */
@Composable
fun Charmera3dTurntablePicker(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  modifier: Modifier = Modifier,
  initialYawDeg: Float = DEFAULT_HERO_YAW_DEG,
  initialPitchDeg: Float = DEFAULT_HERO_PITCH_DEG,
) {
  val context = LocalContext.current
  val isInspectionMode = LocalInspectionMode.current
  val colors = CharmeraTheme.colors

  val glController = remember {
    if (isInspectionMode) {
      null
    } else {
      CharmeraGlController(
        initialEdition = selectedEdition,
        initialYawDeg = initialYawDeg,
        initialPitchDeg = initialPitchDeg,
      )
    }
  }

  LaunchedEffect(selectedEdition) {
    glController?.setEdition(selectedEdition)
  }

  CharmeraStageMotionEffect(
    stage = glController,
    restingYawDeg = initialYawDeg,
    restingPitchDeg = initialPitchDeg,
    onTilt = { yaw, pitch -> glController?.setTargetTilt(yaw, pitch) },
  )

  val thumbListState = rememberLazyListState()
  val editions = selectedEdition.series.editions

  LaunchedEffect(selectedEdition) {
    val selectedIndex = editions.indexOf(selectedEdition)
    if (selectedIndex >= 0) {
      thumbListState.animateScrollToItem(index = (selectedIndex - 1).coerceAtLeast(0))
    }
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
  ) {
    // 1. Real-time 60/120 FPS OpenGL ES 3.0 2-axis tilt-card hero stage
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(172.dp)
        .padding(horizontal = CharmeraSpacing.Lg)
        .semantics {
          contentDescription = "${selectedEdition.displayName} 3D preview"
        },
      contentAlignment = Alignment.Center,
    ) {
      if (isInspectionMode || glController == null) {
        val previewFrameIndex = Charmera3dAssetSpec.frameIndexForYaw(initialYawDeg)
        val previewPath = Charmera3dAssetSpec.frameAssetPath(selectedEdition, previewFrameIndex)
        val previewBitmap = remember(previewPath) {
          Charmera3dBitmapCache.getOrDecode(context, previewPath)
        }
        if (previewBitmap != null) {
          Image(
            bitmap = previewBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
          )
        }
      } else {
        AndroidView(
          modifier = Modifier.fillMaxSize(),
          factory = { ctx ->
            TextureView(ctx).apply {
              isOpaque = false
              surfaceTextureListener = glController
            }
          },
        )
      }
    }

    // 2. Bottom strip of small visual camera previews of the same series (no visible variant names)
    LazyRow(
      state = thumbListState,
      modifier = Modifier
        .fillMaxWidth()
        .selectableGroup(),
      contentPadding = PaddingValues(horizontal = CharmeraSpacing.Xl),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      itemsIndexed(editions, key = { _, ed -> ed.tokenKey }) { _, edition ->
        val isSelected = edition == selectedEdition
        val thumbPath = Charmera3dAssetSpec.thumbnailAssetPath(edition)
        val thumbBitmap = remember(thumbPath) {
          Charmera3dBitmapCache.getOrDecode(context, thumbPath)
        }

        val tileBorderColor by animateColorAsState(
          targetValue = if (isSelected) colors.accent else colors.borderHairline,
          label = "editionThumbBorder",
        )

        Box(
          modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .clip(CharmeraShapes.Card)
            .background(colors.surfaceFloating)
            .border(
              width = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline,
              color = tileBorderColor,
              shape = CharmeraShapes.Card,
            )
            .selectable(
              selected = isSelected,
              role = Role.RadioButton,
              onClick = { onSelectEdition(edition) },
            )
            .semantics {
              contentDescription = edition.displayName
              selected = isSelected
            }
            .padding(CharmeraSpacing.Xs),
          contentAlignment = Alignment.Center,
        ) {
          if (thumbBitmap != null) {
            Image(
              bitmap = thumbBitmap,
              contentDescription = null,
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            Box(
              modifier = Modifier
                .size(CharmeraSpacing.Lg)
                .clip(CharmeraShapes.Full)
                .background(edition.headerBg)
                .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full),
            )
          }
        }
      }
    }
  }
}
