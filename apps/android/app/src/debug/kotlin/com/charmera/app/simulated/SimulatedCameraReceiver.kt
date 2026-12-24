package com.charmera.app.simulated

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlin.concurrent.thread

/** Controls the simulated camera from adb. The commands are listed in apps/android/README.md. */
class SimulatedCameraReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent) {
    val camera = SimulatedCamera.getInstance(context)
    val pending = goAsync()
    // Drawing the shots takes a few seconds on an emulator.
    thread(name = "simulated-camera") {
      try {
        run(camera, intent)
        Log.i(TAG, "${intent.action} done")
      } catch (e: Exception) {
        Log.e(TAG, "${intent.action} failed", e)
      } finally {
        pending.finish()
      }
    }
  }

  private fun run(camera: SimulatedCamera, intent: Intent) {
    val photos = intent.getIntExtra("photos", 0)
    val videos = intent.getIntExtra("videos", 0)
    val damaged = intent.getIntExtra("damaged", 0)
    when (intent.action) {
      "PLUG" -> camera.plugIn(
        SimulatedFaults(
          unplugAfterBytes = intent.getIntExtra("unplug_after_kb", 0).takeIf { it > 0 }?.times(1024L),
          bytesPerSecond = intent.getIntExtra("kb_per_second", 0).takeIf { it > 0 }?.times(1024L),
          needsPermission = intent.getBooleanExtra("needs_permission", false),
        ),
      )
      "UNPLUG" -> camera.unplug()
      "ALLOW" -> camera.allow()
      "NEW_CARD" -> camera.insertCard(photos, videos, damaged)
      "UNREADABLE_CARD" -> camera.insertUnreadableCard()
      "SHOOT" -> camera.takeShots(photos, videos, damaged)
      else -> error("Unknown command")
    }
  }

  private companion object {
    const val TAG = "SimulatedCamera"
  }
}
