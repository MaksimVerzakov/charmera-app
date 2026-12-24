package com.charmera.app.ui.components.gl

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.charmera.app.ui.theme.BlindBoxEdition

/**
 * Printed artwork of the Millennium designs. It keeps the layout and colors of the real cameras
 * and swaps every Kodak name and logo for neutral lettering.
 *
 * Front art is drawn on a 1160 x 490 canvas (lens center at 596, 289), side art on 400 x 490 and
 * top art on 1160 x 400. The caller has already filled the canvas with the shell color.
 */
internal object MillenniumArt {
  private const val FRONT_WIDTH = 1160f
  private const val SIDE_WIDTH = 400f

  private const val INK = 0x17181C
  private const val WHITE = 0xFFFFFF
  private const val RED = 0xD9222A
  private const val STRIPE_GOLD = 0xF2B632
  private const val FOIL_GOLD = 0xCBA845
  private const val PIXEL_YELLOW = 0xFFE23A

  private class Band(val top: Float, val height: Float, val hex: Int)

  private val PLATINUM_BANDS = listOf(
    Band(186f, 9f, 0xD9222A),
    Band(195f, 62f, 0x26307E),
    Band(261f, 46f, 0x36449A),
    Band(311f, 42f, 0x5363B2),
    Band(357f, 34f, 0x8390CB),
    Band(395f, 28f, 0xB0B9DD),
  )

  private val DOT_COLORS = intArrayOf(0xFFD83A, 0x35E0E0, 0xFF4FAE)

  private val GLYPHS_LARGE = mapOf(
    'C' to listOf(".####.#", "##..###", "##...##", "##.....", "##.....", "##.....", "##...##", "##..###", ".####.#"),
    'A' to listOf("..###..", "..###..", ".##.##.", ".##.##.", ".##.##.", ".#####.", "##...##", "##...##", "###.###"),
    'M' to listOf("##...##", "###.###", "#######", "#######", "##.#.##", "##.#.##", "##...##", "##...##", "###.###"),
    'E' to listOf("#######", ".##..##", ".##...#", ".##.#..", ".####..", ".##.#..", ".##...#", ".##..##", "#######"),
    'R' to listOf("######.", ".##..##", ".##..##", ".##..##", ".#####.", ".##.##.", ".##..##", ".##..##", "###..##"),
  )

  private val GLYPHS_SMALL = mapOf(
    'M' to listOf("#...#", "##.##", "#.#.#", "#...#", "#...#"),
    'I' to listOf("#", "#", "#", "#", "#"),
    'L' to listOf("#..", "#..", "#..", "#..", "###"),
    'E' to listOf("###", "#..", "##.", "#..", "###"),
    'N' to listOf("#...#", "##..#", "#.#.#", "#..##", "#...#"),
    'U' to listOf("#..#", "#..#", "#..#", "#..#", "####"),
  )

  private fun argb(hex: Int, alpha: Int = 0xFF): Int = (alpha shl 24) or (hex and 0x00FFFFFF)

  private fun fill(hex: Int, alpha: Int = 0xFF) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = argb(hex, alpha)
  }

  private fun stroke(hex: Int, width: Float, alpha: Int = 0xFF) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = width
    color = argb(hex, alpha)
  }

  private fun sans(hex: Int, size: Float, bold: Boolean = true, spacing: Float = 0.02f) =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
      color = argb(hex)
      textSize = size
      letterSpacing = spacing
      typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

  private fun script(hex: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
    color = argb(hex)
    textSize = size
    typeface = Typeface.create("cursive", Typeface.NORMAL)
  }

  private fun drawWordmark(canvas: Canvas, x: Float, baseline: Float, size: Float, nameHex: Int, scriptHex: Int) {
    val name = sans(nameHex, size, spacing = -0.02f)
    canvas.drawText("Keychain", x, baseline, name)
    canvas.drawText("Camera", x + name.measureText("Keychain") + size * 0.24f, baseline, script(scriptHex, size * 1.12f))
  }

  /** Draws [text] from square-cornered cells and returns the x where the next letter would start. */
  private fun drawPixelText(
    canvas: Canvas,
    text: String,
    glyphs: Map<Char, List<String>>,
    x: Float,
    y: Float,
    cellWidth: Float,
    cellHeight: Float,
    paint: Paint,
  ): Float {
    var left = x
    for (char in text) {
      val rows = glyphs.getValue(char)
      rows.forEachIndexed { row, cells ->
        cells.forEachIndexed { column, cell ->
          if (cell == '#') {
            val cx = left + column * cellWidth
            val cy = y + row * cellHeight
            canvas.drawRect(cx, cy, cx + cellWidth + 0.5f, cy + cellHeight + 0.5f, paint)
          }
        }
      }
      left += (rows.first().length + 1) * cellWidth
    }
    return left
  }

  /** Width of [text] in cells of the small pixel lettering, for [drawPixelTitle]. */
  fun pixelTextColumns(text: String): Int = text.sumOf { GLYPHS_SMALL.getValue(it).first().length + 1 } - 1

  /** The small pixel lettering, also printed on the Millennium blind box. */
  fun drawPixelTitle(canvas: Canvas, text: String, x: Float, y: Float, cellWidth: Float, cellHeight: Float, paint: Paint) {
    drawPixelText(canvas, text, GLYPHS_SMALL, x, y, cellWidth, cellHeight, paint)
  }

  fun drawFront(canvas: Canvas, edition: BlindBoxEdition) {
    when (edition) {
      BlindBoxEdition.PLATINUM_STRIPE -> drawPlatinumFront(canvas)
      BlindBoxEdition.PINK_SUNSET -> drawPinkFront(canvas)
      BlindBoxEdition.ORANGE_PIXEL -> drawOrangeFront(canvas)
      BlindBoxEdition.GREEN_RIBBED -> drawGreenFront(canvas)
      BlindBoxEdition.BLUE_DOTS -> drawBlueFront(canvas)
      BlindBoxEdition.BLACK_GOLD -> drawGoldFront(canvas)
      BlindBoxEdition.SECRET_MIRROR -> drawMirrorFront(canvas)
      else -> error("$edition is not a Millennium design")
    }
  }

  fun drawSide(canvas: Canvas, edition: BlindBoxEdition) {
    when (edition) {
      BlindBoxEdition.PLATINUM_STRIPE -> drawPlatinumBands(canvas, SIDE_WIDTH)
      BlindBoxEdition.PINK_SUNSET -> drawSunsetStripes(canvas, 0f, SIDE_WIDTH)
      BlindBoxEdition.ORANGE_PIXEL -> drawScanLines(canvas, SIDE_WIDTH)
      BlindBoxEdition.GREEN_RIBBED -> drawRibs(canvas, SIDE_WIDTH)
      BlindBoxEdition.BLUE_DOTS -> drawDots(canvas, 40f, 360f) { _, _ -> true }
      else -> Unit
    }
  }

  /** The real cameras print the top the other way up, so that it reads from behind the camera. */
  fun drawTop(canvas: Canvas, edition: BlindBoxEdition) {
    val ink = if (edition == BlindBoxEdition.BLUE_DOTS || edition == BlindBoxEdition.BLACK_GOLD) WHITE else INK
    val hasRedName = edition == BlindBoxEdition.PLATINUM_STRIPE ||
      edition == BlindBoxEdition.BLACK_GOLD ||
      edition == BlindBoxEdition.SECRET_MIRROR
    canvas.save()
    canvas.rotate(180f, 890f, 190f)
    canvas.drawText("Keychain", 760f, 178f, sans(if (hasRedName) RED else ink, 46f, spacing = -0.02f))
    canvas.drawText("DIGITAL CAMERA", 760f, 216f, sans(ink, 24f, bold = false, spacing = 0.04f))
    canvas.restore()
  }

  private fun drawPlatinumBands(canvas: Canvas, width: Float) {
    for (band in PLATINUM_BANDS) {
      canvas.drawRect(0f, band.top, width, band.top + band.height, fill(band.hex))
    }
  }

  private fun drawPlatinumFront(canvas: Canvas) {
    drawPlatinumBands(canvas, FRONT_WIDTH)
    drawWordmark(canvas, 276f, 118f, 62f, RED, INK)
    canvas.drawText("MILLENNIUM", 40f, 245f, sans(STRIPE_GOLD, 50f, spacing = 0.03f))
    canvas.drawText("KEYCHAIN DIGITAL CAMERA", 40f, 296f, sans(STRIPE_GOLD, 29f, bold = false, spacing = 0.03f))
    canvas.drawText("2000", 850f, 248f, sans(STRIPE_GOLD, 58f, spacing = 0.03f))
    val check = fill(STRIPE_GOLD)
    for (row in 0 until 4) {
      for (column in 0 until 4) {
        if ((row + column) % 2 == 0) {
          val x = 1056f + column * 20f
          val y = 197f + row * 15f
          canvas.drawRect(x, y, x + 20f, y + 15f, check)
        }
      }
    }
  }

  /** Sunset colors that thin out line by line until the stripes sink into black. */
  private fun drawSunsetStripes(canvas: Canvas, left: Float, right: Float) {
    val top = 184f
    val rowHeight = 21f
    val rows = 13
    canvas.drawRect(left, top, right, top + rows * rowHeight, fill(0x161319))
    val colors = intArrayOf(
      0xF0654C, 0xEE604F, 0xEB5B55, 0xE8565F, 0xE4516D, 0xDF4D7D, 0xD94A8D,
      0xCB4F9B, 0xB658A5, 0xA062AB, 0x8E6BB0, 0x8073B4, 0x767AB8,
    )
    for (row in 0 until rows) {
      val stripe = rowHeight * (0.88f - 0.056f * row)
      val y = top + row * rowHeight
      canvas.drawRect(left, y, right, y + stripe, fill(colors[row]))
    }
  }

  private fun drawPinkFront(canvas: Canvas) {
    drawSunsetStripes(canvas, 28f, FRONT_WIDTH - 28f)
    drawWordmark(canvas, 292f, 122f, 62f, INK, INK)
    val rule = fill(INK)
    canvas.drawRect(64f, 128f, 252f, 132f, rule)
    canvas.drawRect(64f, 168f, 252f, 172f, rule)
    val label = sans(INK, 30f, spacing = 0f)
    label.textScaleX = 188f / label.measureText("MILLENNIUM")
    canvas.drawText("MILLENNIUM", 64f, 161f, label)
  }

  private fun drawScanLines(canvas: Canvas, width: Float) {
    val line = fill(0x9E3A10, 0x4C)
    var y = 176f
    while (y < 456f) {
      canvas.drawRect(0f, y, width, y + 4f, line)
      y += 12f
    }
  }

  private fun drawOrangeFront(canvas: Canvas) {
    drawScanLines(canvas, FRONT_WIDTH)
    drawPixelText(canvas, "CAMERA", GLYPHS_LARGE, 46f, 184f, 22.7f, 29f, fill(PIXEL_YELLOW))
    drawWordmark(canvas, 292f, 122f, 62f, INK, INK)
  }

  private fun drawRibs(canvas: Canvas, width: Float) {
    canvas.drawRect(0f, 176f, width, 456f, fill(0xE4F5B4, 0x3A))
    val rib = fill(0x3F7A14, 0x5C)
    var x = 4f
    while (x < width) {
      canvas.drawRect(x, 176f, x + 4f, 456f, rib)
      x += 12f
    }
  }

  private fun drawGreenFront(canvas: Canvas) {
    drawRibs(canvas, FRONT_WIDTH)
    drawWordmark(canvas, 292f, 122f, 62f, INK, INK)

    val badge = RectF(74f, 312f, 182f, 420f)
    canvas.drawRoundRect(badge, 16f, 16f, fill(0x8CCB45))
    canvas.drawRoundRect(badge, 16f, 16f, stroke(INK, 5f))
    canvas.drawText("Mini", 88f, 361f, sans(INK, 40f, spacing = 0f))
    canvas.drawText("Cam", 88f, 403f, sans(INK, 40f, spacing = 0f))

    val plate = RectF(900f, 326f, 1100f, 416f)
    canvas.drawRect(
      plate,
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
          plate.left, plate.top, plate.right, plate.bottom,
          intArrayOf(argb(0xF4F5F7), argb(0xB9BDC4), argb(0xEDEFF2)),
          null,
          Shader.TileMode.CLAMP,
        )
      },
    )
    val year = sans(INK, 70f, spacing = 0.04f).apply {
      style = Paint.Style.STROKE
      strokeWidth = 4f
    }
    canvas.drawText("2000", 1000f - year.measureText("2000") / 2f, 396f, year)
  }

  /** Grid of white dots with a few colored ones. The pattern is fixed, so every render matches. */
  private fun drawDots(canvas: Canvas, left: Float, right: Float, isFree: (Float, Float) -> Boolean) {
    val step = 30f
    val size = 11f
    val white = fill(WHITE)
    var row = 0
    var y = 196f
    while (y < 446f) {
      var column = 0
      var x = left
      while (x <= right - size) {
        if (isFree(x, y)) {
          val seed = (column * 73 + row * 151 + column * row * 37) % 97
          val paint = if (seed < 18) fill(DOT_COLORS[seed % DOT_COLORS.size]) else white
          canvas.drawRect(x, y, x + size, y + size, paint)
        }
        x += step
        column++
      }
      y += step
      row++
    }
  }

  private fun drawBlueFront(canvas: Canvas) {
    drawWordmark(canvas, 292f, 104f, 58f, WHITE, WHITE)
    canvas.drawText("KEYCHAIN DIGITAL CAMERA", 294f, 148f, sans(WHITE, 29f, bold = false, spacing = 0.03f))
    drawDots(canvas, 44f, 1120f) { x, y ->
      val behindText = x < 430f && y > 355f
      val behindTile = x > 938f && y > 290f
      !behindText && !behindTile
    }
    drawPixelText(canvas, "MILLENNIUM", GLYPHS_SMALL, 44f, 388f, 8f, 10f, fill(WHITE))

    // Little pixel camera where the real one has the brand's logo
    canvas.drawRoundRect(RectF(960f, 314f, 1112f, 448f), 12f, 12f, fill(WHITE))
    val ink = fill(0x1D4F8C)
    canvas.drawRect(986f, 354f, 1086f, 424f, ink)
    canvas.drawRect(1002f, 340f, 1030f, 354f, ink)
    val hole = fill(WHITE)
    canvas.drawRect(1022f, 368f, 1050f, 410f, hole)
    canvas.drawRect(1015f, 375f, 1057f, 403f, hole)
    canvas.drawRect(1029f, 382f, 1043f, 396f, ink)
    canvas.drawRect(1066f, 362f, 1078f, 370f, hole)
  }

  private fun drawGoldFront(canvas: Canvas) {
    val groove = stroke(WHITE, 1.6f, 0x16)
    for (ring in 0 until 58) {
      canvas.drawCircle(596f, 289f, 120f + ring * 11f, groove)
    }

    val foil = stroke(FOIL_GOLD, 3f)
    canvas.drawRoundRect(RectF(50f, 184f, 1110f, 448f), 20f, 20f, foil)
    val arrow = Path().apply {
      moveTo(196f, 184f)
      lineTo(78f, 289f)
      lineTo(FRONT_WIDTH - 50f, 289f)
      moveTo(196f, 448f)
      lineTo(78f, 345f)
      lineTo(FRONT_WIDTH - 50f, 345f)
    }
    canvas.drawPath(arrow, foil)

    val gold = sans(FOIL_GOLD, 116f, spacing = -0.03f)
    val width = gold.measureText("Gold")
    canvas.drawRect(786f, 262f, 806f + width, 360f, fill(0x2A2A2D))
    canvas.drawText("Gold", 796f, 352f, gold)
    drawWordmark(canvas, 292f, 122f, 62f, RED, WHITE)
  }

  private fun drawMirrorFront(canvas: Canvas) {
    drawWordmark(canvas, 292f, 112f, 62f, INK, INK)
    canvas.drawText("KEYCHAIN DIGITAL CAMERA", 294f, 156f, sans(INK, 30f, bold = false, spacing = 0.03f))
    canvas.drawRoundRect(RectF(914f, 352f, 1096f, 432f), 6f, 6f, fill(RED))
    val year = sans(WHITE, 60f, spacing = 0.03f)
    canvas.drawText("2000", 1005f - year.measureText("2000") / 2f, 413f, year)
  }
}
