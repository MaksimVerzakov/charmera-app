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
import java.io.Closeable

/** Finds a Kodak Charmera (0x1b3f:0x8301) on the phone's USB port and ignores every other USB device. */
internal class UsbCameraPort(private val context: Context) : CameraPort {
  private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

  override fun findCamera(): PluggedInCamera? {
    val manager = usbManager ?: return null
    return manager.deviceList.values
      .firstOrNull { CharmeraUsb.isCharmera(it.vendorId, it.productId) }
      ?.let { UsbCamera(it, manager, context) }
  }

  override fun observeChanges(onChange: () -> Unit): Closeable {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) = onChange()
    }
    val filter = IntentFilter().apply {
      addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
      addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
      addAction(ACTION_USB_PERMISSION)
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    return Closeable { runCatching { context.unregisterReceiver(receiver) } }
  }

  private data class UsbCamera(
    private val device: UsbDevice,
    private val usbManager: UsbManager,
    private val context: Context,
  ) : PluggedInCamera {
    override val deviceId: Int get() = device.deviceId

    override val hasPermission: Boolean get() = usbManager.hasPermission(device)

    override fun requestPermission() {
      val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }
      val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
      usbManager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
    }

    override fun openStorage(): Result<UsbMassStorageBlockDevice> =
      UsbMassStorageBlockDevice.openReadOnly(usbManager, device)
  }

  private companion object {
    const val ACTION_USB_PERMISSION = "com.xamvz.charmatic.USB_PERMISSION"
  }
}
