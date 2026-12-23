package com.charmera.core.usb

/**
 * Recognises a Kodak Charmera by its USB IDs (docs/HARDWARE.md §2). Every other USB device is ignored,
 * including USB sticks, card readers and other cameras, so their files are never imported or deleted.
 */
object CharmeraUsb {
  const val VENDOR_ID = 0x1B3F // 6975, Generalplus Technology Inc.
  const val PRODUCT_ID = 0x8301 // 33537

  fun isCharmera(vendorId: Int, productId: Int): Boolean =
    vendorId == VENDOR_ID && productId == PRODUCT_ID
}
