package com.charmera.app.simulated

import com.charmera.app.data.usb.UsbBulkLink
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The camera's end of the USB cable: answers Bulk-Only Transport SCSI commands from a card image. */
internal class SimulatedUsbLink(
  cardFile: File,
  private val faults: SimulatedFaults,
  private val isPluggedIn: () -> Boolean,
  private val unplug: () -> Unit,
) : UsbBulkLink {
  private val card = RandomAccessFile(cardFile, "rw")

  private var tag = 0
  private var status = STATUS_PASSED
  private var statusPending = false
  private var reply = ByteArray(0)
  private var replyPosition = 0
  private var writeOffset = 0L
  private var writeRemaining = 0
  private var bytesRead = 0L

  /** Like the real camera, the first TEST UNIT READY after plugging in fails. */
  private var reportedReady = false

  override fun send(buffer: ByteArray, length: Int): Int {
    if (!isPluggedIn()) return -1
    if (writeRemaining > 0) {
      card.seek(writeOffset)
      card.write(buffer, 0, length)
      writeOffset += length
      writeRemaining -= length
      return length
    }
    val command = ByteBuffer.wrap(buffer, 0, length)
    check(length == CBW_BYTES && command.order(ByteOrder.LITTLE_ENDIAN).getInt(0) == CBW_SIGNATURE) { "Not a command" }
    tag = command.getInt(4)
    command.order(ByteOrder.BIG_ENDIAN)
    reply = ByteArray(0)
    replyPosition = 0
    status = STATUS_PASSED
    statusPending = true
    val offset = (command.getInt(CDB + 2).toLong() and 0xFFFFFFFFL) * SimulatedCard.SECTOR_BYTES
    val byteCount = (command.getShort(CDB + 7).toInt() and 0xFFFF) * SimulatedCard.SECTOR_BYTES
    when (command.get(CDB).toInt() and 0xFF) {
      TEST_UNIT_READY -> {
        if (!reportedReady) status = STATUS_FAILED
        reportedReady = true
      }
      REQUEST_SENSE -> reply = ByteArray(18)
      INQUIRY -> reply = ByteArray(36).also { "SimulatdCharmera".encodeToByteArray().copyInto(it, 8) }
      READ_CAPACITY -> reply = ByteBuffer.allocate(8)
        .putInt((card.length() / SimulatedCard.SECTOR_BYTES - 1).toInt())
        .putInt(SimulatedCard.SECTOR_BYTES)
        .array()
      READ -> reply = read(offset, byteCount) ?: return -1
      WRITE -> {
        writeOffset = offset
        writeRemaining = byteCount
      }
      SYNCHRONIZE_CACHE -> card.fd.sync()
      else -> status = STATUS_FAILED
    }
    return length
  }

  private fun read(offset: Long, byteCount: Int): ByteArray? {
    bytesRead += byteCount
    if (faults.unplugAfterBytes != null && bytesRead > faults.unplugAfterBytes) {
      unplug()
      return null
    }
    faults.bytesPerSecond?.let { Thread.sleep(byteCount * 1000L / it) }
    return ByteArray(byteCount).also {
      card.seek(offset)
      card.readFully(it)
    }
  }

  override fun receive(buffer: ByteArray, length: Int): Int {
    if (!isPluggedIn()) return -1
    if (replyPosition < reply.size) {
      val count = minOf(length, reply.size - replyPosition)
      reply.copyInto(buffer, 0, replyPosition, replyPosition + count)
      replyPosition += count
      return count
    }
    if (!statusPending || length < CSW_BYTES) return -1
    statusPending = false
    ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
      .putInt(CSW_SIGNATURE).putInt(tag).putInt(0).put(status)
    return CSW_BYTES
  }

  override fun clearSendHalt() = Unit

  override fun clearReceiveHalt() = Unit

  override fun resetRecovery() {
    statusPending = false
    writeRemaining = 0
    reply = ByteArray(0)
  }

  override fun close() = card.close()

  private companion object {
    const val CBW_SIGNATURE = 0x43425355
    const val CBW_BYTES = 31
    const val CSW_SIGNATURE = 0x53425355
    const val CSW_BYTES = 13
    const val CDB = 15
    const val STATUS_PASSED: Byte = 0
    const val STATUS_FAILED: Byte = 1

    const val TEST_UNIT_READY = 0x00
    const val REQUEST_SENSE = 0x03
    const val INQUIRY = 0x12
    const val READ_CAPACITY = 0x25
    const val READ = 0x28
    const val WRITE = 0x2A
    const val SYNCHRONIZE_CACHE = 0x35
  }
}
