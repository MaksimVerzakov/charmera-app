package com.charmera.app.data.usb

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbMassStorageBlockDeviceTest {

  private val disk = ByteArray(512 * 200) { (it / 512 + it).toByte() }

  @Test
  fun readsAcrossSeveralTransfers() {
    val device = device(FakeCamera(disk))
    val dest = ByteArray(512 * 100)

    assertEquals(dest.size, device.readBlocks(startLba = 3, blockCount = 100, dest = dest))

    assertArrayEquals(disk.copyOfRange(3 * 512, 103 * 512), dest)
  }

  @Test
  fun retriesAShortReadThatTheCameraReportedAsSuccessful() {
    val camera = FakeCamera(disk, shortReads = 1)
    val dest = ByteArray(1024)

    device(camera).readBlocks(startLba = 5, blockCount = 2, dest = dest)

    assertArrayEquals(disk.copyOfRange(5 * 512, 7 * 512), dest)
    assertEquals(1, camera.resets)
  }

  @Test
  fun failsWhenReadsStayShort() {
    val device = device(FakeCamera(disk, shortReads = 2))

    val error = assertThrows(IOException::class.java) {
      device.readBlocks(startLba = 5, blockCount = 2, dest = ByteArray(1024))
    }
    assertTrue(error.message.orEmpty().contains("Short USB read"))
  }

  @Test
  fun writesBlocksButNeverTheMasterBootRecord() {
    val camera = FakeCamera(disk.copyOf())
    val device = device(camera)

    device.writeBlocks(startLba = 9, blockCount = 1, src = ByteArray(512) { 7 })
    assertArrayEquals(ByteArray(512) { 7 }, camera.disk.copyOfRange(9 * 512, 10 * 512))

    assertThrows(IOException::class.java) { device.writeBlocks(startLba = 0, blockCount = 1, src = ByteArray(512)) }
    assertArrayEquals(disk.copyOf(512), camera.disk.copyOf(512))
  }

  private fun device(camera: FakeCamera) = UsbMassStorageBlockDevice(
    link = camera,
    blockSizeBytes = 512,
    blockCount = (camera.disk.size / 512).toLong(),
    inquiryLabel = "Test",
  )

  /** Speaks just enough Bulk-Only Transport for READ(10) and WRITE(10). */
  private class FakeCamera(
    val disk: ByteArray,
    private var shortReads: Int = 0,
  ) : UsbBulkLink {
    var resets = 0
      private set

    private var tag = 0
    private var writeOffset = 0
    private var writeRemaining = 0
    private var dataIn = ByteArray(0)
    private var dataInPosition = 0
    private var statusPending = false

    override fun send(buffer: ByteArray, length: Int): Int {
      if (writeRemaining > 0) {
        buffer.copyInto(disk, writeOffset, 0, length)
        writeOffset += length
        writeRemaining -= length
        return length
      }
      val command = ByteBuffer.wrap(buffer.copyOf(length))
      command.order(ByteOrder.LITTLE_ENDIAN)
      tag = command.getInt(4)
      command.order(ByteOrder.BIG_ENDIAN)
      val offset = command.getInt(17) * 512
      val byteCount = command.getShort(22) * 512
      statusPending = true
      dataInPosition = 0
      dataIn = ByteArray(0)
      when (command.get(15).toInt()) {
        0x28 -> {
          val sent = if (shortReads-- > 0) byteCount / 2 else byteCount
          dataIn = disk.copyOfRange(offset, offset + sent)
        }
        0x2A -> {
          writeOffset = offset
          writeRemaining = byteCount
        }
      }
      return length
    }

    override fun receive(buffer: ByteArray, length: Int): Int {
      if (dataInPosition < dataIn.size) {
        val n = minOf(length, dataIn.size - dataInPosition)
        dataIn.copyInto(buffer, 0, dataInPosition, dataInPosition + n)
        dataInPosition += n
        return n
      }
      if (length != 13) return 0 // nothing left although the host expects more data
      check(statusPending)
      statusPending = false
      ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN).putInt(0x53425355).putInt(tag).putInt(0).put(0)
      return 13
    }

    override fun clearSendHalt() = Unit
    override fun clearReceiveHalt() = Unit
    override fun resetRecovery() {
      resets++
    }
    override fun close() = Unit
  }
}
