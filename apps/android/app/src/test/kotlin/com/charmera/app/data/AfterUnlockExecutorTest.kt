package com.charmera.app.data

import com.charmera.app.data.worker.AfterUnlockExecutor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AfterUnlockExecutorTest {

  private val background = Executors.newSingleThreadExecutor()
  private val unlocked = AtomicBoolean(false)
  private val executor = AfterUnlockExecutor(unlocked::get, background)

  @After
  fun stop() {
    background.shutdownNow()
  }

  @Test
  fun tasksWaitUntilThePhoneIsUnlocked() {
    val ran = CountDownLatch(1)
    executor.execute(ran::countDown)
    assertFalse("Ran before unlocking", ran.await(300, TimeUnit.MILLISECONDS))

    unlocked.set(true)
    assertTrue("Didn't run after unlocking", ran.await(5, TimeUnit.SECONDS))
  }
}
