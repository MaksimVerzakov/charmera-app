package com.charmera.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
  val lifecycleOwner = LocalLifecycleOwner.current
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

  // Lifecycle-aware sensor + GL thread management (zero background CPU/GPU/battery drain)
  DisposableEffect(context, lifecycleOwner, isInspectionMode, glController) {
    if (isInspectionMode || glController == null) {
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

    var smoothedYaw = initialYawDeg
    var smoothedPitch = initialPitchDeg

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
            restingYawDeg = initialYawDeg,
            restingPitchDeg = initialPitchDeg,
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
            restingYawDeg = initialYawDeg,
            restingPitchDeg = initialPitchDeg,
          )
          val drift = CharmeraMotionTiltMath.DEFAULT_BASELINE_DRIFT_ALPHA
          baseG[0] = baseG[0] * (1f - drift) + event.values[0] * drift
          baseG[1] = baseG[1] * (1f - drift) + event.values[1] * drift
          baseG[2] = baseG[2] * (1f - drift) + event.values[2] * drift
          angles
        }

        smoothedYaw = CharmeraMotionTiltMath.smoothAngle(smoothedYaw, rawAngles.yawDeg)
        smoothedPitch = CharmeraMotionTiltMath.smoothAngle(smoothedPitch, rawAngles.pitchDeg)
        glController.setTargetTilt(smoothedYaw, smoothedPitch)
      }

      override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    var sensorRegistered = false
    fun resumeMotion() {
      glController.setResumed(true)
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
      glController.setResumed(false)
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
      glController.release()
    }
  }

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
