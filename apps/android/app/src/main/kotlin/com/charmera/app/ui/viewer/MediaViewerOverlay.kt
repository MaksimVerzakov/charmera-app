package com.charmera.app.ui.viewer

import android.app.Activity
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.widget.VideoView
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.data.player.CharmeraAviPlayer
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraRadii
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.gallery.FocalPoint
import com.charmera.core.gallery.SmartCropFocalPoint
import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

private val ViewerDateFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())
private val ViewerTimeFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

private const val ZOOMED_THRESHOLD = 1.05f
private const val DOUBLE_TAP_ZOOM = 2.2f
private const val MAX_ZOOM = 4f
private const val POSITION_UPDATE_MS = 40L
private const val SLOW_LOADING_MS = 500L
private const val COPY_TIMEOUT_MS = 100L

/** Room below the player controls for the Share and Delete row. */
private val BottomChromeClearance = CharmeraSpacing.Xxl * 2 + CharmeraSpacing.Xl

private const val SCRIM_EDGE_ALPHA = 0.65f
/** Dark enough for white text on a white picture (WCAG AA). */
private const val SCRIM_TEXT_ALPHA = 0.55f
private const val SCRIM_FADE_ALPHA = 0.2f
private val ScrimFade = CharmeraSpacing.Xxl + CharmeraSpacing.Lg

/**
 * Swipeable full-screen photo, synced MP4 video, and unconverted Charmera MJPEG `.avi` viewer
 * with tap-to-toggle immersive chrome, animated & clamped pinch-to-zoom, unified Compose video
 * transport controls, and Share/Rotate/Delete actions. It grows out of the tapped gallery tile and shrinks
 * back into the tile of the item on screen, also when pulled down or closed with Android's back gesture.
 * In landscape the picture fills the whole screen and the controls lie on top of it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaViewerOverlay(
  items: List<PhoneMediaItem>,
  initialIndex: Int,
  thumbnailLoader: ThumbnailLoader?,
  onBack: () -> Unit,
  onShare: (PhoneMediaItem) -> Unit,
  onRotate: (PhoneMediaItem) -> Unit,
  onDelete: (PhoneMediaItem) -> Unit,
  modifier: Modifier = Modifier,
  transition: ViewerTransition = remember { ViewerTransition(startsOpen = true) },
  tilePositions: MediaTilePositions = remember { MediaTilePositions() },
  isClosing: Boolean = false,
) {
  if (items.isEmpty()) {
    LaunchedEffect(Unit) { onBack() }
    return
  }

  val colors = CharmeraTheme.colors
  val safeInitialPage = initialIndex.coerceIn(0, items.lastIndex)
  val pagerState = rememberPagerState(
    initialPage = safeInitialPage,
    pageCount = { items.size },
  )
  val scope = rememberCoroutineScope()
  val currentOnBack by rememberUpdatedState(onBack)
  val isZoomed by remember(transition) {
    derivedStateOf { (transition.stage?.zoom ?: 1f) > ZOOMED_THRESHOLD }
  }
  var showChrome by remember { mutableStateOf(true) }
  // Players and neighbouring pages wait for the opening to finish, so they can't make it stutter
  var hasOpened by remember { mutableStateOf(transition.isOpen) }
  LaunchedEffect(transition.isOpen) {
    if (transition.isOpen) hasOpened = true
  }

  val activePage = pagerState.currentPage.coerceIn(0, items.lastIndex)
  val currentItem = items[activePage]
  SideEffect { transition.itemId = currentItem.id }

  PredictiveBackHandler(enabled = !isClosing) { events ->
    var hasStarted = false
    try {
      events.collect { event ->
        if (!hasStarted) {
          hasStarted = true
          transition.startGesture(scope)
        }
        transition.backGestureTo(event.progress)
      }
      currentOnBack()
    } catch (cancelled: CancellationException) {
      scope.launch { transition.cancelGesture() }
      throw cancelled
    }
  }

  val currentRevision = thumbnailLoader?.revisionOf(currentItem.contentUriString) ?: 0
  val cachedPicture = remember(currentItem.contentUriString, currentRevision) {
    thumbnailLoader?.getCachedFullPhoto(currentItem.contentUriString)
      ?: thumbnailLoader?.getCached(currentItem.contentUriString)
  }
  val flyingPicture = transition.picture ?: cachedPicture
  val isFlying = !transition.isOpen && flyingPicture != null
  val pageAlpha = { if (isFlying) 0f else transition.progress }
  val (formattedDate, formattedTime) = remember(currentItem.capturedEpochMs) {
    val zoned = Instant.ofEpochMilli(currentItem.capturedEpochMs.coerceAtLeast(0L))
      .atZone(ZoneId.systemDefault())
    zoned.format(ViewerDateFormatter) to zoned.format(ViewerTimeFormatter)
  }

  Surface(
    modifier = modifier
      .fillMaxSize()
      .drawBehind { drawRect(colors.surfaceTicker, alpha = transition.scrimAlpha) },
    color = Color.Transparent,
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .pointerInput(transition) {
          detectPullToClose(
            transition = transition,
            isEnabled = { transition.isOpen && !isZoomed && !pagerState.isScrollInProgress },
            onClose = { currentOnBack() },
          )
        },
    ) {
      val isOverlaid = maxWidth > maxHeight
      val overlayInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
      if (isOverlaid && !showChrome && transition.isOpen) HideSystemBars()

      // Horizontally swipeable full-screen stage
      HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isZoomed && transition.isOpen,
        beyondViewportPageCount = if (hasOpened) 1 else 0,
        key = { idx -> items[idx].id },
        modifier = Modifier
          .fillMaxSize()
          .then(if (isOverlaid) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()),
      ) { page ->
        val pageItem = items[page]
        val isActivePage = page == pagerState.settledPage
        val stage = remember(pageItem.id) { ViewerStage() }
        if (page == pagerState.currentPage) {
          SideEffect { transition.stage = stage }
        }
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          when {
            pageItem.type == MediaType.Photo -> FullScreenPhotoStage(
              item = pageItem,
              thumbnailLoader = thumbnailLoader,
              stage = stage,
              pageAlpha = pageAlpha,
              isActivePage = isActivePage,
              onToggleChrome = { showChrome = !showChrome },
            )
            pageItem.isAvi -> FullScreenAviStage(
              item = pageItem,
              thumbnailLoader = thumbnailLoader,
              stage = stage,
              pageAlpha = pageAlpha,
              chromeAlpha = { transition.chromeAlpha },
              canPlay = isActivePage && hasOpened,
              isHeld = !transition.isOpen,
              showChrome = showChrome,
              overlayInsets = overlayInsets.takeIf { isOverlaid },
              onToggleChrome = { showChrome = !showChrome },
            )
            else -> FullScreenVideoStage(
              item = pageItem,
              thumbnailLoader = thumbnailLoader,
              stage = stage,
              pageAlpha = pageAlpha,
              chromeAlpha = { transition.chromeAlpha },
              canPlay = isActivePage && hasOpened,
              isHeld = !transition.isOpen,
              showChrome = showChrome,
              overlayInsets = overlayInsets.takeIf { isOverlaid },
              onToggleChrome = { showChrome = !showChrome },
            )
          }
        }
      }

      if (isFlying) {
        FlyingPicture(
          picture = flyingPicture,
          transition = transition,
          tileBounds = { tilePositions.boundsOf(currentItem.id) },
          focalPoint = thumbnailLoader?.getCachedFocalPoint(currentItem.contentUriString)
            ?: SmartCropFocalPoint.Center,
        )
      }

      // Top navigation and two-row date/time bar, centered in portrait and next to the arrow in landscape
      AnimatedVisibility(
        visible = showChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.TopCenter)
          .graphicsLayer { alpha = transition.chromeAlpha },
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .then(
              if (isOverlaid) {
                Modifier
                  .background(edgeScrim(colors.surfaceTicker, isAtTop = true, covered = 0.5f))
                  .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                  .padding(bottom = ScrimFade)
              } else {
                Modifier.statusBarsPadding().background(colors.surfaceTicker)
              },
            )
            .padding(horizontal = CharmeraSpacing.Sm, vertical = CharmeraSpacing.Sm),
        ) {
          IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = "Back to gallery",
              tint = colors.inkInverse,
            )
          }
          Column(
            modifier = Modifier
              .align(if (isOverlaid) Alignment.CenterStart else Alignment.Center)
              .padding(horizontal = CharmeraSpacing.Xxl + CharmeraSpacing.Lg),
            horizontalAlignment = if (isOverlaid) Alignment.Start else Alignment.CenterHorizontally,
          ) {
            Text(
              text = formattedDate,
              style = CharmeraTheme.type.label,
              color = colors.inkInverse,
              textAlign = TextAlign.Center,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = formattedTime,
              style = CharmeraTheme.type.monoMeta,
              color = if (isOverlaid) colors.inkInverse else colors.inkInverseSecondary,
              textAlign = TextAlign.Center,
              maxLines = 1,
            )
          }
        }
      }

      // Bottom Share, Rotate & Delete bar
      AnimatedVisibility(
        visible = showChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .graphicsLayer { alpha = transition.chromeAlpha },
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .then(
              if (isOverlaid) {
                // Videos bring their own scrim, which also covers the player controls
                val isPhoto = currentItem.type == MediaType.Photo
                val scrim = Modifier.background(edgeScrim(colors.surfaceTicker, isAtTop = false, covered = 0.5f))
                Modifier
                  .then(if (isPhoto) scrim else Modifier)
                  .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                  .padding(top = ScrimFade)
              } else {
                Modifier.navigationBarsPadding().background(colors.surfaceTicker)
              },
            )
            .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ViewerActionButton(
            icon = Icons.Outlined.Share,
            label = "Share",
            onClick = { onShare(currentItem) },
          )
          if (currentItem.type == MediaType.Photo) {
            ViewerActionButton(
              icon = Icons.Outlined.Rotate90DegreesCw,
              label = "Rotate",
              onClick = { onRotate(currentItem) },
            )
          }
          ViewerActionButton(
            icon = Icons.Outlined.DeleteOutline,
            label = "Delete",
            onClick = { onDelete(currentItem) },
          )
        }
      }
    }
  }
}

@Composable
private fun FullScreenPhotoStage(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  stage: ViewerStage,
  pageAlpha: () -> Float,
  isActivePage: Boolean,
  onToggleChrome: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val scope = rememberCoroutineScope()
  val revision = thumbnailLoader?.revisionOf(item.contentUriString) ?: 0
  // Follows the revision, so a photo that was just turned is first drawn at its old angle
  val shownRevision by animateFloatAsState(
    targetValue = revision.toFloat(),
    animationSpec = CharmeraMotion.spatial(0.001f),
    label = "photoTurn",
  )
  var fullBitmap by remember(item.contentUriString, revision) {
    mutableStateOf<ImageBitmap?>(
      thumbnailLoader?.getCachedFullPhoto(item.contentUriString)
        ?: thumbnailLoader?.getCached(item.contentUriString),
    )
  }
  SideEffect { stage.copyPicture = { fullBitmap } }
  var zoomJob by remember { mutableStateOf<Job?>(null) }

  fun clampPan(raw: Offset, zoom: Float): Offset {
    val picture = fullBitmap ?: return Offset.Zero
    if (stage.area.isEmpty) return Offset.Zero
    val fitted = fitInside(stage.area, Size(picture.width.toFloat(), picture.height.toFloat()))
    val maxX = ((fitted.width * zoom - stage.area.width) / 2f).coerceAtLeast(0f)
    val maxY = ((fitted.height * zoom - stage.area.height) / 2f).coerceAtLeast(0f)
    return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
  }

  // Keeps the spot under the fingers in place while the zoom changes
  fun panAround(point: Offset, zoom: Float): Offset {
    val fromCenter = point - Offset(stage.area.width / 2f, stage.area.height / 2f)
    return clampPan(fromCenter - (fromCenter - stage.pan) * (zoom / stage.zoom), zoom)
  }

  fun animateZoom(targetZoom: Float, targetPan: Offset) {
    val fromZoom = stage.zoom
    val fromPan = stage.pan
    zoomJob?.cancel()
    zoomJob = scope.launch {
      animate(0f, 1f, animationSpec = CharmeraMotion.spatial(0.001f)) { done, _ ->
        stage.zoom = lerp(fromZoom, targetZoom, done)
        stage.pan = lerp(fromPan, targetPan, done)
      }
    }
  }

  LaunchedEffect(isActivePage) {
    if (!isActivePage) {
      zoomJob?.cancel()
      stage.zoom = 1f
      stage.pan = Offset.Zero
    }
  }

  LaunchedEffect(revision) {
    if (stage.zoom > 1f) animateZoom(1f, Offset.Zero)
  }

  LaunchedEffect(item.contentUriString, revision) {
    if (thumbnailLoader != null && item.contentUriString.isNotBlank()) {
      thumbnailLoader.loadFullPhoto(item.contentUriString)?.let { loaded ->
        fullBitmap = loaded
      }
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .onGloballyPositioned { stage.area = it.areaInRoot() }
      .pointerInput(item.contentUriString, revision) {
        detectTapGestures(
          onTap = { onToggleChrome() },
          onDoubleTap = { point ->
            if (stage.zoom > ZOOMED_THRESHOLD) {
              animateZoom(1f, Offset.Zero)
            } else {
              animateZoom(DOUBLE_TAP_ZOOM, panAround(point, DOUBLE_TAP_ZOOM))
            }
          },
        )
      }
      .pointerInput(item.contentUriString, revision) {
        // Only consume touch events during 2-finger pinch or while already zoomed so single-finger
        // horizontal swipes pass cleanly to HorizontalPager.
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          var hasTransformed = false
          do {
            val event = awaitPointerEvent()
            val pointerCount = event.changes.count { it.pressed }
            val isMoving = event.changes.any { it.positionChanged() }
            if (isMoving && (pointerCount >= 2 || stage.zoom > ZOOMED_THRESHOLD)) {
              zoomJob?.cancel()
              hasTransformed = true
              val nextZoom = (stage.zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
              val centroid = event.calculateCentroid(useCurrent = false)
              val around = if (centroid.isSpecified) panAround(centroid, nextZoom) else stage.pan
              stage.pan = clampPan(around + event.calculatePan(), nextZoom)
              stage.zoom = nextZoom
              event.changes.forEach { change ->
                if (change.positionChanged()) change.consume()
              }
            }
          } while (event.changes.any { it.pressed })
          if (hasTransformed && stage.zoom <= ZOOMED_THRESHOLD) animateZoom(1f, Offset.Zero)
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    when {
      fullBitmap != null -> {
        val picture = fullBitmap!!
        Image(
          bitmap = picture,
          contentDescription = item.spokenDescription(),
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              alpha = pageAlpha()
              val turnsLeft = shownRevision - revision
              val scale = stage.zoom *
                turnScale(stage.area, Size(picture.width.toFloat(), picture.height.toFloat()), turnsLeft)
              rotationZ = turnsLeft * 90f
              scaleX = scale
              scaleY = scale
              translationX = stage.pan.x
              translationY = stage.pan.y
            },
        )
      }
      LocalInspectionMode.current -> {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        ) {
          Text(
            text = item.displayName,
            style = CharmeraTheme.type.title,
            color = colors.inkInverse,
          )
          Text(
            text = "1440 × 1080 · JPEG",
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkInverseSecondary,
          )
        }
      }
      else -> {
        CircularProgressIndicator(color = colors.brandYellow)
      }
    }
  }
}

@Composable
private fun FullScreenAviStage(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  stage: ViewerStage,
  pageAlpha: () -> Float,
  chromeAlpha: () -> Float,
  canPlay: Boolean,
  isHeld: Boolean,
  showChrome: Boolean,
  overlayInsets: WindowInsets?,
  onToggleChrome: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          start = CharmeraSpacing.Lg,
          end = CharmeraSpacing.Lg,
          bottom = BottomChromeClearance,
        ),
      verticalArrangement = Arrangement.SpaceBetween,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
        ) {
          Icon(
            imageVector = Icons.Outlined.PlayCircleOutline,
            contentDescription = "Play video",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
          )
          PhoneMediaGrouper.formatDuration(item.durationMs)?.let { duration ->
            Text(
              text = duration,
              style = CharmeraTheme.type.monoMeta,
              color = colors.inkInverse,
            )
          }
        }
      }
      VideoTransportControls(
        isPlaying = false,
        isMuted = false,
        positionMs = 2_000L,
        durationMs = item.durationMs ?: 6_000L,
        onTogglePlay = {},
        onSeekTo = {},
        onToggleMute = {},
      )
    }
    return
  }

  val context = LocalContext.current
  val player = remember(item.contentUriString, canPlay) { CharmeraAviPlayer(context.applicationContext) }
  val state by player.state.collectAsState()
  val poster = rememberPoster(item, thumbnailLoader)

  DisposableEffect(player) {
    if (canPlay) player.load(item.contentUriString, autoPlay = true)
    onDispose {
      player.release()
    }
  }

  var resumesAfterHold by remember(player) { mutableStateOf(false) }
  LaunchedEffect(player, isHeld) {
    if (isHeld) {
      resumesAfterHold = player.state.value.isPlaying
      player.pause()
    } else if (resumesAfterHold) {
      resumesAfterHold = false
      player.togglePlayPause()
    }
  }
  val shownFrame = state.currentFrame ?: poster
  SideEffect { stage.copyPicture = { shownFrame } }

  VideoStageLayout(
    stage = stage,
    pageAlpha = pageAlpha,
    chromeAlpha = chromeAlpha,
    showChrome = showChrome,
    overlayInsets = overlayInsets,
    canTogglePlay = state.index != null,
    onTogglePlay = player::togglePlayPause,
    onToggleChrome = onToggleChrome,
    controls = { controlsModifier ->
      if (state.errorMessage == null) {
        VideoTransportControls(
          isPlaying = state.isPlaying,
          isMuted = state.isMuted,
          positionMs = state.currentPositionMs,
          durationMs = if (state.index != null) state.durationMs else item.durationMs ?: 0L,
          onTogglePlay = player::togglePlayPause,
          onSeekTo = player::seekTo,
          onToggleMute = player::toggleMute,
          isOneRow = overlayInsets != null,
          modifier = controlsModifier,
        )
      }
    },
  ) {
    if (shownFrame != null) {
      Image(
        bitmap = shownFrame,
        contentDescription = item.spokenDescription(),
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )
    }

    when {
      state.isLoading -> if (canPlay) SlowLoadingIndicator()
      state.errorMessage != null -> {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          modifier = Modifier.padding(CharmeraSpacing.Lg),
        ) {
          CharmeraStatusBadge(label = "PLAYBACK ERROR", tone = StatusBadgeTone.Error)
          Text(
            text = state.errorMessage!!,
            style = CharmeraTheme.type.body,
            color = colors.inkInverse,
          )
        }
      }
    }
    PausedIcon(
      isVisible = state.index != null && !state.isPlaying && !isHeld,
      onClick = if (overlayInsets != null) player::togglePlayPause else null,
    )
  }
}

@Composable
private fun FullScreenVideoStage(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  stage: ViewerStage,
  pageAlpha: () -> Float,
  chromeAlpha: () -> Float,
  canPlay: Boolean,
  isHeld: Boolean,
  showChrome: Boolean,
  overlayInsets: WindowInsets?,
  onToggleChrome: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          start = CharmeraSpacing.Lg,
          end = CharmeraSpacing.Lg,
          bottom = BottomChromeClearance,
        ),
      verticalArrangement = Arrangement.SpaceBetween,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
        ) {
          Icon(
            imageVector = Icons.Outlined.PlayCircleOutline,
            contentDescription = "Play video",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
          )
          PhoneMediaGrouper.formatDuration(item.durationMs)?.let { duration ->
            Text(
              text = duration,
              style = CharmeraTheme.type.monoMeta,
              color = colors.inkInverse,
            )
          }
        }
      }
      VideoTransportControls(
        isPlaying = false,
        isMuted = false,
        positionMs = 18_000L,
        durationMs = item.durationMs ?: 67_000L,
        onTogglePlay = {},
        onSeekTo = {},
        onToggleMute = {},
      )
    }
    return
  }

  var videoViewRef by remember(item.contentUriString) { mutableStateOf<VideoView?>(null) }
  var mediaPlayerRef by remember(item.contentUriString) { mutableStateOf<MediaPlayer?>(null) }
  var isPlaying by remember(item.contentUriString) { mutableStateOf(false) }
  var isMuted by remember(item.contentUriString) { mutableStateOf(false) }
  var positionMs by remember(item.contentUriString) { mutableLongStateOf(0L) }
  var durationMs by remember(item.contentUriString) { mutableLongStateOf(item.durationMs ?: 0L) }

  // The poster covers the player until its first frame is drawn, so the screen never flashes black
  val poster = rememberPoster(item, thumbnailLoader)
  var hasFirstFrame by remember(item.contentUriString, canPlay) { mutableStateOf(false) }
  SideEffect {
    stage.copyPicture = { videoViewRef?.takeIf { hasFirstFrame }?.copyPicture() ?: poster }
  }

  LaunchedEffect(videoViewRef, isPlaying) {
    while (isPlaying) {
      val view = videoViewRef
      if (view != null) {
        positionMs = view.currentPosition.toLong().coerceAtLeast(0L)
        if (view.duration > 0) durationMs = view.duration.toLong()
        if (positionMs > 0L) hasFirstFrame = true
        if (!view.isPlaying) isPlaying = false
      }
      delay(POSITION_UPDATE_MS)
    }
  }

  var resumesAfterHold by remember(item.contentUriString) { mutableStateOf(false) }
  LaunchedEffect(isHeld) {
    val view = videoViewRef ?: return@LaunchedEffect
    if (isHeld) {
      resumesAfterHold = view.isPlaying
      if (view.isPlaying) view.pause()
      isPlaying = false
    } else if (resumesAfterHold) {
      resumesAfterHold = false
      view.start()
      isPlaying = true
    }
  }

  fun togglePlay() {
    val view = videoViewRef ?: return
    if (view.isPlaying) {
      view.pause()
      isPlaying = false
    } else {
      view.start()
      isPlaying = true
    }
  }

  fun toggleMute() {
    val nextMuted = !isMuted
    isMuted = nextMuted
    val vol = if (nextMuted) 0f else 1f
    runCatching { mediaPlayerRef?.setVolume(vol, vol) }
  }

  VideoStageLayout(
    stage = stage,
    pageAlpha = pageAlpha,
    chromeAlpha = chromeAlpha,
    showChrome = showChrome,
    overlayInsets = overlayInsets,
    canTogglePlay = true,
    onTogglePlay = ::togglePlay,
    onToggleChrome = onToggleChrome,
    controls = { controlsModifier ->
      VideoTransportControls(
        isPlaying = isPlaying,
        isMuted = isMuted,
        positionMs = positionMs,
        durationMs = durationMs.coerceAtLeast(1L),
        onTogglePlay = ::togglePlay,
        onSeekTo = { targetMs ->
          positionMs = targetMs
          runCatching { videoViewRef?.seekTo(targetMs.toInt()) }
        },
        onToggleMute = ::toggleMute,
        isOneRow = overlayInsets != null,
        modifier = controlsModifier,
      )
    },
  ) {
    if (canPlay) {
      AndroidView(
        factory = { ctx ->
          VideoView(ctx).apply {
            setOnPreparedListener { player ->
              mediaPlayerRef = player
              player.isLooping = false
              val vol = if (isMuted) 0f else 1f
              player.setVolume(vol, vol)
              if (player.duration > 0) durationMs = player.duration.toLong()
              start()
              isPlaying = true
            }
            setOnInfoListener { _, what, _ ->
              if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) hasFirstFrame = true
              false
            }
            setOnCompletionListener {
              isPlaying = false
              positionMs = durationMs
            }
            setVideoURI(Uri.parse(item.contentUriString))
          }.also { videoViewRef = it }
        },
        onRelease = { view ->
          runCatching { view.stopPlayback() }
          mediaPlayerRef = null
          videoViewRef = null
          isPlaying = false
          positionMs = 0L
        },
        modifier = Modifier.fillMaxSize(),
      )
    }

    if (!hasFirstFrame && poster != null) {
      Image(
        bitmap = poster,
        contentDescription = item.spokenDescription(),
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )
    }
    if (canPlay && !hasFirstFrame) SlowLoadingIndicator()
    PausedIcon(
      isVisible = hasFirstFrame && !isPlaying && !isHeld,
      onClick = if (overlayInsets != null) ::togglePlay else null,
    )
  }
}

/**
 * A video with its player controls. In portrait the controls sit below the picture and a tap plays or
 * pauses. In landscape, when [overlayInsets] is set, they lie on top of it and a tap hides or shows them.
 */
@Composable
private fun VideoStageLayout(
  stage: ViewerStage,
  pageAlpha: () -> Float,
  chromeAlpha: () -> Float,
  showChrome: Boolean,
  overlayInsets: WindowInsets?,
  canTogglePlay: Boolean,
  onTogglePlay: () -> Unit,
  onToggleChrome: () -> Unit,
  controls: @Composable (Modifier) -> Unit,
  picture: @Composable BoxScope.() -> Unit,
) {
  val pictureModifier = Modifier
    .onGloballyPositioned { stage.area = it.areaInRoot() }
    .graphicsLayer { alpha = pageAlpha() }
  val controlsModifier = Modifier.padding(horizontal = CharmeraSpacing.Lg)

  if (overlayInsets != null) {
    Box(modifier = Modifier.fillMaxSize()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .then(pictureModifier)
          .clickable(
            interactionSource = null,
            indication = null,
            onClickLabel = if (showChrome) "Hide controls" else "Show controls",
            onClick = onToggleChrome,
          ),
        contentAlignment = Alignment.Center,
        content = picture,
      )
      AnimatedVisibility(
        visible = showChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .graphicsLayer { alpha = chromeAlpha() },
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .background(edgeScrim(CharmeraTheme.colors.surfaceTicker, isAtTop = false, covered = 0.65f))
            .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(top = ScrimFade, bottom = BottomChromeClearance),
        ) {
          controls(controlsModifier)
        }
      }
    }
  } else {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(bottom = if (showChrome) BottomChromeClearance else CharmeraSpacing.Md),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .then(pictureModifier)
          .clickable(enabled = canTogglePlay, onClick = onTogglePlay),
        contentAlignment = Alignment.Center,
        content = picture,
      )
      if (showChrome) controls(controlsModifier.graphicsLayer { alpha = chromeAlpha() })
    }
  }
}

/**
 * A shadow from the top or bottom edge that keeps the controls readable on any picture. It stays dark
 * for the [covered] part, where the text is, and fades out softly after it.
 */
private fun edgeScrim(color: Color, isAtTop: Boolean, covered: Float): Brush {
  val stops = listOf(
    0f to SCRIM_EDGE_ALPHA,
    covered to SCRIM_TEXT_ALPHA,
    (covered + 1f) / 2f to SCRIM_FADE_ALPHA,
    1f to 0f,
  ).map { (distance, alpha) -> (if (isAtTop) distance else 1f - distance) to color.copy(alpha = alpha) }
  return Brush.verticalGradient(*stops.sortedBy { it.first }.toTypedArray())
}

/** Leaves only the picture on screen. The status and navigation bars return when this leaves. */
@Composable
private fun HideSystemBars() {
  if (LocalInspectionMode.current) return
  val view = LocalView.current
  DisposableEffect(view) {
    val window = (view.context as? Activity)?.window
    val controller = window?.let { WindowCompat.getInsetsController(it, view) }
    controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller?.hide(WindowInsetsCompat.Type.systemBars())
    onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
  }
}

/** The gallery thumbnail, shown at full size until the player has a frame of its own. */
@Composable
private fun rememberPoster(item: PhoneMediaItem, thumbnailLoader: ThumbnailLoader?): ImageBitmap? {
  var poster by remember(item.contentUriString) {
    mutableStateOf(thumbnailLoader?.getCached(item.contentUriString))
  }
  LaunchedEffect(item.contentUriString) {
    if (poster == null) {
      poster = thumbnailLoader?.loadVideoThumbnail(item.contentUriString, targetPx = 720, isAvi = item.isAvi)
    }
  }
  return poster
}

/** A spinner that stays away when loading is quick, so it doesn't flash. */
@Composable
private fun SlowLoadingIndicator() {
  var isSlow by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    delay(SLOW_LOADING_MS)
    isSlow = true
  }
  if (isSlow) CircularProgressIndicator(color = CharmeraTheme.colors.brandYellow)
}

@Composable
private fun PausedIcon(isVisible: Boolean, onClick: (() -> Unit)?) {
  AnimatedVisibility(
    visible = isVisible,
    enter = fadeIn(CharmeraMotion.fade()) + scaleIn(CharmeraMotion.spatial(), initialScale = 0.8f),
    exit = fadeOut(CharmeraMotion.fade()) + scaleOut(CharmeraMotion.spatial(), targetScale = 0.8f),
  ) {
    Icon(
      imageVector = Icons.Outlined.PlayCircleOutline,
      contentDescription = "Play video",
      tint = CharmeraTheme.colors.brandYellow,
      modifier = Modifier
        .size(CharmeraSpacing.Xxl * 2)
        .then(
          if (onClick != null) {
            Modifier.clip(CharmeraShapes.Full).clickable(role = Role.Button, onClick = onClick)
          } else {
            Modifier
          },
        ),
    )
  }
}

/** The picture on its way between a gallery tile and full screen. */
@Composable
private fun FlyingPicture(
  picture: ImageBitmap,
  transition: ViewerTransition,
  tileBounds: () -> Rect?,
  focalPoint: FocalPoint,
) {
  val clip = remember { Path() }
  var origin by remember { mutableStateOf(Offset.Zero) }
  Canvas(
    modifier = Modifier
      .fillMaxSize()
      .onGloballyPositioned { origin = it.positionInRoot() },
  ) {
    val open = transition.openBounds(Size(picture.width.toFloat(), picture.height.toFloat())) ?: return@Canvas
    val progress = transition.progress
    val tile = tileBounds()
    // Without a tile on screen the picture shrinks slightly and fades instead
    val closed = tile ?: Rect(open.center - open.size.center * 0.9f, open.size * 0.9f)
    val frame = lerp(closed, open, progress).translate(-origin)
    val corner = CornerRadius(CharmeraRadii.Xs.toPx() * (1f - progress))
    clip.rewind()
    clip.addRoundRect(RoundRect(frame, corner))
    drawPictureInFrame(picture, frame, focalPoint, clip, alpha = if (tile == null) progress else 1f)
  }
}

private fun LayoutCoordinates.areaInRoot() = Rect(positionInRoot(), size.toSize())

/** Copies the frame the video player shows. Its surface is separate from the app's own drawing. */
private suspend fun VideoView.copyPicture(): ImageBitmap? {
  if (width <= 0 || height <= 0 || !holder.surface.isValid) return null
  return withTimeoutOrNull(COPY_TIMEOUT_MS) {
    suspendCancellableCoroutine { continuation ->
      val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      runCatching {
        PixelCopy.request(
          this@copyPicture,
          bitmap,
          { result -> continuation.resume(bitmap.takeIf { result == PixelCopy.SUCCESS }?.asImageBitmap()) },
          Handler(Looper.getMainLooper()),
        )
      }.onFailure { continuation.resume(null) }
    }
  }
}

@Composable
private fun VideoTransportControls(
  isPlaying: Boolean,
  isMuted: Boolean,
  positionMs: Long,
  durationMs: Long,
  onTogglePlay: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onToggleMute: () -> Unit,
  modifier: Modifier = Modifier,
  isOneRow: Boolean = false,
) {
  val colors = CharmeraTheme.colors
  val safeDuration = durationMs.coerceAtLeast(1L)
  val fraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(vertical = CharmeraSpacing.Sm),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
    ) {
      IconButton(onClick = onTogglePlay) {
        Icon(
          imageVector = if (isPlaying) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
          contentDescription = if (isPlaying) "Pause" else "Play",
          tint = colors.inkInverse,
        )
      }
      if (isOneRow) TransportTime(positionMs, colors.inkInverse)
      Slider(
        value = fraction,
        onValueChange = { next -> onSeekTo((next * safeDuration).toLong()) },
        modifier = Modifier.weight(1f),
        colors = SliderDefaults.colors(
          thumbColor = colors.brandYellow,
          activeTrackColor = colors.brandYellow,
          inactiveTrackColor = colors.inkInverseSecondary,
        ),
      )
      if (isOneRow) TransportTime(durationMs, colors.inkInverse)
      IconButton(onClick = onToggleMute) {
        Icon(
          imageVector = if (isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
          contentDescription = if (isMuted) "Unmute" else "Mute",
          tint = colors.inkInverse,
        )
      }
    }
    if (!isOneRow) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Md),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        TransportTime(positionMs, colors.inkInverse)
        TransportTime(durationMs, colors.inkInverseSecondary)
      }
    }
  }
}

@Composable
private fun TransportTime(ms: Long, color: Color) {
  Text(text = formatViewerClock(ms), style = CharmeraTheme.type.monoMeta, color = color)
}

@Composable
private fun ViewerActionButton(
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  Column(
    modifier = Modifier
      .defaultMinSize(
        minWidth = CharmeraSpacing.Xxl * 2,
        minHeight = CharmeraSpacing.Xl * 2,
      )
      .clip(CharmeraShapes.Card)
      .clickable(role = Role.Button, onClick = onClick)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = colors.inkInverse,
      modifier = Modifier.size(CharmeraSpacing.Xl),
    )
    Text(
      text = label,
      style = CharmeraTheme.type.label,
      color = colors.inkInverse,
    )
  }
}

private fun formatViewerClock(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return "%d:%02d".format(Locale.US, min, sec)
}
