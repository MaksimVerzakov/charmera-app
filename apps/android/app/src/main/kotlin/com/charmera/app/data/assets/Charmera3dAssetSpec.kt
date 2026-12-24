package com.charmera.app.data.assets

import com.charmera.app.ui.theme.BlindBoxEdition

/**
 * Paths of the pre-rendered 3D Charmera WebP pictures under
 * `apps/android/app/src/main/assets/charmera_3d/`. The 1987 editions come from
 * `scripts/render-charmera-turntable.swift`, the Millennium ones from
 * `scripts/render-millennium-previews.mjs`.
 */
object Charmera3dAssetSpec {
  private const val ASSET_ROOT = "charmera_3d"

  /** Straight-on hero picture. Only Compose previews show it, because they can't run OpenGL. */
  fun heroAssetPath(edition: BlindBoxEdition): String =
    "$ASSET_ROOT/${edition.tokenKey}/hero.webp"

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
}
