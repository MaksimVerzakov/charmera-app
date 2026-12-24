package com.charmera.app

import android.app.Application
import androidx.core.os.UserManagerCompat
import androidx.work.Configuration
import com.charmera.app.data.worker.AfterUnlockExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** Sets up WorkManager, which starts when the app first uses it. */
open class CharmeraApplication : Application(), Configuration.Provider {

  override val workManagerConfiguration: Configuration by lazy {
    Configuration.Builder()
      .setTaskExecutor(
        AfterUnlockExecutor(
          isUnlocked = { UserManagerCompat.isUserUnlocked(this) },
          // Waiting blocks a thread, so not on Dispatchers.Default
          executor = Dispatchers.IO.asExecutor(),
        ),
      )
      .build()
  }
}
