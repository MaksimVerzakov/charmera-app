package com.charmera.app.data.media

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailLoaderTest {

  @get:Rule
  val folder = TemporaryFolder()

  private fun writeTestJpeg(name: String, width: Int = 1440, height: Int = 1080): String {
    val file = File(folder.root, name)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
      drawColor(Color.rgb(40, 80, 120))
      drawCircle(width * 0.35f, height * 0.4f, minOf(width, height) * 0.2f, Paint().apply { color = Color.YELLOW })
    }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    bitmap.recycle()
    return "file://${file.path}"
  }

  @Test
  fun computeSampleSizeRightSizesTilesAndPreservesFullResolution() {
    // Charmera 1440x1080
    assertEquals(4, computeSampleSize(1440, 1080, 360))
    assertEquals(2, computeSampleSize(1440, 1080, 720))
    assertEquals(1, computeSampleSize(1440, 1080, 1600))

    // Portrait 1080x1440
    assertEquals(4, computeSampleSize(1080, 1440, 360))
    assertEquals(2, computeSampleSize(1080, 1440, 720))

    // Large 12MP photo
    assertEquals(8, computeSampleSize(4000, 3000, 360))
    assertEquals(4, computeSampleSize(4000, 3000, 720))
    assertEquals(2, computeSampleSize(4000, 3000, 1600))

    // Small photo stays 1x
    assertEquals(1, computeSampleSize(400, 300, 360))
  }

  @Test
  fun thumbnailsDecodeToRightSizedRgb565AndFullPhotosStayFullArgb8888() = runBlocking {
    val uri = writeTestJpeg("PICT0001.jpg", 1440, 1080)
    val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())

    val regular = loader.loadThumbnail(uri, targetPx = 360)!!
    assertEquals(360, regular.width)
    assertEquals(270, regular.height)
    assertEquals(Bitmap.Config.RGB_565, regular.asAndroidBitmap().config)

    val hero = loader.loadThumbnail(uri, targetPx = 720)!!
    assertEquals(720, hero.width)
    assertEquals(540, hero.height)
    assertEquals(Bitmap.Config.RGB_565, hero.asAndroidBitmap().config)

    val full = loader.loadFullPhoto(uri)!!
    assertEquals(1440, full.width)
    assertEquals(1080, full.height)
    assertEquals(Bitmap.Config.ARGB_8888, full.asAndroidBitmap().config)

    // Full photo cache is isolated from gallery thumbnail cache
    assertNotNull(loader.getCached(uri))
    assertNotNull(loader.getCachedFullPhoto(uri))
    assertEquals(hero, loader.getCached(uri))
  }

  @Test
  fun trimMemoryEvictsFullPhotosAndKeepsLoaderHealthy() = runBlocking {
    val uri = writeTestJpeg("PICT0002.jpg", 1440, 1080)
    val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())
    assertNotNull(loader.loadThumbnail(uri, targetPx = 720))
    assertNotNull(loader.loadFullPhoto(uri))

    loader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    assertNull(loader.getCachedFullPhoto(uri))
    assertNotNull(loader.getCached(uri))

    loader.onLowMemory()
    assertNull(loader.getCached(uri))
  }

  @Test
  fun lifoLimiterWakesMostRecentWaiterFirstAndCapsConcurrency() = runBlocking {
    val limiter = LifoLimiter(maxPermits = 1)
    val gate = CompletableDeferred<Unit>()
    val order = mutableListOf<Int>()
    val firstEntered = CompletableDeferred<Unit>()

    val holder = launch(Dispatchers.Default) {
      limiter.withPermit {
        firstEntered.complete(Unit)
        gate.await()
      }
    }
    firstEntered.await()

    val w1 = launch(Dispatchers.Default) { limiter.withPermit { synchronized(order) { order += 1 } } }
    delay(25)
    val w2 = launch(Dispatchers.Default) { limiter.withPermit { synchronized(order) { order += 2 } } }
    delay(25)
    val w3 = launch(Dispatchers.Default) { limiter.withPermit { synchronized(order) { order += 3 } } }
    delay(25)

    gate.complete(Unit)
    holder.join()
    w1.join()
    w2.join()
    w3.join()

    assertEquals(listOf(3, 2, 1), order)
  }

  @Test
  fun lifoLimiterNeverLeaksPermitsUnderHeavyConcurrentCancellation() = runBlocking {
    val limiter = LifoLimiter(maxPermits = 2)
    val active = AtomicInteger(0)
    val maxSeen = AtomicInteger(0)

    val jobs = (1..60).map { idx ->
      launch(Dispatchers.Default) {
        limiter.withPermit {
          val now = active.incrementAndGet()
          maxSeen.accumulateAndGet(now, ::maxOf)
          try {
            delay(5)
          } finally {
            active.decrementAndGet()
          }
        }
      }
    }

    // Cancel half the queued jobs mid-flight like fast scrolling off-screen
    jobs.filterIndexed { i, _ -> i % 2 == 0 }.forEach { it.cancelAndJoin() }
    jobs.filterIndexed { i, _ -> i % 2 == 1 }.forEach { it.join() }

    assertTrue("Concurrency exceeded 2: $maxSeen", maxSeen.get() <= 2)

    // Both permits must still be cleanly acquirable afterwards
    val bothAcquired = listOf(
      async(Dispatchers.Default) { limiter.withPermit { delay(10); 1 } },
      async(Dispatchers.Default) { limiter.withPermit { delay(10); 2 } },
    ).awaitAll()
    assertEquals(listOf(1, 2), bothAcquired)
  }
}
