package com.charmera.app.ui.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.core.gallery.FocalPoint
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Where each gallery tile currently is, so the viewer can grow out of it and shrink back into it. */
@Stable
class MediaTilePositions {
  private val tiles = HashMap<String, LayoutCoordinates>()

  fun update(itemId: String, coordinates: LayoutCoordinates) {
    tiles[itemId] = coordinates
  }

  fun remove(itemId: String) {
    tiles.remove(itemId)
  }

  /** The tile's full bounds, or null when it is scrolled off screen. */
  fun boundsOf(itemId: String): Rect? {
    val tile = tiles[itemId]?.takeIf { it.isAttached } ?: return null
    val bounds = Rect(tile.positionInRoot(), tile.size.toSize())
    val screen = Rect(Offset.Zero, tile.findRootCoordinates().size.toSize())
    return bounds.takeIf { !it.isEmpty && it.overlaps(screen) }
  }
}

/** What the page on screen shows: its area, its pinch zoom, and a way to copy the current picture. */
@Stable
class ViewerStage {
  var area by mutableStateOf(Rect.Zero)
  var zoom by mutableFloatStateOf(1f)
  var pan by mutableStateOf(Offset.Zero)
  var copyPicture: suspend () -> ImageBitmap? = { null }
}

/**
 * Drives the viewer opening from a tile, being pulled down or back, and closing into a tile.
 * While it moves, one flying picture is drawn in place of both the tile and the full-screen page.
 */
@Stable
class ViewerTransition(startsOpen: Boolean) {
  private val openness = Animatable(if (startsOpen) 1f else 0f, OPENNESS_THRESHOLD)
  private var holdJob: Job? = null

  /** 0 is the tile, 1 is full screen. */
  val progress: Float get() = openness.value

  /** How far the picture was moved by a finger. */
  var dragOffset by mutableStateOf(Offset.Zero)
    private set

  /** 0 to 1: how close the current gesture is to closing the viewer. */
  var pull by mutableFloatStateOf(0f)
    private set

  /** How much the picture shrank under the current gesture. */
  var shrink by mutableFloatStateOf(0f)
    private set

  /** A gesture is holding the picture. */
  var isHeld by mutableStateOf(false)
    private set

  /** The exact picture that was on screen when a gesture or closing began. */
  var picture by mutableStateOf<ImageBitmap?>(null)
    private set

  /** The item the viewer shows now. It changes when the person swipes to another one. */
  var itemId by mutableStateOf<String?>(null)
  var stage by mutableStateOf<ViewerStage?>(null)

  val isOpen: Boolean by derivedStateOf { openness.value == 1f && !isHeld }
  val scrimAlpha: Float get() = progress * (1f - pull)
  val chromeAlpha: Float get() = progress * (1f - pull * 3f).coerceAtLeast(0f)

  /** The closing picture reached its tile, so the tile can show again. */
  var hasLanded by mutableStateOf(false)
    private set

  suspend fun open() {
    hasLanded = false
    openness.animateTo(1f, CharmeraMotion.spatial(OPENNESS_THRESHOLD))
  }

  suspend fun close() {
    if (!isHeld) picture = stage?.copyPicture?.invoke()
    openness.animateTo(0f, CharmeraMotion.spatial(OPENNESS_THRESHOLD))
    // Draw the tile and the picture together for a moment, or the tile would blink
    hasLanded = true
    repeat(2) { withFrameNanos {} }
    holdJob?.cancelAndJoin()
    isHeld = false
    picture = null
    stage = null
    itemId = null
    dragOffset = Offset.Zero
    pull = 0f
    shrink = 0f
  }

  fun startGesture(scope: CoroutineScope) {
    holdJob = scope.launch {
      picture = stage?.copyPicture?.invoke()
      isHeld = true
    }
  }

  fun dragTo(offset: Offset, fraction: Float) {
    dragOffset = offset
    pull = fraction.coerceIn(0f, 1f)
    shrink = pull * DRAG_SHRINK
  }

  fun backGestureTo(gestureProgress: Float) {
    val eased = CharmeraMotion.BackGesture.transform(gestureProgress.coerceIn(0f, 1f))
    shrink = eased * CharmeraMotion.BACK_GESTURE_SHRINK
    pull = eased * BACK_PULL
  }

  /** The gesture was abandoned, so the picture goes back to full screen. */
  suspend fun cancelGesture() {
    holdJob?.cancelAndJoin()
    val fromOffset = dragOffset
    val fromPull = pull
    val fromShrink = shrink
    animate(1f, 0f, animationSpec = CharmeraMotion.spatial(OPENNESS_THRESHOLD)) { left, _ ->
      dragOffset = fromOffset * left
      pull = fromPull * left
      shrink = fromShrink * left
    }
    isHeld = false
    picture = null
  }

  /** Where the picture sits when the viewer is open, including pinch zoom and the current gesture. */
  fun openBounds(pictureSize: Size): Rect? {
    val stage = stage ?: return null
    if (stage.area.isEmpty || pictureSize.isEmpty()) return null
    val fitted = fitInside(stage.area, pictureSize)
    val shownSize = fitted.size * (stage.zoom * (1f - shrink))
    val center = stage.area.center + stage.pan + dragOffset
    return Rect(center - shownSize.center, shownSize)
  }

  private companion object {
    const val OPENNESS_THRESHOLD = 0.0005f
    const val DRAG_SHRINK = 0.3f
    const val BACK_PULL = 0.3f
  }
}

/** The largest centered rectangle with the picture's proportions that fits in [area]. */
internal fun fitInside(area: Rect, picture: Size): Rect {
  val scale = minOf(area.width / picture.width, area.height / picture.height)
  val width = picture.width * scale
  val height = picture.height * scale
  return Rect(
    Offset(area.center.x - width / 2f, area.center.y - height / 2f),
    Size(width, height),
  )
}

/**
 * How much to scale a picture that is still [turnsLeft] quarter turns away from its new angle, so that
 * it starts at the size it had on its side and ends fitted into [area].
 */
internal fun turnScale(area: Rect, picture: Size, turnsLeft: Float): Float {
  if (turnsLeft == 0f || area.isEmpty || picture.isEmpty()) return 1f
  val sideways = fitInside(area, Size(picture.height, picture.width)).width / fitInside(area, picture).height
  val pastFullTurns = abs(turnsLeft) % 2f
  return lerp(1f, sideways, if (pastFullTurns > 1f) 2f - pastFullTurns else pastFullTurns)
}

/** Where to draw the whole picture so that it covers [frame], cropped around [focalPoint] like a gallery tile. */
internal fun coverFrame(frame: Rect, picture: Size, focalPoint: FocalPoint): Rect {
  val scale = maxOf(frame.width / picture.width, frame.height / picture.height)
  val width = picture.width * scale
  val height = picture.height * scale
  return Rect(
    Offset(
      frame.left + (frame.width - width) * (1f + focalPoint.horizontalBias) / 2f,
      frame.top + (frame.height - height) * (1f + focalPoint.verticalBias) / 2f,
    ),
    Size(width, height),
  )
}

/** Draws [picture] cropped into [frame]. Works in fractions of a pixel, so slow movement doesn't shake. */
internal fun DrawScope.drawPictureInFrame(
  picture: ImageBitmap,
  frame: Rect,
  focalPoint: FocalPoint,
  clip: Path,
  alpha: Float,
) {
  val size = Size(picture.width.toFloat(), picture.height.toFloat())
  if (frame.isEmpty || size.isEmpty()) return
  val covered = coverFrame(frame, size, focalPoint)
  clipPath(clip) {
    withTransform({
      translate(covered.left, covered.top)
      scale(covered.width / size.width, covered.height / size.height, pivot = Offset.Zero)
    }) {
      drawImage(picture, alpha = alpha, filterQuality = FilterQuality.Medium)
    }
  }
}

/**
 * Pulling a picture down closes the viewer. Sideways swipes still change the page, and nothing
 * happens while [isEnabled] is false, such as when the photo is zoomed in.
 */
internal suspend fun PointerInputScope.detectPullToClose(
  transition: ViewerTransition,
  isEnabled: () -> Boolean,
  onClose: () -> Unit,
) = coroutineScope {
  val closeDistance = CLOSE_DISTANCE.toPx()
  val closeVelocity = CLOSE_VELOCITY.toPx()
  fun pullFraction(offset: Offset) = offset.y / (size.height * FULL_PULL)
  awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (!isEnabled()) return@awaitEachGesture
    var offset = Offset.Zero
    val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
      if (overSlop > 0f && isEnabled()) {
        change.consume()
        offset = Offset(0f, overSlop)
      }
    } ?: return@awaitEachGesture

    val velocity = VelocityTracker()
    velocity.addPointerInputChange(start)
    transition.startGesture(this@coroutineScope)
    transition.dragTo(offset, pullFraction(offset))
    val finished = drag(start.id) { change ->
      velocity.addPointerInputChange(change)
      offset += change.positionChange()
      change.consume()
      transition.dragTo(offset, pullFraction(offset))
    }
    val speed = velocity.calculateVelocity().y
    val shouldClose = finished && speed > -closeVelocity && (offset.y > closeDistance || speed > closeVelocity)
    if (shouldClose) onClose() else launch { transition.cancelGesture() }
  }
}

/** Pulled this far down the screen, the gallery behind is fully visible. */
private const val FULL_PULL = 0.6f
private val CLOSE_DISTANCE = 96.dp
private val CLOSE_VELOCITY = 800.dp
