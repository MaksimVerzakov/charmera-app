package com.charmera.core.usb

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CharmeraUsbTest {

  @Test
  fun recognisesTheCharmera() {
    assertTrue(CharmeraUsb.isCharmera(vendorId = 0x1B3F, productId = 0x8301))
  }

  @Test
  fun ignoresCardReaders() {
    assertFalse(CharmeraUsb.isCharmera(vendorId = 0x05E3, productId = 0x0749))
  }

  @Test
  fun ignoresOtherDevicesWithTheSameChipMaker() {
    assertFalse(CharmeraUsb.isCharmera(vendorId = 0x1B3F, productId = 0x0C52))
  }

  @Test
  fun ignoresTheSameProductIdFromAnotherMaker() {
    assertFalse(CharmeraUsb.isCharmera(vendorId = 0x046D, productId = 0x8301))
  }
}
