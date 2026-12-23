package com.charmera.app.ui.viewer

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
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

private val ViewerTimestampFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("EEE, d MMM yyyy · HH:mm", Locale.getDefault())

/**
 * Swipeable full-screen photo, synced MP4 video, and unconverted Charmera MJPEG `.avi` viewer
 * with Share and Delete actions.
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

  LaunchedEffect(pagerState.settledPage) {
    isCurrentPageZoomed = false
  }

  val activePage = pagerState.currentPage.coerceIn(0, items.lastIndex)
  val currentItem = items[activePage]
  val formattedDate = remember(currentItem.capturedEpochMs) {
    Instant.ofEpochMilli(currentItem.capturedEpochMs.coerceAtLeast(0L))
      .atZone(ZoneId.systemDefault())
      .format(ViewerTimestampFormatter)
  }

  Surface(
    modifier = modifier.fillMaxSize(),
    color = colors.surfaceTicker,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      // Top navigation, timestamp, and pager counter bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Sm, vertical = CharmeraSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      ) {
        IconButton(onClick = onBack) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "Back to gallery",
            tint = colors.inkInverse,
          )
        }
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
        ) {
          Text(
            text = formattedDate,
            style = CharmeraTheme.type.label,
            color = colors.inkInverse,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = currentItem.displayName,
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (currentItem.isAvi) {
          CharmeraStatusBadge(
            label = "AVI",
            tone = StatusBadgeTone.Video,
            showDot = true,
          )
        }
        if (items.size > 1) {
          Text(
            text = "${activePage + 1} / ${items.size}",
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkSecondary,
            modifier = Modifier.padding(end = CharmeraSpacing.Md),
          )
        }
      }

      // Horizontally swipeable full-screen stage
      HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isCurrentPageZoomed,
        key = { idx -> items[idx].id },
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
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
              onZoomStateChanged = { zoomed ->
                if (page == pagerState.currentPage) {
                  isCurrentPageZoomed = zoomed
                }
              },
            )
            pageItem.isAvi -> FullScreenAviStage(
              item = pageItem,
              isActivePage = isActivePage,
            )
            else -> FullScreenVideoStage(
              item = pageItem,
              isActivePage = isActivePage,
            )
          }
        }
      }

      // Bottom Share & Delete bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Lg),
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

@Composable
private fun FullScreenPhotoStage(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  isActivePage: Boolean,
  onZoomStateChanged: (Boolean) -> Unit,
) {
  val colors = CharmeraTheme.colors
  var fullBitmap by remember(item.contentUriString) {
    mutableStateOf<ImageBitmap?>(
      thumbnailLoader?.getCachedFullPhoto(item.contentUriString)
        ?: thumbnailLoader?.getCached(item.contentUriString),
    )
  }
  var scale by remember(item.contentUriString) { mutableFloatStateOf(1f) }
  var offset by remember(item.contentUriString) { mutableStateOf(Offset.Zero) }

  LaunchedEffect(isActivePage) {
    if (!isActivePage && scale > 1f) {
      scale = 1f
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
      .pointerInput(item.contentUriString) {
        detectTapGestures(
          onDoubleTap = {
            val nextScale = if (scale > 1.1f) 1f else 2.2f
            scale = nextScale
            if (nextScale <= 1.05f) offset = Offset.Zero
            onZoomStateChanged(nextScale > 1.05f)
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
            if (pointerCount >= 2 || scale > 1.05f) {
              val zoom = event.calculateZoom()
              val pan = event.calculatePan()
              val nextScale = (scale * zoom).coerceIn(1f, 4f)
              scale = nextScale
              offset = if (nextScale > 1.05f) {
                Offset(offset.x + pan.x, offset.y + pan.y)
              } else {
                Offset.Zero
              }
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
          contentDescription = item.displayName,
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(
              scaleX = scale,
              scaleY = scale,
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
            color = colors.inkSecondary,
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
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = CharmeraSpacing.Lg),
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
            contentDescription = "Play AVI video ${item.displayName}",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
          )
          Text(
            text = "MJPEG AVI · ${PhoneMediaGrouper.formatDuration(item.durationMs) ?: "0:06"}",
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkInverse,
          )
        }
      }
      AviTransportControls(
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
    modifier = Modifier.fillMaxSize(),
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
          contentDescription = item.displayName,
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
            CharmeraStatusBadge(label = "AVI PLAYBACK ERROR", tone = StatusBadgeTone.Error)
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
            contentDescription = "Play AVI clip",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
          )
        }
      }
    }

    if (state.index != null) {
      AviTransportControls(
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
private fun AviTransportControls(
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
          inactiveTrackColor = colors.inkSecondary,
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
        color = colors.inkSecondary,
      )
    }
  }
}

@Composable
private fun FullScreenVideoStage(
  item: PhoneMediaItem,
  isActivePage: Boolean,
) {
  val colors = CharmeraTheme.colors
  val isPreview = LocalInspectionMode.current

  if (isPreview || item.contentUriString.isBlank()) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Icon(
        imageVector = Icons.Outlined.PlayCircleOutline,
        contentDescription = "Play video ${item.displayName}",
        tint = colors.brandYellow,
        modifier = Modifier.size(CharmeraSpacing.Xxl * 2),
      )
      PhoneMediaGrouper.formatDuration(item.durationMs)?.let { duration ->
        Text(
          text = "MP4 · $duration",
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkInverse,
        )
      }
    }
    return
  }

  AndroidView(
    factory = { ctx ->
      VideoView(ctx).apply {
        val controller = MediaController(ctx)
        controller.setAnchorView(this)
        setMediaController(controller)
        setVideoURI(Uri.parse(item.contentUriString))
        setOnPreparedListener { player ->
          player.isLooping = false
          if (isActivePage) start()
        }
      }
    },
    update = { view ->
      if (view.tag != item.contentUriString) {
        view.tag = item.contentUriString
        view.setVideoURI(Uri.parse(item.contentUriString))
        if (isActivePage) view.start()
      } else if (!isActivePage && view.isPlaying) {
        view.pause()
      }
    },
    onRelease = { view ->
      runCatching { view.stopPlayback() }
    },
    modifier = Modifier.fillMaxSize(),
  )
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
      contentDescription = label,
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
