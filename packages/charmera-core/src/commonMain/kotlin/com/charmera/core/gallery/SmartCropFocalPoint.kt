package com.charmera.core.gallery

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Normalized focal point in `[0f, 1f] x [0f, 1f]` (where `(0.5, 0.5)` is image center).
 */
data class FocalPoint(
  val x: Float = 0.5f,
  val y: Float = 0.5f,
) {
  /** Bias in `[-1f, 1f]` suitable for Compose `BiasAlignment(horizontalBias, verticalBias)`. */
  val horizontalBias: Float get() = (x * 2f - 1f).coerceIn(-1f, 1f)
  val verticalBias: Float get() = (y * 2f - 1f).coerceIn(-1f, 1f)
}

/**
 * Pure deterministic, zero-AI visual saliency focal-point estimator inspired by `smartcrop.js`:
 * combines Sobel luminance edge energy, color saturation contrast, warm skin-tone heuristic,
 * and a subtle upper-center photographic prior on a downsampled ARGB pixel grid.
 */
object SmartCropFocalPoint {
  val Center = FocalPoint(0.5f, 0.5f)

  fun estimate(
    argbPixels: IntArray,
    width: Int,
    height: Int,
  ): FocalPoint {
    if (width < 3 || height < 3 || argbPixels.size < width * height) {
      return Center
    }

    val pixelCount = width * height
    val luma = FloatArray(pixelCount)
    val sat = FloatArray(pixelCount)
    val skin = FloatArray(pixelCount)

    for (i in 0 until pixelCount) {
      val px = argbPixels[i]
      val r = ((px ushr 16) and 0xFF) / 255f
      val g = ((px ushr 8) and 0xFF) / 255f
      val b = (px and 0xFF) / 255f

      luma[i] = 0.299f * r + 0.587f * g + 0.114f * b

      val cMax = max(r, max(g, b))
      val cMin = min(r, min(g, b))
      val delta = cMax - cMin
      sat[i] = if (cMax > 0.05f) delta / cMax else 0f

      // Deterministic warm skin-tone detector in normalized RGB space (no ML)
      skin[i] = skinToneScore(r, g, b)
    }

    val energy = FloatArray(pixelCount)
    var maxEnergy = 0f

    for (y in 1 until height - 1) {
      val ny = y.toFloat() / (height - 1).toFloat()
      val dy = ny - 0.44f // Slight upper-third photographic bias for portraits & horizons
      for (x in 1 until width - 1) {
        val idx = y * width + x
        val tl = luma[(y - 1) * width + (x - 1)]
        val tc = luma[(y - 1) * width + x]
        val tr = luma[(y - 1) * width + (x + 1)]
        val ml = luma[y * width + (x - 1)]
        val mr = luma[y * width + (x + 1)]
        val bl = luma[(y + 1) * width + (x - 1)]
        val bc = luma[(y + 1) * width + x]
        val br = luma[(y + 1) * width + (x + 1)]

        val gx = -tl - 2f * ml - bl + tr + 2f * mr + br
        val gy = -tl - 2f * tc - tr + bl + 2f * bc + br
        val edge = (sqrt(gx * gx + gy * gy) / 4f).coerceIn(0f, 1f)

        val nx = x.toFloat() / (width - 1).toFloat()
        val dx = nx - 0.50f
        // Gentle Gaussian center prior so noisy extreme corners don't hijack empty skies
        val prior = (0.35f + 0.65f * exp(-(dx * dx * 2.2f + dy * dy * 2.2f)))

        val score = (0.58f * edge + 0.20f * sat[idx] + 0.22f * skin[idx]) * prior
        energy[idx] = score
        if (score > maxEnergy) maxEnergy = score
      }
    }

    if (maxEnergy < 0.02f) return Center

    // Weighted centroid over salient pixels above 35% of peak saliency
    val threshold = maxEnergy * 0.35f
    var sumW = 0f
    var sumX = 0f
    var sumY = 0f

    for (y in 1 until height - 1) {
      val ny = y.toFloat() / (height - 1).toFloat()
      for (x in 1 until width - 1) {
        val w = energy[y * width + x]
        if (w >= threshold) {
          val boosted = w * w
          sumW += boosted
          sumX += boosted * (x.toFloat() / (width - 1).toFloat())
          sumY += boosted * ny
        }
      }
    }

    if (sumW <= 1e-6f) return Center
    return FocalPoint(
      x = (sumX / sumW).coerceIn(0.12f, 0.88f),
      y = (sumY / sumW).coerceIn(0.12f, 0.88f),
    )
  }

  private fun skinToneScore(r: Float, g: Float, b: Float): Float {
    val mag = sqrt(r * r + g * g + b * b)
    if (mag < 0.15f) return 0f
    val rn = r / mag
    val gn = g / mag
    val bn = b / mag
    // Reference normalized skin vector (0.78, 0.57, 0.44)
    val d = sqrt(
      (rn - 0.78f) * (rn - 0.78f) +
        (gn - 0.57f) * (gn - 0.57f) +
        (bn - 0.44f) * (bn - 0.44f),
    )
    if (r <= g || r <= b || abs(r - g) < 0.05f) return 0f
    return (1f - (d / 0.35f)).coerceIn(0f, 1f)
  }
}
