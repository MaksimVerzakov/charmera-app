package com.charmera.app.data.assets

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

data class CharmeraTiltAngles(
  val yawDeg: Float,
  val pitchDeg: Float,
)

/**
 * Pure-Kotlin, gimbal-lock-free relative phone-motion math for a subtle gyroscope-driven
 * 3D tilt-card effect on the Charmera hero render in Settings.
 *
 * All rotations are measured relative to the user's resting hand posture (`R_rel = R_base^T * R_curr`),
 * with restrained under-1:1 gain and tight excursion limits so small hand movements create a calm,
 * weighted parallax feel rather than wide turntable spins.
 */
object CharmeraMotionTiltMath {
  const val DEFAULT_RESTING_YAW_DEG = 0f
  const val MAX_MOTION_YAW_DEG = 16f
  const val DEFAULT_YAW_GAIN = 0.55f
  const val DEFAULT_PITCH_GAIN = 0.20f
  const val MAX_PITCH_DEG = 5f
  const val DEFAULT_SMOOTHING_ALPHA = 0.14f
  const val DEFAULT_BASELINE_DRIFT_ALPHA = 0.008f

  private const val RAD_TO_DEG = (180.0 / PI).toFloat()

  /**
   * Computes subtle 3D tilt-card yaw (`-16°..+16°` by default) and vertical pitch (`-5°..+5°`)
   * from two row-major 3x3 rotation matrices (`baselineMatrix` at rest, `currentMatrix` live).
   */
  fun computeRelativeTilt(
    baselineMatrix: FloatArray,
    currentMatrix: FloatArray,
    restingYawDeg: Float = DEFAULT_RESTING_YAW_DEG,
    yawGain: Float = DEFAULT_YAW_GAIN,
    pitchGain: Float = DEFAULT_PITCH_GAIN,
    maxYawExcursionDeg: Float = MAX_MOTION_YAW_DEG,
    maxPitchDeg: Float = MAX_PITCH_DEG,
  ): CharmeraTiltAngles {
    require(baselineMatrix.size >= 9 && currentMatrix.size >= 9) {
      "Expected 3x3 rotation matrices (size >= 9)"
    }

    // Column 2 of R_rel = transpose(R_base) * R_curr represents where the current screen normal
    // (+Z in device coordinates) points relative to the user's baseline posture.
    val rRel02 = baselineMatrix[0] * currentMatrix[2] +
      baselineMatrix[3] * currentMatrix[5] +
      baselineMatrix[6] * currentMatrix[8]
    val rRel12 = baselineMatrix[1] * currentMatrix[2] +
      baselineMatrix[4] * currentMatrix[5] +
      baselineMatrix[7] * currentMatrix[8]
    val rRel22 = baselineMatrix[2] * currentMatrix[2] +
      baselineMatrix[5] * currentMatrix[5] +
      baselineMatrix[8] * currentMatrix[8]

    val denom = rRel22.coerceAtLeast(0.05f)
    val deltaYawDeg = atan2(rRel02, denom) * RAD_TO_DEG
    val deltaPitchDeg = atan2(-rRel12, denom) * RAD_TO_DEG

    val minYaw = (restingYawDeg - maxYawExcursionDeg).coerceAtLeast(Charmera3dAssetSpec.MIN_YAW_DEG)
    val maxYaw = (restingYawDeg + maxYawExcursionDeg).coerceAtMost(Charmera3dAssetSpec.MAX_YAW_DEG)
    val yaw = (restingYawDeg + deltaYawDeg * yawGain).coerceIn(minYaw, maxYaw)
    val pitch = (deltaPitchDeg * pitchGain).coerceIn(-maxPitchDeg, maxPitchDeg)

    return CharmeraTiltAngles(yawDeg = yaw, pitchDeg = pitch)
  }

  /**
   * Fallback for devices without a gyroscope/rotation vector sensor: derives subtle relative tilt
   * from gravity/accelerometer vectors (m/s^2).
   */
  fun computeGravityFallbackTilt(
    baselineGravity: FloatArray,
    currentGravity: FloatArray,
    restingYawDeg: Float = DEFAULT_RESTING_YAW_DEG,
    maxYawExcursionDeg: Float = MAX_MOTION_YAW_DEG,
    maxPitchDeg: Float = MAX_PITCH_DEG,
  ): CharmeraTiltAngles {
    require(baselineGravity.size >= 3 && currentGravity.size >= 3) {
      "Expected 3-component gravity vectors"
    }
    val gNormBase = sqrt(
      baselineGravity[0] * baselineGravity[0] +
        baselineGravity[1] * baselineGravity[1] +
        baselineGravity[2] * baselineGravity[2],
    ).coerceAtLeast(1f)
    val gNormCurr = sqrt(
      currentGravity[0] * currentGravity[0] +
        currentGravity[1] * currentGravity[1] +
        currentGravity[2] * currentGravity[2],
    ).coerceAtLeast(1f)

    val dx = (currentGravity[0] / gNormCurr) - (baselineGravity[0] / gNormBase)
    val dy = (currentGravity[1] / gNormCurr) - (baselineGravity[1] / gNormBase)

    val minYaw = (restingYawDeg - maxYawExcursionDeg).coerceAtLeast(Charmera3dAssetSpec.MIN_YAW_DEG)
    val maxYaw = (restingYawDeg + maxYawExcursionDeg).coerceAtMost(Charmera3dAssetSpec.MAX_YAW_DEG)
    val yaw = (restingYawDeg - dx * 30f).coerceIn(minYaw, maxYaw)
    val pitch = (dy * 10f).coerceIn(-maxPitchDeg, maxPitchDeg)

    return CharmeraTiltAngles(yawDeg = yaw, pitchDeg = pitch)
  }

  /**
   * Slowly relaxes [baseline] toward [current] and re-orthonormalizes the 3x3 matrix via
   * Gram-Schmidt so posture changes smoothly re-center without accumulating numerical skew.
   */
  fun blendAndOrthonormalize(
    baseline: FloatArray,
    current: FloatArray,
    alpha: Float = DEFAULT_BASELINE_DRIFT_ALPHA,
    out: FloatArray = FloatArray(9),
  ): FloatArray {
    require(baseline.size >= 9 && current.size >= 9 && out.size >= 9)
    val inv = 1f - alpha
    for (i in 0 until 9) {
      out[i] = baseline[i] * inv + current[i] * alpha
    }

    // Orthonormalize columns 0, 1, 2 (row-major indexing: col c is indices c, c+3, c+6)
    var x0 = out[0]
    var x1 = out[3]
    var x2 = out[6]
    val xLen = sqrt(x0 * x0 + x1 * x1 + x2 * x2).coerceAtLeast(1e-6f)
    x0 /= xLen
    x1 /= xLen
    x2 /= xLen

    var y0 = out[1]
    var y1 = out[4]
    var y2 = out[7]
    val dotXY = x0 * y0 + x1 * y1 + x2 * y2
    y0 -= dotXY * x0
    y1 -= dotXY * x1
    y2 -= dotXY * x2
    val yLen = sqrt(y0 * y0 + y1 * y1 + y2 * y2).coerceAtLeast(1e-6f)
    y0 /= yLen
    y1 /= yLen
    y2 /= yLen

    // Column 2 = col0 x col1 (guarantees right-handed orthonormal rotation matrix)
    val z0 = x1 * y2 - x2 * y1
    val z1 = x2 * y0 - x0 * y2
    val z2 = x0 * y1 - x1 * y0

    out[0] = x0
    out[3] = x1
    out[6] = x2
    out[1] = y0
    out[4] = y1
    out[7] = y2
    out[2] = z0
    out[5] = z1
    out[8] = z2
    return out
  }

  /**
   * Exponential low-pass filter to remove fine hand tremor while keeping tilts responsive.
   */
  fun smoothAngle(
    previous: Float,
    target: Float,
    alpha: Float = DEFAULT_SMOOTHING_ALPHA,
  ): Float = previous + (target - previous) * alpha.coerceIn(0f, 1f)
}
