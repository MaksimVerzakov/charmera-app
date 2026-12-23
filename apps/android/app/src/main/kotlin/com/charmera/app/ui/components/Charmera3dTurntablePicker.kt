package com.charmera.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val DEFAULT_HERO_YAW_DEG = -20f
private const val DRAG_DEGREES_PER_PX = 0.22f
private const val MAX_SUBFRAME_TILT_DEG = 2.4f

/**
 * Process-scoped bitmap cache for decoded 3D WebP turntable frames & thumbnails.
 * Keeps horizontal turntable scrubbing locked at 60/120fps without repeated asset I/O.
 */
internal object Charmera3dBitmapCache {
  // 126 WebP assets decoded on demand; cap at ~32 MB so the active edition + all 7 thumbs stay hot.
  private val cache = object : LruCache<String, ImageBitmap>(32 * 1024) {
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
 * Interactive 3D Charmera edition selector combining:
 * 1. A tactile hero 3D render stage that users can drag horizontally to rotate slightly
 *    (`-32°` to `+32°` across 17 pre-rendered WebP PBR turntable frames + subtle 3D tilt).
 * 2. A bottom strip of 7 small visual camera previews (no variant name text, preserving full
 *    TalkBack accessibility via `contentDescription` and `Role.RadioButton`).
 */
@Composable
fun Charmera3dTurntablePicker(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  modifier: Modifier = Modifier,
  initialYawDeg: Float = DEFAULT_HERO_YAW_DEG,
) {
  val context = LocalContext.current
  val colors = CharmeraTheme.colors

  var yawDeg by remember {
    mutableFloatStateOf(
      initialYawDeg.coerceIn(Charmera3dAssetSpec.MIN_YAW_DEG, Charmera3dAssetSpec.MAX_YAW_DEG),
    )
  }
  var cacheWarmToken by remember { mutableIntStateOf(0) }

  // Smooth spring follow for micro sub-frame rotation & subtle edge bounce
  val animatedYaw by animateFloatAsState(
    targetValue = yawDeg,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioNoBouncy,
      stiffness = Spring.StiffnessHigh,
    ),
    label = "charmera_turntable_yaw",
  )

  val activeFrameIndex = Charmera3dAssetSpec.frameIndexForYaw(animatedYaw)
  val frameYawDeg = Charmera3dAssetSpec.yawForFrameIndex(activeFrameIndex)
  val residualYawDeg = (animatedYaw - frameYawDeg).coerceIn(-MAX_SUBFRAME_TILT_DEG, MAX_SUBFRAME_TILT_DEG)
  val normalizedYaw = (animatedYaw / Charmera3dAssetSpec.MAX_YAW_DEG).coerceIn(-1f, 1f)

  // Synchronously resolve the currently visible frame so first paint & Compose Previews are instant
  val activeFramePath = Charmera3dAssetSpec.frameAssetPath(selectedEdition, activeFrameIndex)
  val activeBitmap = remember(activeFramePath, cacheWarmToken) {
    Charmera3dBitmapCache.getOrDecode(context, activeFramePath)
  }

  // Pre-warm all 17 turntable frames of the selected edition off the main thread for zero-jank scrubbing
  LaunchedEffect(selectedEdition) {
    withContext(Dispatchers.IO) {
      for (idx in 0 until Charmera3dAssetSpec.FRAME_COUNT) {
        val path = Charmera3dAssetSpec.frameAssetPath(selectedEdition, idx)
        Charmera3dBitmapCache.getOrDecode(context, path)
      }
    }
    cacheWarmToken++
  }

  val thumbListState = rememberLazyListState()
  val editions = BlindBoxEdition.entries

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
    // 1. Hero interactive 3D turntable stage (horizontal drag rotates camera without blocking vertical scroll)
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(172.dp)
        .padding(horizontal = CharmeraSpacing.Lg)
        .pointerInput(Unit) {
          detectHorizontalDragGestures { change, dragAmount ->
            change.consume()
            yawDeg = (yawDeg + dragAmount * DRAG_DEGREES_PER_PX)
              .coerceIn(Charmera3dAssetSpec.MIN_YAW_DEG, Charmera3dAssetSpec.MAX_YAW_DEG)
          }
        }
        .semantics {
          contentDescription = "${selectedEdition.displayName} 3D preview"
          stateDescription = "Drag left or right to rotate"
        },
      contentAlignment = Alignment.Center,
    ) {
      if (activeBitmap != null) {
        Image(
          bitmap = activeBitmap,
          contentDescription = null,
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              rotationY = residualYawDeg
              rotationX = -abs(normalizedYaw) * 2.0f
              cameraDistance = 12f * density
            },
        )
      }
    }

    // 2. Bottom strip of 7 small visual camera previews (no visible variant names)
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

        Box(
          modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .clip(CharmeraShapes.Card)
            .background(colors.surfaceCanvas)
            .border(
              width = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline,
              color = if (isSelected) colors.inkPrimary else colors.borderHairline,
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
