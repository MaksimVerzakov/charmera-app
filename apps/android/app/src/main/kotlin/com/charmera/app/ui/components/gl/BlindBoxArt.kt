package com.charmera.app.ui.components.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import com.charmera.app.ui.theme.CharmeraSeries
import kotlin.random.Random

/**
 * Printed artwork of the two blind boxes, inspired by the real packaging but with neutral lettering
 * and no Kodak names or logos.
 */
internal object BlindBoxArt {
  private const val PX_PER_UNIT = 200f

  private const val INK = 0x17181C
  private const val WHITE = 0xFFFFFF
  private const val YELLOW = 0xFFB700
  private const val RED = 0xE30613
  private const val CREAM = 0xFBF3DF
  private const val NIGHT = 0x0B1035

  private val RAINBOW = intArrayOf(0xE30613, 0xF36F21, 0xFFB700, 0x2F9E57, 0x2558B8)
  private val CHROME = intArrayOf(0xF6D8FF, 0x8FE9FF, 0xFFF3B8, 0xFF9AD5)

  /** Color of the unprinted cardboard inside the box. */
  val CardRgb = Triple(1f, 0.80f, 0.36f)

  fun draw(series: CharmeraSeries, texture: BlindBoxTexture): Bitmap {
    val width = if (texture == BlindBoxTexture.SIDE || texture == BlindBoxTexture.LID_SIDE) BlindBoxScene.BOX_D else BlindBoxScene.BOX_W
    val height = when (texture) {
      BlindBoxTexture.LID_FRONT, BlindBoxTexture.LID_SIDE -> BlindBoxScene.LID_H
      BlindBoxTexture.LID_TOP -> BlindBoxScene.BOX_D
      else -> BlindBoxScene.BASE_H
    }
    val bitmap = Bitmap.createBitmap((width * PX_PER_UNIT).toInt(), (height * PX_PER_UNIT).toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val w = bitmap.width.toFloat()
    val h = bitmap.height.toFloat()
    when (texture) {
      BlindBoxTexture.LID_FRONT, BlindBoxTexture.LID_TOP -> drawLid(canvas, w, h)
      BlindBoxTexture.LID_SIDE -> canvas.drawColor(argb(YELLOW))
      else -> when (series) {
        CharmeraSeries.FLING_1987 -> draw1987(canvas, w, h, isFront = texture == BlindBoxTexture.FRONT)
        CharmeraSeries.MILLENNIUM -> drawMillennium(canvas, w, h, isFront = texture == BlindBoxTexture.FRONT)
      }
    }
    return bitmap
  }

  private fun drawLid(canvas: Canvas, w: Float, h: Float) {
    canvas.drawColor(argb(YELLOW))
    val name = text(RED, 76f, spacing = -0.02f)
    val script = text(INK, 86f).apply { typeface = Typeface.create("cursive", Typeface.NORMAL) }
    val total = name.measureText("Keychain") + 18f + script.measureText("Camera")
    val left = (w - total) / 2f
    canvas.drawText("Keychain", left, h * 0.62f, name)
    canvas.drawText("Camera", left + name.measureText("Keychain") + 18f, h * 0.62f, script)
  }

  private fun draw1987(canvas: Canvas, w: Float, h: Float, isFront: Boolean) {
    canvas.drawColor(argb(CREAM))
    // Five stripes run around the box: up across the front and back, down again across the sides
    val band = 34f
    val low = h * 0.78f
    val high = h * 0.40f
    val start = if (isFront) low else high
    val end = if (isFront) high else low
    RAINBOW.forEachIndexed { i, hex ->
      val path = Path().apply {
        moveTo(0f, start + i * band)
        lineTo(w * 0.22f, start + i * band)
        lineTo(w * 0.78f, end + i * band)
        lineTo(w, end + i * band)
      }
      canvas.drawPath(path, stroke(hex, band + 1f))
    }
    if (!isFront) return
    canvas.drawText("1987", w / 2f, 176f, text(INK, 178f, spacing = -0.05f, centered = true))
    drawMysteryCamera(canvas, w / 2f, h * 0.60f, body = INK, mark = YELLOW)
  }

  private fun drawMillennium(canvas: Canvas, w: Float, h: Float, isFront: Boolean) {
    val horizon = h * 0.66f
    canvas.drawRect(0f, 0f, w, h, Paint().apply {
      shader = LinearGradient(
        0f, 0f, 0f, h,
        intArrayOf(argb(0x070A22), argb(NIGHT), argb(0x3B3FB5), argb(0x0A0D2A)),
        floatArrayOf(0f, 0.30f, 0.655f, 0.67f),
        Shader.TileMode.CLAMP,
      )
    })
    val random = Random(2000)
    repeat(70) {
      canvas.drawCircle(random.nextFloat() * w, random.nextFloat() * horizon, 0.8f + random.nextFloat() * 2.2f, fill(WHITE, 90 + random.nextInt(160)))
    }
    if (isFront) {
      drawHalo(canvas, w / 2f, horizon - 30f, 330f)
    }
    // Neon floor
    canvas.save()
    canvas.clipRect(0f, horizon, w, h)
    val line = stroke(0x4FE3FF, 3f, alpha = 170)
    for (i in -9..9) canvas.drawLine(w / 2f + i * 34f, horizon, w / 2f + i * 190f, h, line)
    var y = horizon
    var step = 8f
    while (y < h) {
      canvas.drawLine(0f, y, w, y, line)
      y += step
      step *= 1.55f
    }
    canvas.restore()
    if (!isFront) return

    val title = Paint().apply {
      shader = LinearGradient(w * 0.1f, 0f, w * 0.9f, 0f, CHROME.map { argb(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
    }
    val columns = MillenniumArt.pixelTextColumns("MILLENNIUM")
    val cell = w * 0.86f / columns
    MillenniumArt.drawPixelTitle(canvas, "MILLENNIUM", w * 0.07f, 78f, cell, cell * 2.1f, title)
    drawSparkle(canvas, w * 0.90f, 62f, 40f)
    drawSparkle(canvas, w * 0.10f, 236f, 26f)
    drawMysteryCamera(canvas, w / 2f, h * 0.58f, body = 0x05060F, mark = 0x8FE9FF, rim = 0x8FE9FF)
  }

  /** The camera inside is a surprise, so the box only shows its outline. */
  private fun drawMysteryCamera(canvas: Canvas, cx: Float, cy: Float, body: Int, mark: Int, rim: Int? = null) {
    val halfW = 250f
    val halfH = 106f
    canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, 22f, 22f, fill(body))
    rim?.let { canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, 22f, 22f, stroke(it, 5f)) }
    canvas.drawText("?", cx, cy + 66f, text(mark, 188f, centered = true))
  }

  private fun drawHalo(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
    canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(cx, cy, radius, intArrayOf(argb(0x8FE9FF, 200), argb(0x8F6BFF, 90), argb(0x8F6BFF, 0)), null, Shader.TileMode.CLAMP)
    })
  }

  private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, size: Float) {
    val path = Path().apply {
      moveTo(cx, cy - size)
      quadTo(cx, cy, cx + size, cy)
      quadTo(cx, cy, cx, cy + size)
      quadTo(cx, cy, cx - size, cy)
      quadTo(cx, cy, cx, cy - size)
    }
    canvas.drawPath(path, fill(WHITE))
  }

  private fun argb(hex: Int, alpha: Int = 0xFF): Int = (alpha shl 24) or (hex and 0x00FFFFFF)

  private fun fill(hex: Int, alpha: Int = 0xFF) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb(hex, alpha) }

  private fun stroke(hex: Int, width: Float, alpha: Int = 0xFF) = fill(hex, alpha).apply {
    style = Paint.Style.STROKE
    strokeWidth = width
  }

  private fun text(hex: Int, size: Float, spacing: Float = 0f, centered: Boolean = false) =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
      color = argb(hex)
      textSize = size
      letterSpacing = spacing
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
      if (centered) textAlign = Paint.Align.CENTER
    }
}
