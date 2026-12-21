package com.charmera.app.data.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraColors
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.model.MediaType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates a synthetic Kodak Charmera demo roll inside app cache (`DCIM/PICT*.jpg` + playable
 * `Generalplus AviPackerV3`-style `MOVI*.avi` with repeated `idx1` frames & 16 kHz PCM audio).
 */
class DemoRollRepository(
  private val context: Context,
) {
  private data class DemoSpec(
    val fileName: String,
    val type: MediaType,
    val daysAgo: Long,
    val hour: Int,
    val minute: Int,
    val edition: BlindBoxEdition,
    val caption: String,
    val synced: Boolean,
  )

  private val specs = listOf(
    DemoSpec("PICT0000.jpg", MediaType.Photo, daysAgo = 0, hour = 17, minute = 42, BlindBoxEdition.FLING_1987, "1987 FLING", synced = true),
    DemoSpec("PICT0001.jpg", MediaType.Photo, daysAgo = 0, hour = 17, minute = 45, BlindBoxEdition.RED_WORDMARK, "SUNSET WALK", synced = false),
    DemoSpec("MOVI0002.avi", MediaType.Video, daysAgo = 0, hour = 17, minute = 50, BlindBoxEdition.BLACK_RAINBOW, "STREET CLIP", synced = false),
    DemoSpec("PICT0003.jpg", MediaType.Photo, daysAgo = 1, hour = 14, minute = 12, BlindBoxEdition.RETRO_BLUE, "COFFEE STOP", synced = true),
    DemoSpec("PICT0004.jpg", MediaType.Photo, daysAgo = 1, hour = 14, minute = 18, BlindBoxEdition.CREAM_GEOMETRIC, "KEYCHAIN SNAP", synced = false),
    DemoSpec("MOVI0005.avi", MediaType.Video, daysAgo = 1, hour = 15, minute = 5, BlindBoxEdition.CLASSIC_GRAY, "OCEAN BREEZE", synced = false),
    DemoSpec("PICT0006.jpg", MediaType.Photo, daysAgo = 3, hour = 10, minute = 30, BlindBoxEdition.SECRET_CLEAR, "SECRET CLEAR", synced = true),
    DemoSpec("PICT0007.jpg", MediaType.Photo, daysAgo = 3, hour = 10, minute = 36, BlindBoxEdition.FLING_1987, "WEEKEND ROLL", synced = false),
  )

  suspend fun loadOrCreateDemoRoll(): List<CameraMediaItem> = withContext(Dispatchers.IO) {
    val dcimDir = File(context.cacheDir, "charmera_demo_v2/DCIM").apply { mkdirs() }
    val now = ZonedDateTime.now().withSecond(15).withNano(0)

    specs.map { spec ->
      val file = File(dcimDir, spec.fileName)
      val shotEpochMs = now
        .minusDays(spec.daysAgo)
        .withHour(spec.hour)
        .withMinute(spec.minute)
        .toInstant()
        .toEpochMilli()

      if (!file.exists()) {
        if (spec.type == MediaType.Photo) {
          writeSyntheticCharmeraJpeg(file, spec, frameIndex = null)
        } else {
          writeSyntheticPlayableCharmeraAvi(file, spec)
        }
        file.setLastModified(shotEpochMs)
      }

      CameraMediaItem(
        id = "demo|DCIM/${spec.fileName}",
        displayName = spec.fileName,
        relativePath = "DCIM/${spec.fileName}",
        uriString = Uri.fromFile(file).toString(),
        type = spec.type,
        sizeBytes = file.length(),
        lastModifiedEpochMs = shotEpochMs,
        isSynced = spec.synced,
        sourceKind = MediaSourceKind.DemoRoll,
      )
    }
  }

  private fun renderFrameJpegBytes(spec: DemoSpec, frameIndex: Int?, totalFrames: Int = 15): ByteArray {
    val width = 480
    val height = 360
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = spec.edition.headerBg.toArgb()
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

    paint.color = CharmeraColors.InkPrimary.toArgb()
    canvas.drawRect(0f, height * 0.68f, width.toFloat(), height.toFloat(), paint)

    paint.color = CharmeraColors.BrandRed.toArgb()
    canvas.drawRect(0f, height * 0.62f, width.toFloat(), height * 0.68f, paint)

    // Animated Kodak sun dot for AVI demo clips
    val progress = if (frameIndex != null) frameIndex.toFloat() / totalFrames.coerceAtLeast(1) else 0.78f
    val circleX = width * (0.20f + 0.62f * progress)
    paint.color = CharmeraColors.BrandYellow.toArgb()
    canvas.drawCircle(circleX, height * 0.34f, 42f, paint)

    paint.color = spec.edition.headerContent.toArgb()
    paint.textSize = 34f
    paint.isFakeBoldText = true
    canvas.drawText(spec.caption, 28f, height * 0.22f, paint)

    paint.color = CharmeraColors.BrandYellow.toArgb()
    paint.textSize = 22f
    val footer = if (frameIndex != null) {
      "AVI 30FPS · FRAME %02d/%02d".format(frameIndex + 1, totalFrames)
    } else {
      "1987 · 1440×1080"
    }
    canvas.drawText(footer, 28f, height * 0.85f, paint)

    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
    bitmap.recycle()
    return out.toByteArray()
  }

  private fun writeSyntheticCharmeraJpeg(target: File, spec: DemoSpec, frameIndex: Int?) {
    FileOutputStream(target).use { it.write(renderFrameJpegBytes(spec, frameIndex)) }
  }

  /**
   * Writes a playable Generalplus AviPackerV3-style `.avi`:
   * 15 unique MJPEG frames repeated 3x in `idx1` (= 45 logical frames = 1.5s @ 30fps)
   * + 16 kHz mono 16-bit PCM soft chime audio + hardcoded bogus `ICRD = 2010-06-29`.
   */
  private fun writeSyntheticPlayableCharmeraAvi(target: File, spec: DemoSpec) {
    val width = 480
    val height = 360
    val fps = 30
    val uniqueFrames = 15
    val repeatEach = 3
    val logicalFrames = uniqueFrames * repeatEach // 45 frames = 1.5s

    val jpegs = List(uniqueFrames) { idx -> renderFrameJpegBytes(spec, idx, uniqueFrames) }

    // 1.5 seconds of soft 16 kHz mono 16-bit PCM retro chime
    val sampleRate = 16_000
    val totalSamples = (sampleRate * 3) / 2
    val pcm = ByteArray(totalSamples * 2)
    val baseFreq = if (spec.fileName.contains("0002")) 440.0 else 523.25
    for (i in 0 until totalSamples) {
      val t = i.toDouble() / sampleRate.toDouble()
      val env = (1.0 - t / 1.5).coerceAtLeast(0.0)
      val sample = (sin(2.0 * PI * baseFreq * t) * 4200.0 * env).toInt().toShort()
      pcm[i * 2] = (sample.toInt() and 0xFF).toByte()
      pcm[i * 2 + 1] = ((sample.toInt() ushr 8) and 0xFF).toByte()
    }

    val avih = ByteArray(56).apply {
      putU32(this, 0, 1_000_000 / fps)
      putU32(this, 16, logicalFrames)
      putU32(this, 24, 2)
      putU32(this, 32, width)
      putU32(this, 36, height)
    }
    val vidStrh = ByteArray(56).apply {
      "vids".encodeToByteArray().copyInto(this, 0)
      "mjpg".encodeToByteArray().copyInto(this, 4)
      putU32(this, 20, 1)
      putU32(this, 24, fps)
      putU32(this, 32, logicalFrames)
    }
    val vidStrf = ByteArray(40).apply {
      putU32(this, 0, 40)
      putU32(this, 4, width)
      putU32(this, 8, height)
      putU16(this, 12, 1)
      putU16(this, 14, 24)
      "MJPG".encodeToByteArray().copyInto(this, 16)
    }
    val audStrh = ByteArray(56).apply {
      "auds".encodeToByteArray().copyInto(this, 0)
      putU32(this, 20, 2)
      putU32(this, 24, sampleRate * 2)
      putU32(this, 32, totalSamples)
      putU32(this, 44, 2)
    }
    val audStrf = ByteArray(16).apply {
      putU16(this, 0, 0x0001)
      putU16(this, 2, 1)
      putU32(this, 4, sampleRate)
      putU32(this, 8, sampleRate * 2)
      putU16(this, 12, 2)
      putU16(this, 14, 16)
    }

    val hdrl = listChunk(
      "hdrl",
      chunk("avih", avih) +
        listChunk("strl", chunk("strh", vidStrh) + chunk("strf", vidStrf)) +
        listChunk("strl", chunk("strh", audStrh) + chunk("strf", audStrf)) +
        chunk("JUNK", "GP\$322 Generalplus AviPackerV3 20140916\u0000".encodeToByteArray()),
    )

    val moviOut = ByteArrayOutputStream()
    val idxOut = ByteArrayOutputStream()
    var relCursor = 4

    jpegs.forEachIndexed { idx, jpeg ->
      val dc = chunk("00dc", jpeg)
      moviOut.write(dc)
      repeat(repeatEach) {
        idxOut.write(idx1Entry("00dc", 0x10, relCursor, jpeg.size))
      }
      relCursor += dc.size

      if (idx == 0) {
        val wb = chunk("01wb", pcm)
        moviOut.write(wb)
        idxOut.write(idx1Entry("01wb", 0x10, relCursor, pcm.size))
        relCursor += wb.size
      }
    }

    val movi = listChunk("movi", moviOut.toByteArray())
    val idx1 = chunk("idx1", idxOut.toByteArray())
    val info = listChunk("INFO", chunk("ICRD", "2010-06-29\u0000".encodeToByteArray()))
    val body = "AVI ".encodeToByteArray() + hdrl + movi + idx1 + info

    FileOutputStream(target).use { out ->
      out.write("RIFF".encodeToByteArray())
      out.write(u32(body.size))
      out.write(body)
    }
  }

  private fun chunk(id: String, payload: ByteArray): ByteArray {
    val pad = if (payload.size % 2 == 1) byteArrayOf(0) else byteArrayOf()
    return id.encodeToByteArray() + u32(payload.size) + payload + pad
  }

  private fun listChunk(type: String, payload: ByteArray): ByteArray =
    chunk("LIST", type.encodeToByteArray() + payload)

  private fun idx1Entry(id: String, flags: Int, offset: Int, size: Int): ByteArray =
    id.encodeToByteArray() + u32(flags) + u32(offset) + u32(size)

  private fun u32(v: Int): ByteArray = ByteArray(4).also { putU32(it, 0, v) }
  private fun putU16(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
  }
  private fun putU32(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
  }
}
