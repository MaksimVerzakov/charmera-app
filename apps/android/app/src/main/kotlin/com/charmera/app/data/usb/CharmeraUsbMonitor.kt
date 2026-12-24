package com.charmera.app.data.usb

import android.content.Context
import java.io.Closeable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UsbConnectionState {
  data object Disconnected : UsbConnectionState
  data class Attached(
    val device: PluggedInCamera,
    val hasPermission: Boolean,
  ) : UsbConnectionState
}

/** Follows whether a Charmera is plugged in and whether the app may read it. */
class CharmeraUsbMonitor(context: Context) {
  private val port = CameraPort.getInstance(context)
  private val _state = MutableStateFlow<UsbConnectionState>(UsbConnectionState.Disconnected)
  val state: StateFlow<UsbConnectionState> = _state.asStateFlow()

  private var observation: Closeable? = null

  fun start() {
    refresh()
    if (observation == null) observation = port.observeChanges(::refresh)
  }

  fun stop() {
    observation?.close()
    observation = null
  }

  fun requestPermission(device: PluggedInCamera) {
    if (device.hasPermission) refresh() else device.requestPermission()
  }

  fun refresh() {
    val camera = port.findCamera()
    _state.value = if (camera != null) {
      UsbConnectionState.Attached(device = camera, hasPermission = camera.hasPermission)
    } else {
      UsbConnectionState.Disconnected
    }
  }
}
