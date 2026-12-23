package com.charmera.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.LruCache
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.data.assets.CharmeraMotionTiltMath
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEFAULT_HERO_YAW_DEG = CharmeraMotionTiltMath.DEFAULT_RESTING_YAW_DEG
private const val MAX_SUBFRAME_TILT_DEG = 2.0f
private const val TILT_CARD_PARALLAX_DP_PER_DEG = 0.22f

/**
 * Process-scoped bitmap cache for decoded 3D WebP turntable frames & thumbnails.
 * Keeps motion-driven turntable updates locked at 60/120fps without repeated asset I/O.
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
 * Motion-responsive 3D Charmera edition selector combining:
 * 1. A studio-lit 3D render stage that gently rotates in response to tilting the phone in hand
 *    (using lifecycle-aware `TYPE_GAME_ROTATION_VECTOR` with fallbacks to `TYPE_ROTATION_VECTOR`
 *    and `TYPE_GRAVITY` across 17 pre-rendered WebP PBR turntable frames + subtle 3D pitch tilt).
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
  val isInspectionMode = LocalInspectionMode.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val colors = CharmeraTheme.colors

  val clampedInitialYaw = initialYawDeg.coerceIn(
    Charmera3dAssetSpec.MIN_YAW_DEG,
    Charmera3dAssetSpec.MAX_YAW_DEG,
  )
  var targetYawDeg by remember { mutableFloatStateOf(clampedInitialYaw) }
  var targetPitchDeg by remember { mutableFloatStateOf(0f) }
  var cacheWarmToken by remember { mutableIntStateOf(0) }

  // Register motion sensor only while Settings is visible & resumed (zero background battery draw)
  DisposableEffect(context, lifecycleOwner, isInspectionMode, clampedInitialYaw) {
    if (isInspectionMode) {
      return@DisposableEffect onDispose {}
    }

    val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
      ?: return@DisposableEffect onDispose {}

    val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
      ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    val gravitySensor = if (rotationSensor == null) {
      sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    } else {
      null
    }
    val activeSensor = rotationSensor ?: gravitySensor ?: return@DisposableEffect onDispose {}
    val usesRotationVector = rotationSensor != null

    var baselineMatrix: FloatArray? = null
    val currentMatrix = FloatArray(9)
    val blendedMatrix = FloatArray(9)
    var baselineGravity: FloatArray? = null

    var smoothedYaw = clampedInitialYaw
    var smoothedPitch = 0f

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
            restingYawDeg = clampedInitialYaw,
          )
          // Gently relax baseline posture so shifting grip or lying down re-centers naturally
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
            restingYawDeg = clampedInitialYaw,
          )
          val drift = CharmeraMotionTiltMath.DEFAULT_BASELINE_DRIFT_ALPHA
          baseG[0] = baseG[0] * (1f - drift) + event.values[0] * drift
          baseG[1] = baseG[1] * (1f - drift) + event.values[1] * drift
          baseG[2] = baseG[2] * (1f - drift) + event.values[2] * drift
          angles
        }

        smoothedYaw = CharmeraMotionTiltMath.smoothAngle(smoothedYaw, rawAngles.yawDeg)
        smoothedPitch = CharmeraMotionTiltMath.smoothAngle(smoothedPitch, rawAngles.pitchDeg)
        targetYawDeg = smoothedYaw
        targetPitchDeg = smoothedPitch
      }

      override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    var registered = false
    fun register() {
      if (!registered) {
        baselineMatrix = null
        baselineGravity = null
        registered = sensorManager.registerListener(
          listener,
          activeSensor,
          SensorManager.SENSOR_DELAY_GAME,
        )
      }
    }

    fun unregister() {
      if (registered) {
        sensorManager.unregisterListener(listener)
        registered = false
      }
    }

    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
      register()
    }

    val lifecycleObserver = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> register()
        Lifecycle.Event.ON_PAUSE -> unregister()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

    onDispose {
      lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
      unregister()
    }
  }

  // Weighted spring follow keeps the 3D tilt-card motion calm and silky across sensor updates
  val animatedYaw by animateFloatAsState(
    targetValue = targetYawDeg,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioNoBouncy,
      stiffness = Spring.StiffnessLow,
    ),
    label = "charmera_motion_yaw",
  )
  val animatedPitch by animateFloatAsState(
    targetValue = targetPitchDeg,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioNoBouncy,
      stiffness = Spring.StiffnessLow,
    ),
    label = "charmera_motion_pitch",
  )

  val activeFrameIndex = Charmera3dAssetSpec.frameIndexForYaw(animatedYaw)
  val frameYawDeg = Charmera3dAssetSpec.yawForFrameIndex(activeFrameIndex)
  val residualYawDeg = (animatedYaw - frameYawDeg).coerceIn(-MAX_SUBFRAME_TILT_DEG, MAX_SUBFRAME_TILT_DEG)

  // Synchronously resolve the currently visible frame so first paint & Compose Previews are instant
  val activeFramePath = Charmera3dAssetSpec.frameAssetPath(selectedEdition, activeFrameIndex)
  val activeBitmap = remember(activeFramePath, cacheWarmToken) {
    Charmera3dBitmapCache.getOrDecode(context, activeFramePath)
  }

  // Pre-warm all 17 turntable frames of the selected edition off the main thread for zero-jank tilt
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
    // 1. Motion-responsive 3D hero stage (rotates smoothly as the user tilts the phone in hand)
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
      if (activeBitmap != null) {
        Image(
          bitmap = activeBitmap,
          contentDescription = null,
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              rotationY = residualYawDeg
              rotationX = animatedPitch
              translationX = -animatedYaw * TILT_CARD_PARALLAX_DP_PER_DEG * density
              cameraDistance = 14f * density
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
