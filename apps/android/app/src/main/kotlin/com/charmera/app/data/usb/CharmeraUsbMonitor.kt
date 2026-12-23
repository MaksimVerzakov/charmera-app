package com.charmera.app.data.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.charmera.core.usb.CharmeraUsb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UsbConnectionState {
  data object Disconnected : UsbConnectionState
  data class Attached(
    val device: UsbDevice,
    val hasPermission: Boolean,
  ) : UsbConnectionState
}

/**
 * Watches for a Kodak Charmera (0x1b3f:0x8301), ignores every other USB device,
 * and handles Android USB Host runtime permission requests without needing a folder picker.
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
        ACTION_USB_PERMISSION,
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
        addAction(ACTION_USB_PERMISSION)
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

  fun requestPermission(device: UsbDevice) {
    val manager = usbManager ?: return
    if (manager.hasPermission(device)) {
      refresh()
      return
    }
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    } else {
      PendingIntent.FLAG_UPDATE_CURRENT
    }
    val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
    val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags)
    manager.requestPermission(device, pendingIntent)
  }

  fun refresh() {
    val manager = usbManager
    val devices = manager?.deviceList?.values.orEmpty()
    val camera = devices.firstOrNull { CharmeraUsb.isCharmera(it.vendorId, it.productId) }

    _state.value = if (camera != null) {
      UsbConnectionState.Attached(
        device = camera,
        hasPermission = manager?.hasPermission(camera) == true,
      )
    } else {
      UsbConnectionState.Disconnected
    }
  }

  companion object {
    const val ACTION_USB_PERMISSION = "com.xamvz.photosync.USB_PERMISSION"
  }
}
