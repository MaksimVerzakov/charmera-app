package com.charmera.app.data.assets

import com.charmera.app.ui.theme.BlindBoxEdition
import kotlin.math.roundToInt

/**
 * Deterministic asset contract for the pre-rendered 3D Charmera WebP pictures under
 * `apps/android/app/src/main/assets/charmera_3d/`. The 1987 editions come from
 * `scripts/render-charmera-turntable.swift`, the Millennium ones from
 * `scripts/render-millennium-previews.mjs`.
 *
 * Only Compose previews show turntable frames, and only the [DEFAULT_FRAME_INDEX] one, so the
 * Millennium editions ship just that frame.
 */
object Charmera3dAssetSpec {
  const val ASSET_ROOT = "charmera_3d"
  const val MANIFEST_ASSET_PATH = "$ASSET_ROOT/manifest.json"
  const val MANIFEST_VERSION = 1

  const val FRAME_COUNT = 17
  const val DEFAULT_FRAME_INDEX = 8
  const val MIN_YAW_DEG = -32f
  const val MAX_YAW_DEG = 32f
  const val THUMB_YAW_DEG = 14f

  const val HERO_WIDTH_PX = 560
  const val HERO_HEIGHT_PX = 350
  const val THUMB_WIDTH_PX = 220
  const val THUMB_HEIGHT_PX = 140

  /**
   * Asset path relative to `assets/` for a specific turntable frame index (`0..FRAME_COUNT-1`).
   */
  fun frameAssetPath(edition: BlindBoxEdition, frameIndex: Int): String {
    val clamped = frameIndex.coerceIn(0, FRAME_COUNT - 1)
    val padded = clamped.toString().padStart(2, '0')
    return "$ASSET_ROOT/${edition.tokenKey}/frame_$padded.webp"
  }

  /**
   * Asset path relative to `assets/` for the three-quarter bottom-strip preview thumbnail.
   */
  fun thumbnailAssetPath(edition: BlindBoxEdition): String =
    "$ASSET_ROOT/${edition.tokenKey}/thumb.webp"

  /**
   * Asset path relative to `assets/` for the strict straight-on front elevation (`0°` yaw, `0°` pitch)
   * used in the top header bar.
   */
  fun frontAssetPath(edition: BlindBoxEdition): String =
    "$ASSET_ROOT/${edition.tokenKey}/front.webp"

  /**
   * Maps a continuous horizontal yaw angle in degrees to the nearest discrete turntable frame.
   */
  fun frameIndexForYaw(yawDeg: Float): Int {
    val clampedYaw = yawDeg.coerceIn(MIN_YAW_DEG, MAX_YAW_DEG)
    val fraction = (clampedYaw - MIN_YAW_DEG) / (MAX_YAW_DEG - MIN_YAW_DEG)
    return (fraction * (FRAME_COUNT - 1)).roundToInt().coerceIn(0, FRAME_COUNT - 1)
  }

  /**
   * Returns the exact yaw angle in degrees represented by a discrete turntable frame index.
   */
  fun yawForFrameIndex(frameIndex: Int): Float {
    val clamped = frameIndex.coerceIn(0, FRAME_COUNT - 1)
    val fraction = clamped.toFloat() / (FRAME_COUNT - 1).toFloat()
    return MIN_YAW_DEG + fraction * (MAX_YAW_DEG - MIN_YAW_DEG)
  }
}
