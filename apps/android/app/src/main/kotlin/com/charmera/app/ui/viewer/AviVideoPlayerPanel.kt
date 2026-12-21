package com.charmera.app.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.charmera.app.data.player.CharmeraAviPlayer
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.avi.AviContainerIndex
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaSourceKind
import java.util.Locale

@Composable
fun AviVideoPlayerPanel(
  item: CameraMediaItem,
  formattedShotDate: String,
  formattedSize: String,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val colors = CharmeraTheme.colors
  val player = remember(item.uriString) { CharmeraAviPlayer(context.applicationContext) }
  val state by player.state.collectAsState()

  DisposableEffect(item.uriString) {
    player.load(item.uriString)
    onDispose {
      player.release()
    }
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
  ) {
    // 4:3 Video viewport on Kodak ticker-black canvas
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(4f / 3f)
        .clip(CharmeraShapes.Panel)
        .background(colors.surfaceTicker)
        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
        .clickable(enabled = state.index != null) { player.togglePlayPause() },
      contentAlignment = Alignment.Center,
    ) {
      val frame = state.currentFrame
      if (frame != null) {
        Image(
          bitmap = frame,
          contentDescription = "AVI frame for ${item.displayName}",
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
            CharmeraStatusBadge(label = "AVI DECODE ERROR", tone = StatusBadgeTone.Error)
            Text(
              text = state.errorMessage!!,
              style = CharmeraTheme.type.body,
              color = colors.inkInverse,
            )
          }
        }
        !state.isPlaying -> {
          Box(
            modifier = Modifier
              .clip(CharmeraShapes.Full)
              .background(colors.surfaceTicker)
              .padding(CharmeraSpacing.Sm),
          ) {
            Icon(
              imageVector = Icons.Outlined.PlayCircleOutline,
              contentDescription = "Play AVI clip",
              tint = colors.brandYellow,
              modifier = Modifier.size(CharmeraSpacing.Xxl + CharmeraSpacing.Lg),
            )
          }
        }
      }

      // Top-left live AVI badge
      Box(
        modifier = Modifier
          .align(Alignment.TopStart)
          .padding(CharmeraSpacing.Md),
      ) {
        CharmeraStatusBadge(
          label = if (state.isPlaying) "PLAYING AVI" else "MJPEG AVI",
          tone = StatusBadgeTone.Video,
          showDot = true,
        )
      }
    }

    // Playback transport & scrubber bar
    if (state.index != null) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(CharmeraShapes.Panel)
          .background(colors.surfaceSpec)
          .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
          .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Sm),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
        ) {
          IconButton(onClick = { player.togglePlayPause() }) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
              contentDescription = if (state.isPlaying) "Pause" else "Play",
              tint = colors.inkPrimary,
            )
          }

          val duration = state.durationMs.coerceAtLeast(1L)
          val fraction = (state.currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
          Slider(
            value = fraction,
            onValueChange = { next -> player.seekTo((next * duration).toLong()) },
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
              thumbColor = colors.inkPrimary,
              activeTrackColor = colors.brandYellow,
              inactiveTrackColor = colors.borderHairline,
            ),
          )

          IconButton(onClick = { player.toggleMute() }) {
            Icon(
              imageVector = if (state.isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
              contentDescription = if (state.isMuted) "Unmute audio" else "Mute audio",
              tint = colors.inkPrimary,
            )
          }
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CharmeraSpacing.Sm),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = formatDurationMs(state.currentPositionMs),
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkPrimary,
          )
          Text(
            text = formatDurationMs(state.durationMs),
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkSecondary,
          )
        }
      }
    }

    // Kodak-styled AVI Spec Sheet
    CharmeraSpecCard(
      title = item.displayName,
      rows = buildAviSpecRows(
        item = item,
        index = state.index,
        formattedShotDate = formattedShotDate,
        formattedSize = formattedSize,
      ),
    )
  }
}

private fun buildAviSpecRows(
  item: CameraMediaItem,
  index: AviContainerIndex?,
  formattedShotDate: String,
  formattedSize: String,
): List<SpecRow> = buildList {
  add(SpecRow("Path", item.relativePath, monoValue = true))
  if (index != null) {
    val fpsStr = "%.1f fps".format(Locale.US, index.video.fps)
    add(SpecRow("Video", "${index.video.width} × ${index.video.height} · $fpsStr ${index.video.fourCc}", monoValue = true))
    val audioDesc = index.audio?.let { a ->
      val ch = if (a.channels == 1) "Mono" else "${a.channels}ch"
      "PCM ${a.bitsPerSample}-bit $ch · ${a.sampleRateHz} Hz"
    } ?: "No Audio Stream"
    add(SpecRow("Audio", audioDesc, monoValue = true))
    val timingMode = if (index.usedIdx1Timeline) "idx1 synced" else "movi scan"
    add(
      SpecRow(
        "Frames",
        "${index.videoFrames.size} logical / ${index.uniquePhysicalVideoFrames} physical ($timingMode)",
        monoValue = true,
      ),
    )
    if (index.ignoredContainerIcrd != null) {
      add(SpecRow("AVI ICRD", "${index.ignoredContainerIcrd} (Ignored bogus date)", monoValue = true))
    }
    if (index.muxerSignature != null) {
      add(SpecRow("Muxer", index.muxerSignature!!))
    }
  } else {
    add(SpecRow("Format", "MJPEG + PCM AVI"))
  }
  add(SpecRow("Shot Date", formattedShotDate, monoValue = true))
  add(SpecRow("Date Source", "FAT32 File Time"))
  add(SpecRow("Size", formattedSize, monoValue = true))
  add(SpecRow("Source", if (item.sourceKind == MediaSourceKind.DemoRoll) "Demo Roll" else "Camera Volume (Read-Only)"))
}

private fun formatDurationMs(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return "%02d:%02d".format(Locale.US, min, sec)
}
