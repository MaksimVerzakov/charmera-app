package com.charmera.app.data.media

import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryReloadsTest {

  @Test
  fun aSlowOldLoadDoesNotReplaceANewerOne() = runTest {
    var saved = 0
    val changes = flow {
      emit(Unit)
      delay(10)
      saved = 3
      emit(Unit)
    }
    var loads = 0

    val shown = changes.reloading {
      val found = saved
      delay(if (loads++ == 0) 5_000 else 1)
      found
    }.toList()

    assertEquals(listOf(0, 3), shown)
  }

  @Test
  fun aFailedLoadIsTriedAgainInsteadOfShowingNothing() = runTest {
    var loads = 0

    val shown = flowOf(Unit).reloading {
      if (loads++ < 2) throw IOException("The photo store did not answer")
      3
    }.toList()

    assertEquals(listOf(3), shown)
  }

  @Test
  fun rapidBurstCoalescesWhenMinIntervalIsSetWhileInitialLoadIsImmediate() = runTest {
    var saved = 1
    val changes = flow {
      emit(Unit) // initial load -> immediate
      delay(50)
      saved = 2
      emit(Unit)
      delay(50)
      saved = 3
      emit(Unit)
      delay(50)
      saved = 4
      emit(Unit)
    }
    var loadCount = 0

    val shown = changes.reloading(minIntervalMs = 500L) {
      loadCount++
      saved
    }.toList()

    assertEquals(listOf(1, 4), shown)
    assertEquals(2, loadCount)
  }
}
