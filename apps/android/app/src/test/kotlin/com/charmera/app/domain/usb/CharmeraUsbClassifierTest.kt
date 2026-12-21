package com.charmera.app.domain.usb

import org.junit.Assert.assertEquals
import org.junit.Test

class CharmeraUsbClassifierTest {

  @Test
  fun detectsVerifiedKodakCharmeraVidPid() {
    val device = UsbDeviceDescriptor(
      vendorId = 0x1B3F,
      productId = 0x8301,
      deviceName = "/dev/bus/usb/001/002",
      productName = "eEGENARPLUL-SSMC",
      interfaceClasses = listOf(0x08),
    )
    assertEquals(UsbDeviceMatch.KodakCharmera, CharmeraUsbClassifier.classify(device))
    assertEquals("0x1B3F:0x8301", CharmeraUsbClassifier.formatVidPid(device.vendorId, device.productId))
  }

  @Test
  fun detectsGenericMassStorageCardReaderFallback() {
    val reader = UsbDeviceDescriptor(
      vendorId = 0x05E3,
      productId = 0x0749,
      deviceName = "/dev/bus/usb/001/003",
      productName = "USB3.0 Card Reader",
      interfaceClasses = listOf(0x00, 0x08),
    )
    assertEquals(UsbDeviceMatch.MassStorageReader, CharmeraUsbClassifier.classify(reader))
  }

  @Test
  fun ignoresNonStorageUsbPeripherals() {
    val keyboard = UsbDeviceDescriptor(
      vendorId = 0x046D,
      productId = 0xC31C,
      deviceName = "/dev/bus/usb/001/004",
      productName = "USB Keyboard",
      interfaceClasses = listOf(0x03),
    )
    assertEquals(UsbDeviceMatch.Unsupported, CharmeraUsbClassifier.classify(keyboard))
  }
}
