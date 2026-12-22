package com.charmera.core.sync

import com.charmera.core.avi.ByteArrayByteSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ContentFingerprinterTest {

  @Test
  fun sha256MatchesNistFips180TestVectors() {
    assertEquals(
      "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      Sha256.hex(byteArrayOf()),
    )
    assertEquals(
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
      Sha256.hex("abc".encodeToByteArray()),
    )
    assertEquals(
      "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
      Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
    )
  }

  @Test
  fun fingerprintsDistinguishNewPhotoAtSameFilenameAndDetectLargeTailEdits() {
    val photo1 = ByteArray(200_000) { (it % 251).toByte() }
    val photo1Copy = photo1.copyOf()
    val photo2SameSize = photo1.copyOf().apply { this[size - 10] = (this[size - 10].toInt() xor 0xFF).toByte() }

    val fp1 = ContentFingerprinter.fingerprint(ByteArrayByteSource(photo1))
    val fp1Copy = ContentFingerprinter.fingerprint(ByteArrayByteSource(photo1Copy))
    val fp2 = ContentFingerprinter.fingerprint(ByteArrayByteSource(photo2SameSize))

    assertEquals(fp1, fp1Copy)
    assertNotEquals(fp1, fp2)
  }
}
