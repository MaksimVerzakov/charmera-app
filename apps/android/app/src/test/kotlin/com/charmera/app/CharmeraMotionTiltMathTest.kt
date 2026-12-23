package com.charmera.app

import com.charmera.app.data.assets.Charmera3dAssetSpec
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
      restingYawDeg = -10f,
    )
    assertEquals(-10f, result.yawDeg, 0.01f)
    assertEquals(0f, result.pitchDeg, 0.01f)
  }

  @Test
  fun wristRollAroundPhoneYRotatesYawSymmetricallyAndClamps() {
    val base = rotX(50f) // typical handheld reading posture
    val tiltedLeftTowardUser = multiply(base, rotY(15f))
    val tiltedRightTowardUser = multiply(base, rotY(-15f))

    val posResult = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = tiltedLeftTowardUser,
      restingYawDeg = 0f,
      yawGain = 1.5f,
    )
    val negResult = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = tiltedRightTowardUser,
      restingYawDeg = 0f,
      yawGain = 1.5f,
    )

    assertEquals(22.5f, posResult.yawDeg, 0.2f)
    assertEquals(-22.5f, negResult.yawDeg, 0.2f)

    // Extreme tilt clamps cleanly to [-32, +32]
    val extreme = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = multiply(base, rotY(60f)),
      restingYawDeg = 0f,
    )
    assertEquals(Charmera3dAssetSpec.MAX_YAW_DEG, extreme.yawDeg, 0.001f)
  }

  @Test
  fun verticalPitchTiltsAndClampsWithinMaxPitch() {
    val base = identity()
    val pitchedForward = rotX(15f)
    val result = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = pitchedForward,
      restingYawDeg = 0f,
      pitchGain = 0.4f,
      maxPitchDeg = 8f,
    )
    assertEquals(6f, result.pitchDeg, 0.2f)

    val extremePitch = CharmeraMotionTiltMath.computeRelativeTilt(
      baselineMatrix = base,
      currentMatrix = rotX(60f),
      restingYawDeg = 0f,
      pitchGain = 0.4f,
      maxPitchDeg = 8f,
    )
    assertEquals(8f, extremePitch.pitchDeg, 0.001f)
  }

  @Test
  fun blendAndOrthonormalizePreservesUnitLengthAndOrthogonality() {
    val base = rotX(35f)
    val target = multiply(rotX(55f), rotY(25f))
    val blended = CharmeraMotionTiltMath.blendAndOrthonormalize(base, target, alpha = 0.25f)

    // Verify column lengths are 1 and dot products between columns are 0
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
  fun gravityFallbackRespondsToTiltAndClamps() {
    val base = floatArrayOf(0f, 7f, 7f)
    val tilted = floatArrayOf(3.5f, 7f, 6f)
    val angles = CharmeraMotionTiltMath.computeGravityFallbackTilt(base, tilted, restingYawDeg = 0f)
    assertTrue("Expected negative yaw on positive X gravity tilt, got ${angles.yawDeg}", angles.yawDeg < -10f)
    assertTrue(angles.yawDeg >= Charmera3dAssetSpec.MIN_YAW_DEG)
    assertTrue(abs(angles.pitchDeg) <= CharmeraMotionTiltMath.MAX_PITCH_DEG)
  }
}
