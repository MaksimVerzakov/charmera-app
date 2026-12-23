package com.charmera.app

import com.charmera.app.data.assets.CharmeraMotionTiltMath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharmeraMotionTiltMathTest {

  private fun identity(): FloatArray = floatArrayOf(
    1f, 0f, 0f,
    0f, 1f, 0f,
    0f, 0f, 1f,
  )

  private fun rotY(deg: Float): FloatArray {
    val rad = deg * (PI / 180.0)
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    return floatArrayOf(
      c, 0f, s,
      0f, 1f, 0f,
      -s, 0f, c,
    )
  }

  private fun rotX(deg: Float): FloatArray {
    val rad = deg * (PI / 180.0)
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    return floatArrayOf(
      1f, 0f, 0f,
      0f, c, -s,
      0f, s, c,
    )
  }

  private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
    val out = FloatArray(9)
    for (r in 0..2) {
      for (c in 0..2) {
        out[r * 3 + c] = a[r * 3 + 0] * b[0 * 3 + c] +
          a[r * 3 + 1] * b[1 * 3 + c] +
          a[r * 3 + 2] * b[2 * 3 + c]
      }
    }
    return out
  }

  @Test
  fun identicalBaselineAndCurrentReturnsRestingPose() {
    val pose = multiply(rotX(42f), rotY(-18f))
    val result = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = pose,
      currentMatrix = pose,
    )
    assertEquals(CharmeraMotionTiltMath.DEFAULT_RESTING_YAW_DEG, result.yawDeg, 0.01f)
    assertEquals(CharmeraMotionTiltMath.DEFAULT_RESTING_PITCH_DEG, result.pitchDeg, 0.01f)
  }

  @Test
  fun wristRollAroundPhoneYProducesSubtleCardTiltAndClamps() {
    val base = rotX(50f)
    val tiltedLeftTowardUser = multiply(base, rotY(20f))
    val tiltedRightTowardUser = multiply(base, rotY(-20f))

    val posResult = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = tiltedLeftTowardUser,
    )
    val negResult = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = tiltedRightTowardUser,
    )

    // 20 deg * 0.62 gain = 12.4 deg subtle card tilt
    assertEquals(12.4f, posResult.yawDeg, 0.25f)
    assertEquals(-12.4f, negResult.yawDeg, 0.25f)

    // Extreme tilt clamps cleanly to [-18, +18]
    val extreme = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = multiply(base, rotY(60f)),
    )
    assertEquals(CharmeraMotionTiltMath.MAX_MOTION_YAW_DEG, extreme.yawDeg, 0.001f)
  }

  @Test
  fun tiltingTopAwayRevealsTopButtonsAndClamps() {
    val base = identity()
    // Top of phone tilted away from viewer = negative rotation around +X -> reveals top buttons (+pitch)
    val topTiltedAway = rotX(-15f)
    val result = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = topTiltedAway,
      restingPitchDeg = 8f,
      pitchGain = 0.56f,
    )
    assertEquals(8f + 8.4f, result.pitchDeg, 0.25f)

    // Extreme forward tilt clamps cleanly to restingPitch + MAX_PITCH_EXCURSION_DEG
    val extremeForward = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = rotX(-60f),
      restingPitchDeg = 8f,
    )
    assertEquals(8f + CharmeraMotionTiltMath.MAX_PITCH_EXCURSION_DEG, extremeForward.pitchDeg, 0.001f)
  }

  @Test
  fun blendAndOrthonormalizePreservesUnitLengthAndOrthogonality() {
    val base = rotX(35f)
    val target = multiply(rotX(55f), rotY(25f))
    val blended = CharmeraMotionTiltMath.blendAndOrthonormalize(base, target, alpha = 0.25f)

    for (c in 0..2) {
      val lenSq = blended[c] * blended[c] + blended[c + 3] * blended[c + 3] + blended[c + 6] * blended[c + 6]
      assertEquals("Column $c not unit length", 1f, lenSq, 1e-4f)
    }
    val dot01 = blended[0] * blended[1] + blended[3] * blended[4] + blended[6] * blended[7]
    val dot02 = blended[0] * blended[2] + blended[3] * blended[5] + blended[6] * blended[8]
    val dot12 = blended[1] * blended[2] + blended[4] * blended[5] + blended[7] * blended[8]
    assertTrue(abs(dot01) < 1e-4f)
    assertTrue(abs(dot02) < 1e-4f)
    assertTrue(abs(dot12) < 1e-4f)
  }

  @Test
  fun gravityFallbackRespondsSubtlyInBothAxesAndClamps() {
    val base = floatArrayOf(0f, 7f, 7f)
    val tilted = floatArrayOf(3.5f, 5f, 8.5f)
    val angles = CharmeraMotionTiltMath.computeGravityFallbackTilt(base, tilted)
    assertTrue("Expected negative yaw on positive X gravity tilt, got ${angles.yawDeg}", angles.yawDeg < -5f)
    assertTrue(abs(angles.yawDeg) <= CharmeraMotionTiltMath.MAX_MOTION_YAW_DEG)
    assertTrue(
      abs(angles.pitchDeg - CharmeraMotionTiltMath.DEFAULT_RESTING_PITCH_DEG) <= CharmeraMotionTiltMath.MAX_PITCH_EXCURSION_DEG,
    )
  }
}
