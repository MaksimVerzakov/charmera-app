package com.charmera.app.ui.viewer

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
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
 * Full-screen photo & synced MP4 video viewer with Share and Delete actions.
 */
@Composable
fun MediaViewerOverlay(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  onBack: () -> Unit,
  onShare: (PhoneMediaItem) -> Unit,
  onDelete: (PhoneMediaItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val formattedDate = remember(item.capturedEpochMs) {
    Instant.ofEpochMilli(item.capturedEpochMs.coerceAtLeast(0L))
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
      // Top navigation & timestamp bar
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
            text = item.displayName,
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      // Main photo or MP4 video stage
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        when (item.type) {
          MediaType.Photo -> FullScreenPhotoStage(
            item = item,
            thumbnailLoader = thumbnailLoader,
          )
          MediaType.Video -> FullScreenVideoStage(
            item = item,
          )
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
          onClick = { onShare(item) },
        )
        ViewerActionButton(
          icon = Icons.Outlined.DeleteOutline,
          label = "Delete",
          onClick = { onDelete(item) },
        )
      }
    }
  }
}

@Composable
private fun FullScreenPhotoStage(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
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
            scale = if (scale > 1.1f) 1f else 2.2f
            if (scale == 1f) offset = Offset.Zero
          },
        )
      }
      .pointerInput(item.contentUriString) {
        detectTransformGestures { _, pan, zoom, _ ->
          val nextScale = (scale * zoom).coerceIn(1f, 4f)
          scale = nextScale
          offset = if (nextScale > 1f) {
            Offset(offset.x + pan.x, offset.y + pan.y)
          } else {
            Offset.Zero
          }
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
private fun FullScreenVideoStage(
  item: PhoneMediaItem,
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
          start()
        }
      }
    },
    update = { view ->
      val targetUri = Uri.parse(item.contentUriString)
      if (view.tag != item.contentUriString) {
        view.tag = item.contentUriString
        view.setVideoURI(targetUri)
        view.start()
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
