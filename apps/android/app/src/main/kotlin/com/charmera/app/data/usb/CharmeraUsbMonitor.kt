package com.charmera.app.data.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.charmera.app.domain.usb.CharmeraUsbClassifier
import com.charmera.app.domain.usb.UsbDeviceDescriptor
import com.charmera.app.domain.usb.UsbDeviceMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UsbConnectionState {
  data object Disconnected : UsbConnectionState
  data class Attached(
    val match: UsbDeviceMatch,
    val vidPidLabel: String,
    val productName: String?,
  ) : UsbConnectionState
}

/**
 * Monitors attached USB OTG hardware for Kodak Charmera (0x1b3f:0x8301) or USB Mass Storage readers.
 */
class CharmeraUsbMonitor(
  private val context: Context,
) {
  private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
  private val _state = MutableStateFlow<UsbConnectionState>(UsbConnectionState.Disconnected)
  val state: StateFlow<UsbConnectionState> = _state.asStateFlow()

  private var registered = false

  private val receiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      when (intent.action) {
        UsbManager.ACTION_USB_DEVICE_ATTACHED,
        UsbManager.ACTION_USB_DEVICE_DETACHED,
        -> refresh()
      }
    }
  }

  fun start() {
    refresh()
    if (!registered) {
      val filter = IntentFilter().apply {
        addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
      }
      ContextCompat.registerReceiver(
        context,
        receiver,
        filter,
        ContextCompat.RECEIVER_NOT_EXPORTED,
      )
      registered = true
    }
  }

  fun stop() {
    if (registered) {
      runCatching { context.unregisterReceiver(receiver) }
      registered = false
    }
  }

  fun refresh() {
    val devices = usbManager?.deviceList?.values.orEmpty()
    val classified = devices.map { device -> device to CharmeraUsbClassifier.classify(device.toDescriptor()) }
    val best = classified.firstOrNull { it.second == UsbDeviceMatch.KodakCharmera }
      ?: classified.firstOrNull { it.second == UsbDeviceMatch.MassStorageReader }

    _state.value = if (best != null) {
      val (device, match) = best
      UsbConnectionState.Attached(
        match = match,
        vidPidLabel = CharmeraUsbClassifier.formatVidPid(device.vendorId, device.productId),
        productName = device.productName,
      )
    } else {
      UsbConnectionState.Disconnected
    }
  }

  private fun UsbDevice.toDescriptor(): UsbDeviceDescriptor {
    val classes = buildList {
      add(deviceClass)
      for (i in 0 until interfaceCount) {
        add(getInterface(i).interfaceClass)
      }
    }
    return UsbDeviceDescriptor(
      vendorId = vendorId,
      productId = productId,
      deviceName = deviceName,
      productName = productName,
      interfaceClasses = classes,
    )
  }
}
