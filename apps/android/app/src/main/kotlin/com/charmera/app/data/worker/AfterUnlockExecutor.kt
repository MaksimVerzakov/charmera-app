package com.charmera.app.data.worker

import java.util.concurrent.Executor

/**
 * Runs WorkManager's tasks, but none before the phone is fully unlocked. Android can open the app about a
 * second earlier, just after a restart, and WorkManager crashes if it starts then.
 */
class AfterUnlockExecutor(
  private val isUnlocked: () -> Boolean,
  private val executor: Executor,
) : Executor {

  @Volatile
  private var wasUnlocked = false

  override fun execute(command: Runnable) = executor.execute {
    while (!wasUnlocked) {
      wasUnlocked = isUnlocked()
      if (!wasUnlocked) Thread.sleep(POLL_MS)
    }
    command.run()
  }

  private companion object {
    const val POLL_MS = 50L
  }
}
