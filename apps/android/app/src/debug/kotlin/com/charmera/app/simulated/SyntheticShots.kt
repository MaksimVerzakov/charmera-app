package com.charmera.app.simulated

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.sin

/**
 * Draws photos and videos with the same file format mistakes as the real camera (docs/HARDWARE.md §4 and
 * §5). Each shows its own number, so that a screenshot tells which shot it is.
 */
internal object SyntheticShots {
  private const val WIDTH = 1440
  private const val HEIGHT = 1080
  private const val VIDEO_SECONDS = 3
  private const val FRAMES_PER_SECOND = 30
  private const val FRAMES_CAPTURED_PER_SECOND = 15
  private const val SAMPLES_PER_SECOND = 16_000

  fun photo(number: Int, takenAt: LocalDateTime): ByteArray =
    withCameraExif(draw(number.toString(), number, sunAt = 0.7f, quality = 90), takenAt)

  /** Three seconds of a sun crossing the sky, with a tone. */
  fun video(number: Int): ByteArray {
    val frames = List(VIDEO_SECONDS * FRAMES_CAPTURED_PER_SECOND) { frame ->
      draw(number.toString(), number, sunAt = frame / (VIDEO_SECONDS * FRAMES_CAPTURED_PER_SECOND - 1f), quality = 75)
    }
    return avi(frames, sound = List(VIDEO_SECONDS) { tone(frequency = 330.0 + 55 * number) })
  }

  private fun draw(label: String, seed: Int, sunAt: Float, quality: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val hue = seed * 47f % 360f
    fun color(shift: Float, saturation: Float, value: Float) =
      Color.HSVToColor(floatArrayOf((hue + shift) % 360f, saturation, value))

    paint.shader = LinearGradient(
      0f, 0f, 0f, HEIGHT * 0.75f, color(0f, 0.55f, 0.75f), color(40f, 0.3f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
    paint.shader = null
    paint.color = color(60f, 0.2f, 1f)
    canvas.drawCircle(WIDTH * (0.1f + 0.8f * sunAt), HEIGHT * 0.25f, 110f, paint)
    paint.color = color(150f, 0.5f, 0.5f)
    canvas.drawOval(-300f, HEIGHT * 0.6f, WIDTH * 0.75f, HEIGHT * 1.6f, paint)
    paint.color = color(170f, 0.6f, 0.35f)
    canvas.drawOval(WIDTH * 0.4f, HEIGHT * 0.7f, WIDTH + 400f, HEIGHT * 1.7f, paint)
    paint.color = Color.WHITE
    paint.textSize = 420f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(label, WIDTH / 2f, HEIGHT * 0.65f, paint)

    return ByteArrayOutputStream().use { out ->
      bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
      bitmap.recycle()
      out.toByteArray()
    }
  }

  /** Puts the camera's EXIF block in the wrong place, just before the picture data. */
  private fun withCameraExif(jpeg: ByteArray, takenAt: LocalDateTime): ByteArray {
    var position = 2
    var pictureInfo = byteArrayOf()
    while (true) {
      val marker = jpeg[position + 1].toInt() and 0xFF
      if (marker == 0xDA) break
      val length = 2 + (((jpeg[position + 2].toInt() and 0xFF) shl 8) or (jpeg[position + 3].toInt() and 0xFF))
      if (marker !in 0xE0..0xEF) pictureInfo += jpeg.copyOfRange(position, position + length)
      position += length
    }
    return jpeg.copyOf(2) + pictureInfo + cameraExif(takenAt) + jpeg.copyOfRange(position, jpeg.size)
  }

  private fun cameraExif(takenAt: LocalDateTime): ByteArray {
    val tiff = ByteBuffer.allocate(784).order(ByteOrder.LITTLE_ENDIAN)
    fun entry(tag: Int, type: Int, count: Int, value: Int) {
      tiff.putShort(tag.toShort()).putShort(type.toShort()).putInt(count).putInt(value)
    }
    tiff.put("II".encodeToByteArray()).putShort(42).putInt(8)
    tiff.putShort(4)
    entry(0x010F, 2, 12, 80) // Make
    entry(0x0110, 2, 5, 100) // Model
    entry(0x0132, 2, 20, 120) // DateTime
    entry(0x8769, 4, 1, 160) // Exif IFD
    tiff.position(80)
    tiff.put("Generalplus".encodeToByteArray())
    tiff.position(100)
    tiff.put("CBB3".encodeToByteArray())
    tiff.position(120)
    tiff.put(takenAt.format(DateTimeFormatter.ofPattern("yyyy:MM:dd:HH:mm:ss")).encodeToByteArray()) // extra colon
    tiff.position(160)
    tiff.putShort(10)
    entry(0x829A, 5, 1, 320) // ExposureTime
    entry(0x829D, 5, 1, 328) // FNumber
    entry(0x8827, 3, 1, 153) // ISO
    entry(0x9003, 2, 20, 120) // DateTimeOriginal
    entry(0x9004, 2, 20, 120) // DateTimeDigitized
    entry(0x920A, 5, 1, 336) // FocalLength
    entry(0x927C, 7, 1164, 784) // MakerNote, outside the block
    entry(0xA002, 3, 1, 640) // wrong width
    entry(0xA003, 3, 1, 480) // wrong height
    entry(0xA005, 4, 1, 1948) // Interoperability IFD, outside the block
    tiff.position(320)
    tiff.putInt(1).putInt(50).putInt(24).putInt(10).putInt(50).putInt(10)
    val payload = "Exif\u0000\u0000".encodeToByteArray() + tiff.array()
    return ByteBuffer.allocate(4 + payload.size)
      .putShort(0xFFE1.toShort()).putShort((2 + payload.size).toShort()).put(payload).array()
  }

  private fun tone(frequency: Double): ByteArray {
    val sound = ByteBuffer.allocate(SAMPLES_PER_SECOND * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(SAMPLES_PER_SECOND) {
      sound.putShort((sin(2 * PI * frequency * it / SAMPLES_PER_SECOND) * 6_000).toInt().toShort())
    }
    return sound.array()
  }

  /** An AVI whose index repeats each captured frame to reach 30 frames per second. */
  private fun avi(frames: List<ByteArray>, sound: List<ByteArray>): ByteArray {
    val repeats = FRAMES_PER_SECOND / FRAMES_CAPTURED_PER_SECOND
    val shownFrames = frames.size * repeats
    val movie = ByteArrayOutputStream()
    val index = ByteArrayOutputStream()
    fun add(id: String, data: ByteArray, times: Int) {
      val entry = bytes(16) { put(id.encodeToByteArray()).putInt(0x10).putInt(4 + movie.size()).putInt(data.size) }
      repeat(times) { index.write(entry) }
      movie.write(chunk(id, data))
    }
    frames.forEachIndexed { frame, jpeg ->
      if (frame % FRAMES_CAPTURED_PER_SECOND == 0) add("01wb", sound[frame / FRAMES_CAPTURED_PER_SECOND], times = 1)
      add("00dc", jpeg, times = repeats)
      movie.write(chunk("JUNK", ByteArray(20)))
    }

    val main = bytes(56) {
      putInt(0, 1_000_000 / FRAMES_PER_SECOND).putInt(16, shownFrames).putInt(24, 2).putInt(32, WIDTH).putInt(36, HEIGHT)
    }
    val videoHeader = bytes(56) {
      put("vidsmjpg".encodeToByteArray())
      putInt(20, 1).putInt(24, FRAMES_PER_SECOND).putInt(32, shownFrames)
    }
    val videoFormat = bytes(40) {
      putInt(40).putInt(WIDTH).putInt(HEIGHT).putShort(1).putShort(24).put("MJPG".encodeToByteArray())
    }
    val soundHeader = bytes(56) {
      put("auds".encodeToByteArray())
      putInt(20, 2).putInt(24, SAMPLES_PER_SECOND * 2).putInt(32, sound.size * SAMPLES_PER_SECOND).putInt(44, 2)
    }
    val soundFormat = bytes(16) {
      putShort(1).putShort(1).putInt(SAMPLES_PER_SECOND).putInt(SAMPLES_PER_SECOND * 2).putShort(2).putShort(16)
    }
    val headers = chunk("avih", main) +
      list("strl", chunk("strh", videoHeader) + chunk("strf", videoFormat)) +
      list("strl", chunk("strh", soundHeader) + chunk("strf", soundFormat)) +
      chunk("JUNK", "GP$322 Generalplus AviPackerV3 20140916\u0000".encodeToByteArray())
    val body = "AVI ".encodeToByteArray() + list("hdrl", headers) + list("movi", movie.toByteArray()) +
      chunk("idx1", index.toByteArray()) +
      list("INFO", chunk("ICRD", "2010-06-29\u0000".encodeToByteArray()))
    return chunk("RIFF", body)
  }

  private fun list(type: String, content: ByteArray) = chunk("LIST", type.encodeToByteArray() + content)

  private fun chunk(id: String, content: ByteArray) =
    id.encodeToByteArray() + bytes(4) { putInt(content.size) } + content + ByteArray(content.size % 2)

  private fun bytes(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
    ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()
}
