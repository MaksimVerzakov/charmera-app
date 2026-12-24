package com.charmera.app.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.charmera.app.data.assets.CharmeraMotionTiltMath
import com.charmera.app.ui.components.gl.GlStageController

/**
 * Runs a live 3D [stage] only while the screen is in front, releases it at the end, and reports how
 * the phone is tilted in [onTilt] (yaw and pitch in degrees, around the resting angles).
 */
@Composable
internal fun CharmeraStageMotionEffect(
  stage: GlStageController?,
  restingYawDeg: Float,
  restingPitchDeg: Float,
  onTilt: (yawDeg: Float, pitchDeg: Float) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnTilt by rememberUpdatedState(onTilt)

  // Lifecycle-aware sensor + GL thread management (zero background CPU/GPU/battery drain)
  DisposableEffect(context, lifecycleOwner, stage) {
    if (stage == null) {
      return@DisposableEffect onDispose {}
    }

    val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
      ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    val gravitySensor = if (rotationSensor == null) {
      sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    } else {
      null
    }
    val activeSensor = rotationSensor ?: gravitySensor
    val usesRotationVector = rotationSensor != null

    var baselineMatrix: FloatArray? = null
    val currentMatrix = FloatArray(9)
    val blendedMatrix = FloatArray(9)
    var baselineGravity: FloatArray? = null

    var smoothedYaw = restingYawDeg
    var smoothedPitch = restingPitchDeg

    val listener = object : SensorEventListener {
      override fun onSensorChanged(event: SensorEvent) {
        val rawAngles = if (usesRotationVector) {
          SensorManager.getRotationMatrixFromVector(currentMatrix, event.values)
          val base = baselineMatrix
          if (base == null) {
            baselineMatrix = currentMatrix.copyOf()
            return
          }
          val angles = CharmeraMotionTiltMath.computeRelativeTilt(
            baselineMatrix = base,
            currentMatrix = currentMatrix,
            restingYawDeg = restingYawDeg,
            restingPitchDeg = restingPitchDeg,
          )
          CharmeraMotionTiltMath.blendAndOrthonormalize(
            baseline = base,
            current = currentMatrix,
            out = blendedMatrix,
          )
          System.arraycopy(blendedMatrix, 0, base, 0, 9)
          angles
        } else {
          val baseG = baselineGravity
          if (baseG == null) {
            baselineGravity = floatArrayOf(event.values[0], event.values[1], event.values[2])
            return
          }
          val angles = CharmeraMotionTiltMath.computeGravityFallbackTilt(
            baselineGravity = baseG,
            currentGravity = event.values,
            restingYawDeg = restingYawDeg,
            restingPitchDeg = restingPitchDeg,
          )
          val drift = CharmeraMotionTiltMath.DEFAULT_BASELINE_DRIFT_ALPHA
          baseG[0] = baseG[0] * (1f - drift) + event.values[0] * drift
          baseG[1] = baseG[1] * (1f - drift) + event.values[1] * drift
          baseG[2] = baseG[2] * (1f - drift) + event.values[2] * drift
          angles
        }

        smoothedYaw = CharmeraMotionTiltMath.smoothAngle(smoothedYaw, rawAngles.yawDeg)
        smoothedPitch = CharmeraMotionTiltMath.smoothAngle(smoothedPitch, rawAngles.pitchDeg)
        currentOnTilt(smoothedYaw, smoothedPitch)
      }

      override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    var sensorRegistered = false
    fun resumeMotion() {
      stage.setResumed(true)
      if (!sensorRegistered && sensorManager != null && activeSensor != null) {
        baselineMatrix = null
        baselineGravity = null
        sensorRegistered = sensorManager.registerListener(
          listener,
          activeSensor,
          SensorManager.SENSOR_DELAY_GAME,
        )
      }
    }

    fun pauseMotion() {
      stage.setResumed(false)
      if (sensorRegistered && sensorManager != null) {
        sensorManager.unregisterListener(listener)
        sensorRegistered = false
      }
    }

    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
      resumeMotion()
    }

    val lifecycleObserver = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> resumeMotion()
        Lifecycle.Event.ON_PAUSE -> pauseMotion()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

    onDispose {
      lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
      pauseMotion()
      stage.release()
    }
  }
}
