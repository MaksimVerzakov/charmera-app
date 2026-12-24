package com.charmera.app.ui.blindbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.charmera.app.ui.components.gl.BlindBoxFrame
import com.charmera.app.ui.components.gl.BlindBoxScene
import com.charmera.app.ui.components.gl.BlindBoxTimeline
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private const val RAY_COUNT = 14

private fun DrawScope.sceneCenter(insets: BlindBoxInsets) =
  Offset(size.width / 2f, insets.top + (size.height - insets.top - insets.bottom) / 2f)

/**
 * Behind the box: light that grows while it shakes. When it bursts, the color of the camera's theme
 * washes over the dark stage, with rays turning behind the camera until it has come to rest.
 */
@Composable
internal fun BlindBoxLight(
  timeline: BlindBoxTimeline,
  openSeconds: () -> Float,
  glowColor: Color,
  rayColor: Color,
  canvasColor: Color,
  insets: BlindBoxInsets,
  isSecret: Boolean,
) {
  Canvas(Modifier.fillMaxSize()) {
    val open = openSeconds()
    if (open < 0f) return@Canvas
    val center = sceneCenter(insets)
    val sinceBurst = open - timeline.burst

    if (sinceBurst < 0f) {
      val glow = BlindBoxScene.glow(BlindBoxFrame(openSeconds = open, isSecret = isSecret))
      drawCircle(
        Brush.radialGradient(
          0f to glowColor.copy(alpha = 0.9f * glow),
          0.4f to glowColor.copy(alpha = 0.6f * glow),
          1f to glowColor.copy(alpha = 0f),
          center = center,
          radius = size.minDimension * (0.55f + 0.35f * glow),
        ),
        radius = size.minDimension * (0.55f + 0.35f * glow),
        center = center,
      )
      return@Canvas
    }

    val spread = 1f - (1f - (sinceBurst / 0.45f).coerceIn(0f, 1f)).pow(3)
    drawCircle(canvasColor, radius = hypot(size.width, size.height) * spread, center = center)

    val rays = 1f - ((sinceBurst - 1.2f) / 1.2f).coerceIn(0f, 1f)
    if (rays > 0f) drawRays(center, sinceBurst * 16f, rayColor, alpha = 0.34f * rays * spread)
  }
}

private fun DrawScope.drawRays(center: Offset, turnDeg: Float, color: Color, alpha: Float) {
  val reach = size.minDimension * 0.95f
  val half = PI / RAY_COUNT / 2
  val path = Path()
  repeat(RAY_COUNT) { i ->
    val angle = i * 2 * PI / RAY_COUNT
    path.moveTo(center.x, center.y)
    path.lineTo(center.x + (cos(angle - half) * reach).toFloat(), center.y + (sin(angle - half) * reach).toFloat())
    path.lineTo(center.x + (cos(angle + half) * reach).toFloat(), center.y + (sin(angle + half) * reach).toFloat())
    path.close()
  }
  rotate(turnDeg, center) {
    drawPath(path, Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center, reach))
  }
}

private class Confetti(
  val angle: Float,
  val speed: Float,
  val size: Float,
  val spin: Float,
  val flutter: Float,
  val color: Color,
)

/** In front of everything: one short flash as the lid flies off, then confetti in the camera's colors. */
@Composable
internal fun BlindBoxConfetti(
  timeline: BlindBoxTimeline,
  openSeconds: () -> Float,
  edition: BlindBoxEdition,
  insets: BlindBoxInsets,
) {
  val pieces = remember(edition) { confettiFor(edition) }
  Canvas(Modifier.fillMaxSize()) {
    val t = openSeconds() - timeline.burst
    if (t < 0f || openSeconds() >= timeline.end) return@Canvas
    val flash = if (t < 0.05f) t / 0.05f else (1f - (t - 0.05f) / 0.3f).coerceAtLeast(0f)
    if (flash > 0f) drawRect(CharmeraColors.InkInverse, alpha = 0.85f * flash)

    val center = sceneCenter(insets)
    val fade = 1f - ((t - 1.7f) / 0.8f).coerceIn(0f, 1f)
    if (fade <= 0f) return@Canvas
    // Shot out fast, slowed down by the air, then drifting to the floor
    val travelled = (1f - exp(-t * 3.4f)) / 3.4f
    val dropped = 0.5f * 260.dp.toPx() * t * t
    for (piece in pieces) {
      val reach = piece.speed * size.height * travelled
      val x = center.x + cos(piece.angle) * reach + sin(t * piece.flutter) * 6.dp.toPx()
      val y = center.y + sin(piece.angle) * reach + dropped
      val width = piece.size.dp.toPx()
      // Thin while its edge faces us
      val height = width * 0.62f * (0.15f + 0.85f * kotlin.math.abs(cos(t * piece.flutter)))
      rotate(piece.spin * t, Offset(x, y)) {
        drawRect(piece.color, Offset(x - width / 2f, y - height / 2f), Size(width, height), alpha = fade)
      }
    }
  }
}

private fun confettiFor(edition: BlindBoxEdition): List<Confetti> {
  val random = Random(edition.ordinal)
  // A secret camera gets every color there is, and twice as much of it
  val colors = if (edition.isSecret) {
    BlindBoxEdition.entries.map { it.accent }.distinct()
  } else {
    listOf(edition.accent, edition.accent, edition.headerBg, CharmeraColors.BrandYellow, CharmeraColors.BrandRed, edition.inkSecondary)
  }
  return List(if (edition.isSecret) 150 else 75) {
    // Mostly up and to the sides, like out of an open box
    val angle = -PI.toFloat() / 2f + (random.nextFloat() - 0.5f) * PI.toFloat() * 1.5f
    Confetti(
      angle = angle,
      speed = 0.45f + random.nextFloat() * 1.5f,
      size = 6f + random.nextFloat() * 7f,
      spin = (random.nextFloat() - 0.5f) * 900f,
      flutter = 5f + random.nextFloat() * 9f,
      color = colors.random(random),
    )
  }
}
