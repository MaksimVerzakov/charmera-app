package com.charmera.app.ui.components.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class EditionGlTextures(
  val front: Bitmap,
  val right: Bitmap?,
  val left: Bitmap?,
  val top: Bitmap?,
  val pcb: Bitmap?,
) {
  fun recycle() {
    front.recycle()
    right?.recycle()
    left?.recycle()
    top?.recycle()
    pcb?.recycle()
  }
}

internal data class EditionShellStyle(
  val bodyRgb: Triple<Float, Float, Float>,
  val bodyColorInt: Int,
  val roughness: Float,
  val isSecretClear: Boolean = false,
  /** How much of the studio the shell mirrors: 0 = painted plastic, 1 = chrome. */
  val reflection: Float = 0f,
  /** The Millennium build: silver lens ring, buttons and flash frame, and rounder edges. */
  val hasSilverTrim: Boolean = false,
)

/**
 * Generates crisp, trademark-safe Keychain / Camera 2D textures on Android [Canvas] for upload to
 * the native OpenGL ES 3.0 renderer. The 1987 artwork lives here,
 * the Millennium artwork in [MillenniumArt].
 */
internal object Charmera3dTextureFactory {

  private fun rgb(hex: Int): Triple<Float, Float, Float> = Triple(
    ((hex ushr 16) and 0xFF) / 255f,
    ((hex ushr 8) and 0xFF) / 255f,
    (hex and 0xFF) / 255f,
  )

  private fun argb(hex: Int, alpha: Int = 0xFF): Int = (alpha shl 24) or (hex and 0x00FFFFFF)

  fun shellStyle(edition: BlindBoxEdition): EditionShellStyle = when (edition) {
    BlindBoxEdition.FLING_1987 -> EditionShellStyle(rgb(0xFFB700), argb(0xFFB700), 0.26f)
    BlindBoxEdition.RED_WORDMARK -> EditionShellStyle(rgb(0xE30613), argb(0xE30613), 0.26f)
    BlindBoxEdition.BLACK_RAINBOW -> EditionShellStyle(rgb(0x1E2025), argb(0x1E2025), 0.30f)
    BlindBoxEdition.RETRO_BLUE -> EditionShellStyle(rgb(0x2558B8), argb(0x2558B8), 0.26f)
    BlindBoxEdition.CLASSIC_GRAY -> EditionShellStyle(rgb(0xC6CAD1), argb(0xC6CAD1), 0.34f)
    BlindBoxEdition.CREAM_GEOMETRIC -> EditionShellStyle(rgb(0xEAE8E0), argb(0xEAE8E0), 0.32f)
    BlindBoxEdition.SECRET_CLEAR -> EditionShellStyle(rgb(0xB6C6D8), argb(0xB6C6D8), 0.08f, isSecretClear = true)
    BlindBoxEdition.PLATINUM_STRIPE -> metallicShell(0xC8CACE)
    BlindBoxEdition.PINK_SUNSET -> metallicShell(0xDFB1CD)
    BlindBoxEdition.ORANGE_PIXEL -> metallicShell(0xE8652A)
    BlindBoxEdition.GREEN_RIBBED -> metallicShell(0x8CCB45)
    BlindBoxEdition.BLUE_DOTS -> metallicShell(0x1D5694)
    BlindBoxEdition.BLACK_GOLD -> metallicShell(0x2A2A2D)
    BlindBoxEdition.SECRET_MIRROR -> metallicShell(0xC4C8CE, roughness = 0.08f, reflection = 1f)
  }

  private fun metallicShell(hex: Int, roughness: Float = 0.34f, reflection: Float = 0.5f) = EditionShellStyle(
    bodyRgb = rgb(hex),
    bodyColorInt = argb(hex),
    roughness = roughness,
    reflection = reflection,
    hasSilverTrim = true,
  )

  fun createEditionTextures(edition: BlindBoxEdition): EditionGlTextures {
    val style = shellStyle(edition)
    return if (style.isSecretClear) {
      EditionGlTextures(
        front = createFrontBitmap(edition, style),
        right = null,
        left = null,
        top = null,
        pcb = createPcbBitmap(),
      )
    } else {
      EditionGlTextures(
        front = createFrontBitmap(edition, style),
        right = createSideBitmap(edition, style, isRightSide = true),
        left = createSideBitmap(edition, style, isRightSide = false),
        top = createTopBitmap(edition, style),
        pcb = null,
      )
    }
  }

  fun createShadowBitmap(): Bitmap {
    val w = 256
    val h = 128
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.save()
    canvas.translate(w * 0.5f, h * 0.5f)
    canvas.scale(w * 0.46f, h * 0.38f)
    paint.shader = RadialGradient(
      0f, 0f, 1f,
      intArrayOf(argb(0x1A1A1A, 0x3A), argb(0x1A1A1A, 0x16), argb(0x1A1A1A, 0x00)),
      floatArrayOf(0f, 0.55f, 1f),
      Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(0f, 0f, 1f, paint)
    canvas.restore()
    return bmp
  }

  private fun makeTextPaint(
    colorInt: Int,
    textSizePx: Float,
    bold: Boolean = true,
    italic: Boolean = false,
    mono: Boolean = false,
    letterSpacing: Float = 0.02f,
  ): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
    color = colorInt
    textSize = textSizePx
    this.letterSpacing = letterSpacing
    val family = if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF
    val style = when {
      bold && italic -> Typeface.BOLD_ITALIC
      bold -> Typeface.BOLD
      italic -> Typeface.ITALIC
      else -> Typeface.NORMAL
    }
    typeface = Typeface.create(family, style)
  }

  private fun drawHeaderWordmark(
    canvas: Canvas,
    x: Float,
    baselineY: Float,
    primaryColor: Int,
    secondaryColor: Int,
    sizePx: Float,
  ) {
    val p1 = makeTextPaint(primaryColor, sizePx, bold = true, letterSpacing = 0.01f)
    val p2 = makeTextPaint(secondaryColor, sizePx, bold = false, italic = true, letterSpacing = 0.02f)
    canvas.drawText("Keychain", x, baselineY, p1)
    val w1 = p1.measureText("Keychain")
    canvas.drawText("Camera", x + w1 + sizePx * 0.25f, baselineY, p2)
  }

  private fun createFrontBitmap(edition: BlindBoxEdition, style: EditionShellStyle): Bitmap {
    val w = 1024
    val h = 432
    val sx = w / 1160f
    val sy = h / 490f
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }

    canvas.save()
    canvas.scale(sx, sy)

    if (!style.isSecretClear) {
      fill.color = style.bodyColorInt
      canvas.drawRect(0f, 0f, 1160f, 490f, fill)
    }

    when (edition) {
      BlindBoxEdition.FLING_1987 -> {
        drawHeaderWordmark(canvas, 278f, 74f, argb(0xD91C22), argb(0x1A1A1A), 36f)
        canvas.drawText(
          "MINI DIGITAL CAMERA",
          280f,
          104f,
          makeTextPaint(argb(0x3A3320, 0xD2), 18f, bold = true, letterSpacing = 0.09f),
        )

        // Graphic panel sits cleanly below the optical viewfinder (vf bottom ~169px)
        // Two black-outlined dark/sunset regions separated by a seamless open yellow '<' chevron
        val panel = RectF(56f, 182f, 1104f, 448f)
        val bands = listOf(
          Triple(276f, 34f, 0x2A46A8),
          Triple(310f, 34f, 0x6C3378),
          Triple(344f, 34f, 0xE32E3C),
          Triple(378f, 34f, 0xED5D2B),
          Triple(412f, 38f, 0xF27920),
        )

        val leftPanel = Path().apply {
          moveTo(72f, 182f)
          lineTo(190f, 182f)
          lineTo(88f, 315f)
          lineTo(190f, 448f)
          lineTo(72f, 448f)
          quadTo(56f, 448f, 56f, 432f)
          lineTo(56f, 198f)
          quadTo(56f, 182f, 72f, 182f)
          close()
        }
        val rightPanel = Path().apply {
          moveTo(254f, 182f)
          lineTo(1088f, 182f)
          quadTo(1104f, 182f, 1104f, 198f)
          lineTo(1104f, 432f)
          quadTo(1104f, 448f, 1088f, 448f)
          lineTo(254f, 448f)
          lineTo(122f, 315f)
          close()
        }

        fun fillBandedRegion(region: Path) {
          canvas.save()
          canvas.clipPath(region)
          fill.color = argb(0x22242C)
          canvas.drawRect(panel, fill)
          for ((by, bh, hex) in bands) {
            fill.color = argb(hex)
            canvas.drawRect(panel.left, by, panel.right, by + bh, fill)
          }
          canvas.restore()
          stroke.color = argb(0x1A1A1A)
          stroke.strokeWidth = 5f
          canvas.drawPath(region, stroke)
        }

        fillBandedRegion(leftPanel)
        fillBandedRegion(rightPanel)

        canvas.drawText(
          "1987",
          768f,
          264f,
          makeTextPaint(argb(0xFFFFFF), 86f, bold = true, letterSpacing = -0.03f),
        )
      }

      BlindBoxEdition.RETRO_BLUE -> {
        fill.color = argb(0xFFFFFF)
        canvas.drawRect(0f, 184f, 1160f, 202f, fill)
        fill.color = argb(0x2BA3CE)
        canvas.drawRect(0f, 202f, 1160f, 424f, fill)
        fill.color = argb(0xFFFFFF)
        canvas.drawRect(0f, 424f, 1160f, 448f, fill)

        canvas.drawText("Camera", 52f, 258f, makeTextPaint(argb(0xFFE033), 50f, bold = true))
        canvas.drawText(
          "Keychain",
          52f,
          354f,
          makeTextPaint(argb(0x50BFE2, 0xEC), 72f, bold = true, letterSpacing = -0.02f),
        )
        stroke.color = argb(0x1B7FA6, 0xA6)
        stroke.strokeWidth = 3f
        canvas.drawRect(50f, 382f, 370f, 386f, stroke)

        canvas.drawText("1987", 840f, 372f, makeTextPaint(argb(0xFFE033), 80f, bold = true, letterSpacing = -0.02f))
        canvas.drawText(
          "MINI DIGITAL CAMERA",
          778f,
          408f,
          makeTextPaint(argb(0xFFFFFF, 0xEB), 18f, bold = true, letterSpacing = 0.05f),
        )
      }

      BlindBoxEdition.CLASSIC_GRAY -> {
        drawHeaderWordmark(canvas, 300f, 102f, argb(0xD91C22), argb(0x2B2E36), 40f)
        fill.color = argb(0x2A2D34)
        canvas.drawRect(0f, 220f, 1160f, 240f, fill)
        val ribbon = listOf(
          Triple(240f, 38f, 0x8A2B8F),
          Triple(278f, 38f, 0xE3226A),
          Triple(316f, 38f, 0xF26522),
          Triple(354f, 38f, 0xFFB700),
        )
        for ((ry, rh, hex) in ribbon) {
          fill.color = argb(hex)
          canvas.drawRect(0f, ry, 1160f, ry + rh, fill)
        }
        fill.color = argb(0x2A2D34)
        canvas.drawRect(0f, 392f, 1160f, 414f, fill)
      }

      BlindBoxEdition.CREAM_GEOMETRIC -> {
        drawHeaderWordmark(canvas, 286f, 82f, argb(0xD91C22), argb(0x24262C), 36f)

        val bx = 44f
        val by = 114f
        val bw = 352f
        val bh = 328f

        fill.color = argb(0xE3242B)
        canvas.drawRect(bx, by, bx + 172f, by + 196f, fill)

        // 12-point white starburst
        val scx = bx + 86f
        val scy = by + 110f
        val star = Path()
        for (i in 0 until 24) {
          val a = i * PI / 12.0
          val rad = if (i % 2 == 0) 62f else 24f
          val px = scx + cos(a).toFloat() * rad
          val py = scy + sin(a).toFloat() * rad
          if (i == 0) star.moveTo(px, py) else star.lineTo(px, py)
        }
        star.close()
        fill.color = argb(0xFFFFFF)
        canvas.drawPath(star, fill)
        fill.color = argb(0xE3242B)
        canvas.drawCircle(scx, scy, 16f, fill)

        fill.color = argb(0x1E52A8)
        canvas.drawRect(bx + 172f, by, bx + bw, by + 196f, fill)
        fill.color = argb(0xF7C61E)
        canvas.drawRect(bx, by + 196f, bx + bw, by + bh, fill)

        stroke.color = argb(0x1E2025)
        stroke.strokeWidth = 4f
        canvas.drawRect(bx, by, bx + bw, by + bh, stroke)
        canvas.drawLine(bx + 172f, by, bx + 172f, by + 196f, stroke)
        canvas.drawLine(bx, by + 196f, bx + bw, by + 196f, stroke)

        val tri = Path().apply {
          moveTo(428f, 204f)
          lineTo(492f, 214f)
          lineTo(468f, 152f)
          close()
        }
        fill.color = argb(0xF7C61E)
        canvas.drawPath(tri, fill)
        canvas.drawPath(tri, stroke)

        val trap = Path().apply {
          moveTo(785f, 42f)
          lineTo(1112f, 42f)
          lineTo(1112f, 224f)
          lineTo(760f, 190f)
          close()
        }
        fill.color = argb(0xF7C61E)
        canvas.drawPath(trap, fill)
        canvas.drawPath(trap, stroke)

        fill.color = argb(0x1E52A8)
        canvas.drawCircle(768f, 366f, 78f, fill)
        canvas.drawCircle(768f, 366f, 78f, stroke)

        fill.color = argb(0xF7C61E)
        canvas.drawCircle(820f, 246f, 32f, fill)
        canvas.drawCircle(820f, 246f, 32f, stroke)

        fill.color = argb(0xE3242B)
        canvas.drawCircle(974f, 346f, 108f, fill)
        canvas.drawCircle(974f, 346f, 108f, stroke)

        fill.color = argb(0xFFFFFF)
        canvas.drawRoundRect(RectF(932f, 304f, 1016f, 388f), 16f, 16f, fill)
        fill.color = argb(0xE3242B)
        canvas.drawCircle(974f, 346f, 22f, fill)
      }

      BlindBoxEdition.RED_WORDMARK -> {
        drawHeaderWordmark(canvas, 300f, 88f, argb(0xFFFFFF), argb(0xFFFFFF), 38f)
        fill.color = argb(0xFFFFFF)
        for (i in 0 until 8) {
          canvas.drawRect(56f, 176f + i * 32f, 174f, 192f + i * 32f, fill)
        }
        canvas.drawText(
          "Keychain",
          194f,
          362f,
          makeTextPaint(argb(0xFFFFFF), 196f, bold = true, letterSpacing = -0.05f),
        )
      }

      BlindBoxEdition.BLACK_RAINBOW -> {
        fill.color = argb(0x181A20)
        canvas.drawRect(0f, 0f, 1160f, 490f, fill)

        val prismPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          shader = LinearGradient(
            340f, 160f, 1080f, 470f,
            intArrayOf(
              argb(0x181A20, 0x00),
              argb(0xD92652, 0xE0),
              argb(0xF26C22, 0xEB),
              argb(0xFFD11A, 0xF5),
              argb(0x2BC46C, 0xEB),
              argb(0x23A9E8, 0xF0),
              argb(0x2358C8, 0xF2),
              argb(0x1A357A, 0xEB),
            ),
            floatArrayOf(0f, 0.24f, 0.36f, 0.48f, 0.60f, 0.72f, 0.86f, 1f),
            Shader.TileMode.CLAMP,
          )
        }
        canvas.drawRect(0f, 0f, 1160f, 490f, prismPaint)

        // Glowing planet orb
        val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          shader = RadialGradient(
            392f, 242f, 150f,
            intArrayOf(argb(0xF5EBF0), argb(0xD69BB2), argb(0x7B5D72), argb(0x2C2434)),
            floatArrayOf(0f, 0.38f, 0.74f, 1f),
            Shader.TileMode.CLAMP,
          )
        }
        canvas.drawCircle(446f, 296f, 128f, orbPaint)

        fun drawSparkle(cx: Float, cy: Float, r: Float) {
          val p = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r * 0.16f, cy - r * 0.16f)
            lineTo(cx + r, cy)
            lineTo(cx + r * 0.16f, cy + r * 0.16f)
            lineTo(cx, cy + r)
            lineTo(cx - r * 0.16f, cy + r * 0.16f)
            lineTo(cx - r, cy)
            lineTo(cx - r * 0.16f, cy - r * 0.16f)
            close()
          }
          fill.color = argb(0xFFFFFF, 0xEC)
          canvas.drawPath(p, fill)
        }
        drawSparkle(454f, 320f, 42f)
        drawSparkle(604f, 168f, 28f)

        fill.color = argb(0xFFFFFF, 0xB8)
        val stars = listOf(
          Triple(92f, 198f, 2.2f), Triple(144f, 274f, 1.8f), Triple(218f, 224f, 2.5f),
          Triple(254f, 344f, 2.2f), Triple(132f, 392f, 1.8f), Triple(84f, 316f, 1.8f),
          Triple(288f, 174f, 2.2f), Triple(202f, 418f, 2.2f), Triple(312f, 434f, 1.8f),
        )
        for ((px, py, pr) in stars) {
          canvas.drawCircle(px, py, pr, fill)
        }

        drawHeaderWordmark(canvas, 288f, 88f, argb(0xE3242B), argb(0xFFFFFF), 36f)
      }

      BlindBoxEdition.SECRET_CLEAR -> {
        // Horizontal translucent molded polycarbonate ribs along bottom front
        for (i in 0 until 6) {
          val ry = 358f + i * 18f
          fill.color = argb(0xFFFFFF, 0x48)
          canvas.drawRect(24f, ry, 1136f, ry + 4f, fill)
          fill.color = argb(0x6B7D92, 0x38)
          canvas.drawRect(24f, ry + 4f, 1136f, ry + 7f, fill)
        }
        stroke.color = argb(0x7D8FA6, 0x58)
        stroke.strokeWidth = 5f
        canvas.drawRoundRect(RectF(16f, 16f, 1144f, 474f), 18f, 18f, stroke)
        drawHeaderWordmark(canvas, 294f, 92f, argb(0xD91C22), argb(0x2F3946), 38f)
      }

      BlindBoxEdition.PLATINUM_STRIPE,
      BlindBoxEdition.PINK_SUNSET,
      BlindBoxEdition.ORANGE_PIXEL,
      BlindBoxEdition.GREEN_RIBBED,
      BlindBoxEdition.BLUE_DOTS,
      BlindBoxEdition.BLACK_GOLD,
      BlindBoxEdition.SECRET_MIRROR,
      -> MillenniumArt.drawFront(canvas, edition)
    }

    canvas.restore()
    return bmp
  }

  private fun createSideBitmap(edition: BlindBoxEdition, style: EditionShellStyle, isRightSide: Boolean): Bitmap {
    val w = 320
    val h = 392
    val sx = w / 400f
    val sy = h / 490f
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }

    canvas.save()
    canvas.scale(sx, sy)
    fill.color = style.bodyColorInt
    canvas.drawRect(0f, 0f, 400f, 490f, fill)

    when (edition) {
      BlindBoxEdition.FLING_1987 -> {
        val rect = RectF(34f, 182f, 366f, 448f)
        fill.color = argb(0x1E2028)
        canvas.drawRect(rect, fill)
        val bands = listOf(
          Triple(278f, 34f, 0x2A3E98),
          Triple(312f, 34f, 0x6E2E8C),
          Triple(346f, 34f, 0xC9243F),
          Triple(380f, 34f, 0xE85A24),
          Triple(414f, 34f, 0xF79E1B),
        )
        for ((by, bh, hex) in bands) {
          fill.color = argb(hex)
          canvas.drawRect(rect.left, by, rect.right, by + bh, fill)
        }
        stroke.color = argb(0x1A1A1A)
        stroke.strokeWidth = 5f
        canvas.drawRect(rect, stroke)
      }

      BlindBoxEdition.RETRO_BLUE -> {
        fill.color = argb(0xFFFFFF)
        canvas.drawRect(0f, 184f, 400f, 202f, fill)
        fill.color = argb(0x2BA3CE)
        canvas.drawRect(0f, 202f, 400f, 424f, fill)
        fill.color = argb(0xFFFFFF)
        canvas.drawRect(0f, 424f, 400f, 448f, fill)
      }

      BlindBoxEdition.CLASSIC_GRAY -> {
        fill.color = argb(0x2A2D34)
        canvas.drawRect(0f, 220f, 400f, 240f, fill)
        val ribbon = listOf(
          Triple(240f, 38f, 0x8A2B8F),
          Triple(278f, 38f, 0xE3226A),
          Triple(316f, 38f, 0xF26522),
          Triple(354f, 38f, 0xFFB700),
        )
        for ((ry, rh, hex) in ribbon) {
          fill.color = argb(hex)
          canvas.drawRect(0f, ry, 400f, ry + rh, fill)
        }
        fill.color = argb(0x2A2D34)
        canvas.drawRect(0f, 392f, 400f, 414f, fill)
      }

      BlindBoxEdition.CREAM_GEOMETRIC -> {
        val badge = RectF(56f, 78f, 344f, 318f)
        fill.color = argb(0xF7C61E)
        canvas.drawRect(badge, fill)
        fill.color = argb(0xE3242B)
        canvas.drawRect(badge.left, badge.top, badge.left + badge.width() * 0.45f, badge.bottom, fill)
        fill.color = argb(0xFFFFFF)
        canvas.drawRoundRect(
          RectF(badge.centerX() - 56f, badge.centerY() - 58f, badge.centerX() + 56f, badge.centerY() + 58f),
          18f, 18f, fill,
        )
        fill.color = argb(0x1E52A8)
        canvas.drawCircle(badge.centerX(), badge.centerY(), 28f, fill)
        stroke.color = argb(0x1E2025)
        stroke.strokeWidth = 5f
        canvas.drawRect(badge, stroke)
      }

      BlindBoxEdition.RED_WORDMARK -> {
        if (isRightSide) {
          fill.color = argb(0xFFFFFF)
          for (i in 0 until 7) {
            canvas.drawRect(84f, 118f + i * 28f, 316f, 132f + i * 28f, fill)
          }
          canvas.drawText("1987", 112f, 388f, makeTextPaint(argb(0xFFFFFF), 64f, bold = true))
        } else {
          fill.color = argb(0xFFFFFF, 0xE6)
          canvas.drawRect(0f, 386f, 400f, 398f, fill)
        }
      }

      BlindBoxEdition.BLACK_RAINBOW,
      BlindBoxEdition.SECRET_CLEAR,
      -> Unit

      BlindBoxEdition.PLATINUM_STRIPE,
      BlindBoxEdition.PINK_SUNSET,
      BlindBoxEdition.ORANGE_PIXEL,
      BlindBoxEdition.GREEN_RIBBED,
      BlindBoxEdition.BLUE_DOTS,
      BlindBoxEdition.BLACK_GOLD,
      BlindBoxEdition.SECRET_MIRROR,
      -> MillenniumArt.drawSide(canvas, edition)
    }

    canvas.restore()
    return bmp
  }

  private fun createTopBitmap(edition: BlindBoxEdition, style: EditionShellStyle): Bitmap {
    val w = 768
    val h = 264
    val sx = w / 1160f
    val sy = h / 400f
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }

    canvas.save()
    canvas.scale(sx, sy)
    fill.color = style.bodyColorInt
    canvas.drawRect(0f, 0f, 1160f, 400f, fill)

    if (edition.series == CharmeraSeries.MILLENNIUM) {
      MillenniumArt.drawTop(canvas, edition)
      canvas.restore()
      return bmp
    }

    val isDark = edition == BlindBoxEdition.BLACK_RAINBOW ||
      edition == BlindBoxEdition.RETRO_BLUE ||
      edition == BlindBoxEdition.RED_WORDMARK
    val inkHex = if (isDark) 0xFFFFFF else 0x1A1A1A
    fill.color = argb(inkHex, 0x1A)
    canvas.drawRect(0f, 112f, 1160f, 117f, fill)

    canvas.drawText(
      "35MM · f/2.4",
      780f,
      192f,
      makeTextPaint(argb(inkHex, 0x85), 24f, bold = true, mono = true, letterSpacing = 0.08f),
    )
    canvas.restore()
    return bmp
  }

  private fun createPcbBitmap(): Bitmap {
    val w = 512
    val h = 256
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }

    fill.color = argb(0x1F7A4C)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)

    stroke.color = argb(0x42A872, 0xD8)
    stroke.strokeWidth = 3f
    var y = 24
    while (y < h - 20) {
      val path = Path().apply {
        moveTo(18f, y.toFloat())
        lineTo((130 + (y % 56)).toFloat(), y.toFloat())
        lineTo((158 + (y % 56)).toFloat(), (y + 12).toFloat())
        lineTo((w - 22).toFloat(), (y + 12).toFloat())
      }
      canvas.drawPath(path, stroke)
      y += 16
    }

    val pads = listOf(
      Triple(44f, 52f, 6f), Triple(44f, 84f, 6f), Triple(44f, 116f, 6f), Triple(44f, 194f, 7f),
      Triple(118f, 60f, 5f), Triple(144f, 60f, 5f), Triple(170f, 60f, 5f),
      Triple(346f, 52f, 6f), Triple(376f, 52f, 6f), Triple(406f, 52f, 6f), Triple(436f, 52f, 6f),
      Triple(360f, 198f, 7f), Triple(398f, 198f, 7f), Triple(436f, 198f, 7f),
    )
    for ((px, py, r) in pads) {
      fill.color = argb(0xE8C458)
      canvas.drawCircle(px, py, r, fill)
      fill.color = argb(0x155936)
      canvas.drawCircle(px, py, r * 0.42f, fill)
    }

    stroke.color = argb(0xFFFFFF, 0x8C)
    stroke.strokeWidth = 2f
    canvas.drawRect(10f, 10f, (w - 10).toFloat(), (h - 10).toFloat(), stroke)
    return bmp
  }
}
