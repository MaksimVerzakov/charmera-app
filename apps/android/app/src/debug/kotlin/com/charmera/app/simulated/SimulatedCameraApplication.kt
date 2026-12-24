package com.charmera.app.simulated

import com.charmera.app.CharmeraApplication
import com.charmera.app.data.usb.CameraPort

/** Debug builds only: adds the simulated camera beside the phone's real USB port. */
class SimulatedCameraApplication : CharmeraApplication() {
  override fun onCreate() {
    super.onCreate()
    CameraPort.create = { context -> SimulatedCameraPort(SimulatedCamera.getInstance(context), context) }
  }
}
