package com.charmera.app.ui.viewer

import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.data.player.CharmeraAviPlayer
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ViewerDateFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())
private val ViewerTimeFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

/**
 * Swipeable full-screen photo, synced MP4 video, and unconverted Charmera MJPEG `.avi` viewer
 * with tap-to-toggle immersive chrome, animated & clamped pinch-to-zoom, unified Compose video
 * transport controls, and Share/Delete actions.
 */
@Composable
fun MediaViewerOverlay(
  items: List<PhoneMediaItem>,
  initialIndex: Int,
  thumbnailLoader: ThumbnailLoader?,
  onBack: () -> Unit,
  onShare: (PhoneMediaItem) -> Unit,
  onDelete: (PhoneMediaItem) -> Unit,
  modifier: Modifier = Modifier,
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
  var isCurrentPageZoomed by remember { mutableStateOf(false) }
  var showChrome by remember { mutableStateOf(true) }

  LaunchedEffect(pagerState.settledPage) {
    isCurrentPageZoomed = false
  }

  val activePage = pagerState.currentPage.coerceIn(0, items.lastIndex)
  val currentItem = items[activePage]
  val (formattedDate, formattedTime) = remember(currentItem.capturedEpochMs) {
    val zoned = Instant.ofEpochMilli(currentItem.capturedEpochMs.coerceAtLeast(0L))
      .atZone(ZoneId.systemDefault())
    zoned.format(ViewerDateFormatter) to zoned.format(ViewerTimeFormatter)
  }

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceTicker,
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      // Horizontally swipeable full-screen stage
      HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isCurrentPageZoomed,
        key = { idx -> items[idx].id },
        modifier = Modifier.fillMaxSize(),
      ) { page ->
        val pageItem = items[page]
        val isActivePage = page == pagerState.settledPage
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          when {
            pageItem.type == MediaType.Photo -> FullScreenPhotoStage(
              item = pageItem,
              thumbnailLoader = thumbnailLoader,
              isActivePage = isActivePage,
              onToggleChrome = { showChrome = !showChrome },
              onZoomStateChanged = { zoomed ->
                if (page == pagerState.currentPage) {
                  isCurrentPageZoomed = zoomed
                }
              },
            )
            pageItem.isAvi -> FullScreenAviStage(
              item = pageItem,
              isActivePage = isActivePage,
              showChrome = showChrome,
            )
            else -> FullScreenVideoStage(
              item = pageItem,
              isActivePage = isActivePage,
              showChrome = showChrome,
            )
          }
        }
      }

      // Top navigation and centered two-row date/time bar
      AnimatedVisibility(
        visible = showChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceTicker)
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
              .align(Alignment.Center)
              .padding(horizontal = CharmeraSpacing.Xxl + CharmeraSpacing.Lg),
            horizontalAlignment = Alignment.CenterHorizontally,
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
              color = colors.inkInverseSecondary,
              textAlign = TextAlign.Center,
              maxLines = 1,
            )
          }
        }
      }

      // Bottom Share & Delete bar
      AnimatedVisibility(
        visible = showChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceTicker)
            .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ViewerActionButton(
            icon = Icons.Outlined.Share,
            label = "Share",
            onClick = { onShare(currentItem) },
          )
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
  isActivePage: Boolean,
  onToggleChrome: () -> Unit,
  onZoomStateChanged: (Boolean) -> Unit,
) {
  val colors = CharmeraTheme.colors
  val scope = rememberCoroutineScope()
  var fullBitmap by remember(item.contentUriString) {
    mutableStateOf<ImageBitmap?>(
      thumbnailLoader?.getCachedFullPhoto(item.contentUriString)
        ?: thumbnailLoader?.getCached(item.contentUriString),
    )
  }
  val scaleAnim = remember(item.contentUriString) { Animatable(1f) }
  var offset by remember(item.contentUriString) { mutableStateOf(Offset.Zero) }
  var containerSize by remember { mutableStateOf(IntSize.Zero) }

  fun clampOffset(raw: Offset, currentScale: Float): Offset {
    if (currentScale <= 1.05f || containerSize == IntSize.Zero) return Offset.Zero
    val maxX = ((containerSize.width * (currentScale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((containerSize.height * (currentScale - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
      x = raw.x.coerceIn(-maxX, maxX),
      y = raw.y.coerceIn(-maxY, maxY),
    )
  }

  LaunchedEffect(isActivePage) {
    if (!isActivePage && scaleAnim.value > 1f) {
      scaleAnim.snapTo(1f)
      offset = Offset.Zero
    }
  }

  LaunchedEffect(item.contentUriString) {
    if (thumbnailLoader != null && item.contentUriString.isNotBlank()) {
      thumbnailLoader.loadFullPhoto(item.contentUriString)?.let { loaded ->
        fullBitmap = loaded
      }
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .onSizeChanged { containerSize = it }
      .pointerInput(item.contentUriString) {
        detectTapGestures(
          onTap = { onToggleChrome() },
          onDoubleTap = {
            val nextScale = if (scaleAnim.value > 1.1f) 1f else 2.2f
            onZoomStateChanged(nextScale > 1.05f)
            if (nextScale <= 1.05f) offset = Offset.Zero
            scope.launch {
              scaleAnim.animateTo(
                targetValue = nextScale,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
              )
            }
          },
        )
      }
      .pointerInput(item.contentUriString) {
        // Only consume touch events during 2-finger pinch or while already zoomed so single-finger
        // horizontal swipes pass cleanly to HorizontalPager.
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          do {
            val event = awaitPointerEvent()
            val pointerCount = event.changes.count { it.pressed }
            if (pointerCount >= 2 || scaleAnim.value > 1.05f) {
              val zoom = event.calculateZoom()
              val pan = event.calculatePan()
              val nextScale = (scaleAnim.value * zoom).coerceIn(1f, 4f)
              scope.launch { scaleAnim.snapTo(nextScale) }
              offset = clampOffset(Offset(offset.x + pan.x, offset.y + pan.y), nextScale)
              onZoomStateChanged(nextScale > 1.05f)
              if (pointerCount >= 2 || nextScale > 1.05f) {
                event.changes.forEach { change ->
                  if (change.positionChanged()) change.consume()
                }
              }
            }
          } while (event.changes.any { it.pressed })
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    when {
      fullBitmap != null -> {
        Image(
          bitmap = fullBitmap!!,
          contentDescription = item.spokenDescription(),
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(
              scaleX = scaleAnim.value,
              scaleY = scaleAnim.value,
              translationX = offset.x,
              translationY = offset.y,
            ),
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
  isActivePage: Boolean,
  showChrome: Boolean,
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current
  val bottomChromeClearance = CharmeraSpacing.Xxl * 2 + CharmeraSpacing.Xl

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          start = CharmeraSpacing.Lg,
          end = CharmeraSpacing.Lg,
          bottom = bottomChromeClearance,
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
  val player = remember(item.contentUriString) { CharmeraAviPlayer(context.applicationContext) }
  val state by player.state.collectAsState()

  DisposableEffect(item.contentUriString) {
    player.load(item.contentUriString, autoPlay = isActivePage)
    onDispose {
      player.release()
    }
  }

  LaunchedEffect(isActivePage) {
    if (!isActivePage) {
      player.pause()
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(bottom = if (showChrome) bottomChromeClearance else CharmeraSpacing.Md),
    verticalArrangement = Arrangement.SpaceBetween,
  ) {
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .clickable(enabled = state.index != null) { player.togglePlayPause() },
      contentAlignment = Alignment.Center,
    ) {
      val frame = state.currentFrame
      if (frame != null) {
        Image(
          bitmap = frame,
          contentDescription = item.spokenDescription(),
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
      }

      when {
        state.isLoading -> {
          CircularProgressIndicator(color = colors.brandYellow)
        }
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
        !state.isPlaying -> {
          Icon(
            imageVector = Icons.Outlined.PlayCircleOutline,
            contentDescription = "Play video",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
          )
        }
      }
    }

    if (state.index != null && showChrome) {
      VideoTransportControls(
        isPlaying = state.isPlaying,
        isMuted = state.isMuted,
        positionMs = state.currentPositionMs,
        durationMs = state.durationMs,
        onTogglePlay = player::togglePlayPause,
        onSeekTo = player::seekTo,
        onToggleMute = player::toggleMute,
        modifier = Modifier.padding(horizontal = CharmeraSpacing.Lg),
      )
    }
  }
}

@Composable
private fun FullScreenVideoStage(
  item: PhoneMediaItem,
  isActivePage: Boolean,
  showChrome: Boolean,
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current
  val bottomChromeClearance = CharmeraSpacing.Xxl * 2 + CharmeraSpacing.Xl

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          start = CharmeraSpacing.Lg,
          end = CharmeraSpacing.Lg,
          bottom = bottomChromeClearance,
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

  LaunchedEffect(videoViewRef, isPlaying) {
    while (isPlaying) {
      val view = videoViewRef
      if (view != null) {
        positionMs = view.currentPosition.toLong().coerceAtLeast(0L)
        if (view.duration > 0) durationMs = view.duration.toLong()
        if (!view.isPlaying) isPlaying = false
      }
      delay(200L)
    }
  }

  LaunchedEffect(isActivePage) {
    if (!isActivePage) {
      videoViewRef?.let { view ->
        if (view.isPlaying) view.pause()
      }
      isPlaying = false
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

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(bottom = if (showChrome) bottomChromeClearance else CharmeraSpacing.Md),
    verticalArrangement = Arrangement.SpaceBetween,
  ) {
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .clickable { togglePlay() },
      contentAlignment = Alignment.Center,
    ) {
      AndroidView(
        factory = { ctx ->
          VideoView(ctx).apply {
            setVideoURI(Uri.parse(item.contentUriString))
            setOnPreparedListener { player ->
              mediaPlayerRef = player
              player.isLooping = false
              val vol = if (isMuted) 0f else 1f
              player.setVolume(vol, vol)
              if (player.duration > 0) durationMs = player.duration.toLong()
              if (isActivePage) {
                start()
                isPlaying = true
              }
            }
            setOnCompletionListener {
              isPlaying = false
              positionMs = durationMs
            }
          }.also { videoViewRef = it }
        },
        update = { view ->
          videoViewRef = view
          if (view.tag != item.contentUriString) {
            view.tag = item.contentUriString
            view.setVideoURI(Uri.parse(item.contentUriString))
            if (isActivePage) {
              view.start()
              isPlaying = true
            }
          } else if (!isActivePage && view.isPlaying) {
            view.pause()
            isPlaying = false
          }
        },
        onRelease = { view ->
          runCatching { view.stopPlayback() }
          mediaPlayerRef = null
          videoViewRef = null
        },
        modifier = Modifier.fillMaxSize(),
      )

      if (!isPlaying) {
        Icon(
          imageVector = Icons.Outlined.PlayCircleOutline,
          contentDescription = "Play video",
          tint = colors.brandYellow,
          modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
        )
      }
    }

    if (showChrome) {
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
        modifier = Modifier.padding(horizontal = CharmeraSpacing.Lg),
      )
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
      IconButton(onClick = onToggleMute) {
        Icon(
          imageVector = if (isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
          contentDescription = if (isMuted) "Unmute" else "Mute",
          tint = colors.inkInverse,
        )
      }
    }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = CharmeraSpacing.Md),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = formatViewerClock(positionMs),
        style = CharmeraTheme.type.monoMeta,
        color = colors.inkInverse,
      )
      Text(
        text = formatViewerClock(durationMs),
        style = CharmeraTheme.type.monoMeta,
        color = colors.inkInverseSecondary,
      )
    }
  }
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
      .background(colors.surfaceTicker)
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
