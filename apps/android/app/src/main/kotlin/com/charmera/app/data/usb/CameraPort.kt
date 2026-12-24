package com.charmera.app.data.usb

import android.content.Context
import java.io.Closeable

/** A Charmera that is plugged into the phone. Two values are equal when they are the same connection. */
interface PluggedInCamera {
  val deviceId: Int
  val hasPermission: Boolean

  /** Asks the person for access to the camera. The answer arrives through [CameraPort.observeChanges]. */
  fun requestPermission()

  fun openStorage(): Result<UsbMassStorageBlockDevice>
}

/** Where the app looks for a Charmera: the phone's USB port, or a simulated camera in debug builds. */
interface CameraPort {
  fun findCamera(): PluggedInCamera?

  /** Calls [onChange] when a camera is plugged in, unplugged or allowed, until the result is closed. */
  fun observeChanges(onChange: () -> Unit): Closeable

  companion object {
    /** Replaced only by debug builds, before anything asks for the port. See `SimulatedCamera`. */
    @Volatile
    internal var create: (Context) -> CameraPort = ::UsbCameraPort

    @Volatile
    private var instance: CameraPort? = null

    fun getInstance(context: Context): CameraPort =
      instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
      }
  }
}
