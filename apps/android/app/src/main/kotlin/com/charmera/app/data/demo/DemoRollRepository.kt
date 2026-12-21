package com.charmera.app.data.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import com.charmera.app.domain.model.CameraMediaItem
import com.charmera.app.domain.model.MediaSourceKind
import com.charmera.app.domain.model.MediaType
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraColors
import java.io.File
import java.io.FileOutputStream
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates a synthetic Kodak Charmera demo roll inside app cache (`DCIM/PICT*.jpg` + `MOVI*.avi`)
 * so users and agents can test the full gallery experience without plugging in a physical camera.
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
    val dcimDir = File(context.cacheDir, "charmera_demo/DCIM").apply { mkdirs() }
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
          writeSyntheticCharmeraJpeg(file, spec)
        } else {
          // Placeholder synthetic RIFF/AVI header bytes (full AVI player arrives in M5).
          file.writeBytes("RIFF\u0020\u0000\u0000\u0000AVI LIST\u000c\u0000\u0000\u0000hdrlDEMO".toByteArray())
        }
        file.setLastModified(shotEpochMs)
      }

      CameraMediaItem(
        id = "demo|DCIM/${spec.fileName}",
        displayName = spec.fileName,
        relativePath = "DCIM/${spec.fileName}",
        uriString = Uri.fromFile(file).toString(),
        type = spec.type,
        sizeBytes = if (spec.type == MediaType.Video) 11_103_744L else file.length(),
        lastModifiedEpochMs = shotEpochMs,
        isSynced = spec.synced,
        sourceKind = MediaSourceKind.DemoRoll,
      )
    }
  }

  private fun writeSyntheticCharmeraJpeg(target: File, spec: DemoSpec) {
    val width = 480
    val height = 360
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Base film background
    paint.color = spec.edition.headerBg.toArgb()
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

    // Classic 1987 Fling geometric diagonal bars
    paint.color = CharmeraColors.InkPrimary.toArgb()
    canvas.drawRect(0f, height * 0.68f, width.toFloat(), height.toFloat(), paint)

    paint.color = CharmeraColors.BrandRed.toArgb()
    canvas.drawRect(0f, height * 0.62f, width.toFloat(), height * 0.68f, paint)

    paint.color = CharmeraColors.BrandYellow.toArgb()
    canvas.drawCircle(width * 0.78f, height * 0.30f, 46f, paint)

    // Retro caption + burned-in Charmera orange/yellow date stamp feel
    paint.color = spec.edition.headerContent.toArgb()
    paint.textSize = 36f
    paint.isFakeBoldText = true
    canvas.drawText(spec.caption, 28f, height * 0.24f, paint)

    paint.color = CharmeraColors.BrandYellow.toArgb()
    paint.textSize = 24f
    canvas.drawText("1987 · 1440×1080", 28f, height * 0.84f, paint)

    FileOutputStream(target).use { out ->
      bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
    }
    bitmap.recycle()
  }
}
