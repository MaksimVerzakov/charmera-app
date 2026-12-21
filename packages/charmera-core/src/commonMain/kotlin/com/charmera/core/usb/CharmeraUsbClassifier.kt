package com.charmera.core.usb

/**
 * Pure Kotlin Multiplatform USB hardware classifier verified against a physical Kodak Charmera
 * (docs/HARDWARE.md §2: VID 0x1b3f, PID 0x8301, Mass Storage class 0x08).
 */
object CharmeraUsbConstants {
  const val KODAK_CHARMERA_VENDOR_ID = 0x1B3F // 6975 — Generalplus Technology Inc.
  const val KODAK_CHARMERA_PRODUCT_ID = 0x8301 // 33537 — Charmera Mass Storage
  const val USB_CLASS_MASS_STORAGE = 0x08
}

enum class UsbDeviceMatch {
  KodakCharmera,
  MassStorageReader,
  Unsupported,
}

data class UsbDeviceDescriptor(
  val vendorId: Int,
  val productId: Int,
  val deviceName: String,
  val productName: String?,
  val interfaceClasses: List<Int>,
)

object CharmeraUsbClassifier {
  fun classify(descriptor: UsbDeviceDescriptor): UsbDeviceMatch {
    if (
      descriptor.vendorId == CharmeraUsbConstants.KODAK_CHARMERA_VENDOR_ID &&
      descriptor.productId == CharmeraUsbConstants.KODAK_CHARMERA_PRODUCT_ID
    ) {
      return UsbDeviceMatch.KodakCharmera
    }
    if (descriptor.interfaceClasses.any { it == CharmeraUsbConstants.USB_CLASS_MASS_STORAGE }) {
      return UsbDeviceMatch.MassStorageReader
    }
    return UsbDeviceMatch.Unsupported
  }

  fun formatVidPid(vendorId: Int, productId: Int): String {
    val vid = (vendorId and 0xFFFF).toString(16).uppercase().padStart(4, '0')
    val pid = (productId and 0xFFFF).toString(16).uppercase().padStart(4, '0')
    return "0x$vid:0x$pid"
  }
}
