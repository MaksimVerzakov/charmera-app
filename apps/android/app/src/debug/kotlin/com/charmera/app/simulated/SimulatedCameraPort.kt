package com.charmera.app.simulated

import android.content.Context
import com.charmera.app.data.usb.CameraPort
import com.charmera.app.data.usb.PluggedInCamera
import com.charmera.app.data.usb.UsbCameraPort
import java.io.Closeable

/** Shows the simulated camera while it is plugged in, and a real one otherwise. */
internal class SimulatedCameraPort(
  private val camera: SimulatedCamera,
  context: Context,
) : CameraPort {
  private val usb = UsbCameraPort(context)

  override fun findCamera(): PluggedInCamera? = camera.connection ?: usb.findCamera()

  override fun observeChanges(onChange: () -> Unit): Closeable {
    val simulated = camera.observe(onChange)
    val real = usb.observeChanges(onChange)
    return Closeable {
      simulated.close()
      real.close()
    }
  }
}
