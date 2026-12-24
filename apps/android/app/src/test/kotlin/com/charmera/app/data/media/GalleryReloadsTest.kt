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
}
