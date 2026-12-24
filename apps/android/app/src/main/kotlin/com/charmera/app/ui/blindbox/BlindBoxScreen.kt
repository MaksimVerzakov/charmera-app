package com.charmera.app.ui.blindbox

import android.app.Activity
import android.content.Context
import android.provider.Settings
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraStageMotionEffect
import com.charmera.app.ui.components.gl.BlindBoxFrame
import com.charmera.app.ui.components.gl.BlindBoxGlController
import com.charmera.app.ui.components.gl.BlindBoxTimeline
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraSeries
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlin.math.exp
import kotlin.random.Random
import kotlinx.coroutines.launch

private const val SECRET_ODDS = 48
private const val NOT_PICKED = -1
private const val RESTING_YAW_DEG = -14f
private const val RESTING_PITCH_DEG = 3f

/** The closed boxes sit on a dark stage, so the light inside them shows. */
private val StageEdition = BlindBoxEdition.BLACK_RAINBOW

/** Room the 3D scene leaves for the title above it and the buttons below it, in pixels. */
internal data class BlindBoxInsets(val top: Int, val bottom: Int)

/** What comes out of a box of [series], with the odds of the real boxes. */
internal fun drawBlindBox(series: CharmeraSeries, random: Random): BlindBoxEdition {
  val (secret, standard) = series.editions.partition { it.isSecret }
  return if (random.nextInt(SECRET_ODDS) == 0) secret.first() else standard.random(random)
}

/**
 * The blind-box game, shown on the first launch and opened again from the camera picker: pick a 1987 or Millennium blind box, tap it, and a random Charmera of that
 * series bursts out and becomes the app's camera and theme.
 *
 * @param onOpened called with the camera as soon as a box is tapped, also after "Try again".
 * @param onDone leaves the game, whether a box was opened or not.
 * @param onChooseAnother leaves the game for the camera picker in Settings.
 * @param isFirstLaunch offers to skip the game instead of going to the camera picker.
 * @param scene draws the 3D scene. Tests and recordings bring their own, because they have no GPU.
 */
@Composable
internal fun BlindBoxScreen(
  onOpened: (BlindBoxEdition) -> Unit,
  onDone: () -> Unit,
  onChooseAnother: () -> Unit,
  modifier: Modifier = Modifier,
  isFirstLaunch: Boolean = true,
  random: Random = Random.Default,
  scene: @Composable (List<BlindBoxEdition>, BlindBoxInsets, () -> BlindBoxFrame) -> Unit = { contents, insets, frame ->
    BlindBoxLiveScene(contents, insets, frame)
  },
) {
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val isStill = remember(context) { areAnimationsOff(context) }

  // Drawn up front, so both cameras are ready before a box is tapped
  fun fillBoxes() = CharmeraSeries.entries.map { drawBlindBox(it, random) }
  var contents by rememberSaveable(stateSaver = EditionListSaver) { mutableStateOf(fillBoxes()) }
  var pickedIndex by rememberSaveable { mutableIntStateOf(NOT_PICKED) }
  var isOpened by rememberSaveable { mutableStateOf(false) }
  var hasCamera by rememberSaveable { mutableStateOf(!isFirstLaunch) }

  val edition = contents[pickedIndex.coerceAtLeast(0)]
  val timeline = remember(edition) { BlindBoxTimeline(edition.isSecret) }
  val pick = remember { Animatable(if (pickedIndex == NOT_PICKED) 0f else 1f) }
  var idleSeconds by remember { mutableFloatStateOf(0f) }
  // Coming back to an opened box, after a rotation for example, goes straight to the camera
  var openSeconds by remember { mutableFloatStateOf(if (isOpened) timeline.end else -1f) }
  val hasBurst by remember(timeline) { derivedStateOf { openSeconds >= timeline.burst } }
  val isNamed by remember(timeline) { derivedStateOf { openSeconds >= timeline.named } }
  // Dims the whole screen for a moment while "Try again" puts two new boxes on the stage
  val dim = remember { Animatable(0f) }
  val glowColor = if (edition.isDark) edition.accent else edition.headerBg

  LaunchedEffect(isStill) {
    if (isStill) return@LaunchedEffect
    val start = withInfiniteAnimationFrameNanos { it }
    while (true) withInfiniteAnimationFrameNanos { idleSeconds = (it - start) / 1e9f }
  }
  LaunchedEffect(isOpened, timeline) {
    if (isOpened && openSeconds < timeline.end) playOpening(timeline, haptics, edition.isSecret) { openSeconds = it }
  }

  fun pickBox(index: Int) {
    pickedIndex = index
    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    scope.launch { if (isStill) pick.snapTo(1f) else pick.animateTo(1f, CharmeraMotion.spatial()) }
  }

  fun openBox() {
    if (isOpened) return
    if (isStill) openSeconds = timeline.end
    isOpened = true
    hasCamera = true
    onOpened(edition)
  }

  fun tryAgain() {
    if (dim.isRunning) return
    scope.launch {
      if (!isStill) dim.animateTo(1f, CharmeraMotion.fade())
      contents = fillBoxes()
      pickedIndex = NOT_PICKED
      isOpened = false
      openSeconds = -1f
      pick.snapTo(0f)
      if (!isStill) dim.animateTo(0f, CharmeraMotion.fade())
    }
  }

  BackHandler(enabled = pickedIndex != NOT_PICKED || hasCamera) {
    when {
      pickedIndex == NOT_PICKED -> onDone()
      hasBurst -> onDone()
      // Mid-opening there is nothing to go back to
      isOpened -> Unit
      else -> scope.launch {
        if (isStill) pick.snapTo(0f) else pick.animateTo(0f, CharmeraMotion.spatial())
        pickedIndex = NOT_PICKED
      }
    }
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val isShort = maxHeight < 480.dp
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val insets = with(density) {
      BlindBoxInsets(
        top = safe.getTop(this) + (if (isShort) 48.dp else 96.dp).roundToPx(),
        bottom = safe.getBottom(this) + (if (isShort) 96.dp else 264.dp).roundToPx(),
      )
    }

    CharmeraTheme(edition = StageEdition) {
      if (!hasBurst) SystemBarIcons(isLight = true)
      Box(Modifier.fillMaxSize().background(CharmeraTheme.colors.surfaceCanvas))
    }
    CharmeraTheme(edition = edition) {
      val canvasColor = CharmeraTheme.colors.surfaceCanvas
      if (hasBurst) SystemBarIcons(isLight = canvasColor.luminance() < 0.5f)
      BlindBoxLight(
        timeline = timeline,
        openSeconds = { openSeconds },
        glowColor = glowColor,
        rayColor = edition.accent,
        canvasColor = canvasColor,
        insets = insets,
        isSecret = edition.isSecret,
      )
    }

    scene(contents, insets) {
      BlindBoxFrame(
        idleSeconds = idleSeconds,
        pick = pick.value,
        pickedIndex = pickedIndex.coerceAtLeast(0),
        openSeconds = openSeconds.takeIf { it >= 0f },
        isSecret = edition.isSecret,
        glowRgb = glowColor.let { Triple(it.red, it.green, it.blue) },
      )
    }

    BlindBoxConfetti(timeline = timeline, openSeconds = { openSeconds }, edition = edition, insets = insets)

    if (!isOpened) {
      CharmeraTheme(edition = StageEdition) {
        if (pickedIndex == NOT_PICKED) {
          PickABox(
            onPick = ::pickBox,
            leaveText = if (hasCamera) "Choose myself" else "Skip",
            onLeave = if (hasCamera) onChooseAnother else onDone,
          )
        } else {
          ClosedBox(series = CharmeraSeries.entries[pickedIndex], onOpen = ::openBox)
        }
      }
    } else {
      CharmeraTheme(edition = edition) {
        AnimatedVisibility(
          visible = isNamed,
          enter = fadeIn(CharmeraMotion.fade()) + slideInVertically(CharmeraMotion.spatial()) { it / 3 },
          modifier = Modifier.align(Alignment.BottomCenter),
        ) {
          RevealedCamera(
            edition = edition,
            isShort = isShort,
            onDone = onDone,
            onTryAgain = ::tryAgain,
            onChooseAnother = onChooseAnother,
          )
        }
      }
    }

    Canvas(Modifier.fillMaxSize()) {
      if (dim.value > 0f) drawRect(StageEdition.surfaceCanvas, alpha = dim.value.coerceIn(0f, 1f))
    }
  }
}

/** Runs the opening from the tap to the end, with taps on the phone's motor that follow the shaking. */
private suspend fun playOpening(
  timeline: BlindBoxTimeline,
  haptics: HapticFeedback,
  isSecret: Boolean,
  onTime: (Float) -> Unit,
) {
  val start = withFrameNanos { it }
  var nextTick = 0f
  var hasBurst = false
  var seconds = 0f
  while (seconds < timeline.end) {
    seconds = withFrameNanos { (it - start) / 1e9f }.coerceAtMost(timeline.end)
    onTime(seconds)
    if (seconds < timeline.shakeEnd && seconds >= nextTick) {
      haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
      nextTick = seconds + 0.17f - 0.10f * (seconds / timeline.shakeEnd)
    }
    if (!hasBurst && seconds >= timeline.burst) {
      hasBurst = true
      haptics.performHapticFeedback(if (isSecret) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress)
    }
  }
}

@Composable
private fun PickABox(onPick: (Int) -> Unit, leaveText: String, onLeave: () -> Unit) {
  val colors = CharmeraTheme.colors
  Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
    Text(
      text = "Pick a blind box",
      style = CharmeraTheme.type.display,
      color = colors.inkPrimary,
      textAlign = TextAlign.Center,
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = CharmeraSpacing.Xxl)
        .semantics { heading() },
    )
    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
      CharmeraSeries.entries.forEachIndexed { index, series ->
        // The boxes in the 3D scene already show their names
        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .semantics { contentDescription = "${series.displayName} blind box" }
            .quietClickable(label = "Pick") { onPick(index) },
        )
      }
    }
    TextButton(
      onClick = onLeave,
      modifier = Modifier
        .align(Alignment.CenterHorizontally)
        .padding(bottom = CharmeraSpacing.Sm)
        .heightIn(min = CharmeraSizes.TouchTargetMin),
    ) {
      Text(text = leaveText, style = CharmeraTheme.type.label, color = colors.inkSecondary)
    }
  }
}

@Composable
private fun ClosedBox(series: CharmeraSeries, onOpen: () -> Unit) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .semantics { contentDescription = "${series.displayName} blind box" }
      .quietClickable(label = "Open", onClick = onOpen)
      .windowInsetsPadding(WindowInsets.safeDrawing),
    contentAlignment = Alignment.BottomCenter,
  ) {
    Text(
      text = "Tap to open",
      style = CharmeraTheme.type.headline,
      color = CharmeraTheme.colors.inkPrimary,
      modifier = Modifier.padding(bottom = CharmeraSpacing.Xxl * 2),
    )
  }
}

@Composable
private fun RevealedCamera(
  edition: BlindBoxEdition,
  isShort: Boolean,
  onDone: () -> Unit,
  onTryAgain: () -> Unit,
  onChooseAnother: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  Column(
    modifier = Modifier
      .windowInsetsPadding(WindowInsets.safeDrawing)
      .fillMaxWidth()
      .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Lg),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(if (isShort) CharmeraSpacing.Sm else CharmeraSpacing.Xl),
  ) {
    Column(
      modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = if (edition.isSecret) "Secret camera, 1 in $SECRET_ODDS" else "You got",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )
      Text(text = edition.displayName, style = CharmeraTheme.type.display, color = colors.inkPrimary)
    }
    val start: @Composable (Modifier) -> Unit = { CharmeraPillButton(text = "Start", onClick = onDone, modifier = it) }
    Column(
      modifier = Modifier.widthIn(max = if (isShort) 560.dp else 420.dp),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      if (!isShort) start(Modifier.fillMaxWidth())
      Row(horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md)) {
        CharmeraPillButton(
          text = "Try again",
          onClick = onTryAgain,
          modifier = Modifier.weight(1f),
          variant = CharmeraButtonVariant.Outlined,
        )
        CharmeraPillButton(
          text = "Choose another",
          onClick = onChooseAnother,
          modifier = Modifier.weight(1f),
          variant = CharmeraButtonVariant.Outlined,
        )
        if (isShort) start(Modifier.weight(1f))
      }
    }
  }
}

/** The live 3D scene, tilting with the phone. Previews have no OpenGL and show only the stage. */
@Composable
private fun BlindBoxLiveScene(contents: List<BlindBoxEdition>, insets: BlindBoxInsets, frame: () -> BlindBoxFrame) {
  val controller = if (LocalInspectionMode.current) null else remember { BlindBoxGlController() }
  val tilt = remember { StageTilt() }
  CharmeraStageMotionEffect(
    stage = controller,
    restingYawDeg = RESTING_YAW_DEG,
    restingPitchDeg = RESTING_PITCH_DEG,
    onTilt = tilt::aimAt,
  )
  if (controller == null) return

  SideEffect {
    controller.editions = contents
    controller.topInset = insets.top
    controller.bottomInset = insets.bottom
  }
  LaunchedEffect(controller) {
    snapshotFlow(frame).collect { next ->
      tilt.follow()
      controller.frame = next.copy(yawDeg = tilt.yawDeg, pitchDeg = tilt.pitchDeg)
    }
  }
  AndroidView(
    modifier = Modifier.fillMaxSize(),
    factory = { context ->
      TextureView(context).apply {
        isOpaque = false
        surfaceTextureListener = controller
      }
    },
  )
}

/** Follows the phone's tilt smoothly, whatever the frame rate. */
private class StageTilt {
  var yawDeg = RESTING_YAW_DEG
    private set
  var pitchDeg = RESTING_PITCH_DEG
    private set
  private var targetYaw = RESTING_YAW_DEG
  private var targetPitch = RESTING_PITCH_DEG
  private var lastNanos = System.nanoTime()

  fun aimAt(yaw: Float, pitch: Float) {
    targetYaw = yaw
    targetPitch = pitch
  }

  fun follow() {
    val now = System.nanoTime()
    val seconds = ((now - lastNanos) / 1e9f).coerceIn(0f, 0.05f)
    lastNanos = now
    val amount = 1f - exp(-seconds * 11.5f)
    yawDeg += (targetYaw - yawDeg) * amount
    pitchDeg += (targetPitch - pitchDeg) * amount
  }
}

@Composable
private fun SystemBarIcons(isLight: Boolean) {
  if (LocalInspectionMode.current) return
  val view = LocalView.current
  SideEffect {
    val window = (view.context as? Activity)?.window ?: return@SideEffect
    WindowCompat.getInsetsController(window, view).apply {
      isAppearanceLightStatusBars = !isLight
      isAppearanceLightNavigationBars = !isLight
    }
  }
}

/** The whole area reacts, so a ripple across the screen would only distract from the box. */
@Composable
private fun Modifier.quietClickable(label: String, onClick: () -> Unit): Modifier = clickable(
  interactionSource = remember { MutableInteractionSource() },
  indication = null,
  onClickLabel = label,
  role = Role.Button,
  onClick = onClick,
)

private fun areAnimationsOff(context: Context): Boolean =
  Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

private val EditionListSaver = listSaver<List<BlindBoxEdition>, String>(
  save = { editions -> editions.map { it.name } },
  restore = { names -> names.map(BlindBoxEdition::valueOf) },
)
