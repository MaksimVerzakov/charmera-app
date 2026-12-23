package com.charmera.app.data.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.Closeable

/** The raw USB pipe under [UsbMassStorageBlockDevice], kept separate so its protocol can be tested. */
internal interface UsbBulkLink : Closeable {
  /** Sends [length] bytes and returns the number sent, or a negative value on failure. */
  fun send(buffer: ByteArray, length: Int): Int

  /** Receives up to [length] bytes and returns the number received, or a negative value on failure. */
  fun receive(buffer: ByteArray, length: Int): Int

  fun clearSendHalt()

  fun clearReceiveHalt()

  /** Bulk-Only Mass Storage Reset, then clears both halted endpoints. */
  fun resetRecovery()
}

internal class AndroidUsbBulkLink(
  private val connection: UsbDeviceConnection,
  private val usbInterface: UsbInterface,
  private val bulkIn: UsbEndpoint,
  private val bulkOut: UsbEndpoint,
) : UsbBulkLink {

  override fun send(buffer: ByteArray, length: Int): Int =
    connection.bulkTransfer(bulkOut, buffer, length, TIMEOUT_MS)

  override fun receive(buffer: ByteArray, length: Int): Int =
    connection.bulkTransfer(bulkIn, buffer, length, TIMEOUT_MS)

  override fun clearSendHalt() = clearHalt(bulkOut)

  override fun clearReceiveHalt() = clearHalt(bulkIn)

  override fun resetRecovery() {
    runCatching {
      connection.controlTransfer(
        0x21, // Host-to-device, Class, Interface
        0xFF, // Bulk-Only Mass Storage Reset
        0,
        usbInterface.id,
        null,
        0,
        TIMEOUT_MS,
      )
      clearReceiveHalt()
      clearSendHalt()
    }
  }

  override fun close() {
    runCatching { connection.releaseInterface(usbInterface) }
    runCatching { connection.close() }
  }

  private fun clearHalt(endpoint: UsbEndpoint) {
    connection.controlTransfer(
      0x02, // Host-to-device, Standard, Endpoint
      0x01, // CLEAR_FEATURE
      0x00, // ENDPOINT_HALT
      endpoint.address,
      null,
      0,
      TIMEOUT_MS,
    )
  }

  private companion object {
    const val TIMEOUT_MS = 5_000
  }
}
