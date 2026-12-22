package com.charmera.app.data.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.charmera.core.fat32.WritableBlockDevice
import java.io.Closeable
import java.io.IOException

/**
 * USB Mass Storage Bulk-Only Transport (BOT) SCSI block driver (SECURITY.md §1).
 *
 * Normal browsing and one-way sync use only read-only opcodes (`INQUIRY`, `TEST UNIT READY`,
 * `REQUEST SENSE`, `READ CAPACITY (10)`, `READ (10)`). Bounded `WRITE (10)` (`0x2A`) and
 * `SYNCHRONIZE CACHE (10)` (`0x35`) are invoked exclusively by user-confirmed cleanup of
 * already-synced FAT32 files and refuse LBA 0 (MBR) writes.
 */
class UsbMassStorageBlockDevice private constructor(
  private val connection: UsbDeviceConnection,
  private val usbInterface: UsbInterface,
  private val bulkIn: UsbEndpoint,
  private val bulkOut: UsbEndpoint,
  override val blockSizeBytes: Int,
  override val blockCount: Long,
  val inquiryLabel: String,
) : WritableBlockDevice, Closeable {

  private var tagCounter: Int = 1
  private var closed: Boolean = false

  @Synchronized
  override fun readBlocks(
    startLba: Long,
    blockCount: Int,
    dest: ByteArray,
    destOffset: Int,
  ): Int {
    if (closed) throw IOException("USB camera connection closed.")
    if (blockCount <= 0) return 0
    if (startLba < 0L || startLba + blockCount.toLong() > this.blockCount) {
      throw IOException("Requested LBA range [$startLba, ${startLba + blockCount}) out of bounds (${this.blockCount}).")
    }

    var remainingBlocks = blockCount
    var currentLba = startLba
    var currentOffset = destOffset
    var totalRead = 0

    while (remainingBlocks > 0) {
      val chunkBlocks = remainingBlocks.coerceAtMost(MAX_BLOCKS_PER_TRANSFER)
      val chunkBytes = chunkBlocks * blockSizeBytes

      val cdb = ByteArray(10)
      cdb[0] = SCSI_OP_READ_10.toByte()
      writeBe32(cdb, 2, currentLba)
      writeBe16(cdb, 7, chunkBlocks)

      val bytesRead = executeScsiReadWithRetry(
        cdb = cdb,
        dest = dest,
        destOffset = currentOffset,
        expectedBytes = chunkBytes,
      )
      totalRead += bytesRead
      currentLba += chunkBlocks.toLong()
      currentOffset += bytesRead
      remainingBlocks -= chunkBlocks
    }

    return totalRead
  }

  @Synchronized
  override fun writeBlocks(
    startLba: Long,
    blockCount: Int,
    src: ByteArray,
    srcOffset: Int,
  ) {
    if (closed) throw IOException("USB camera connection closed.")
    if (blockCount <= 0) return
    if (startLba <= 0L) {
      throw IOException("SECURITY.md §1: Refusing to write protected MBR block LBA $startLba.")
    }
    if (startLba + blockCount.toLong() > this.blockCount) {
      throw IOException("Requested write LBA range [$startLba, ${startLba + blockCount}) out of bounds (${this.blockCount}).")
    }

    var remainingBlocks = blockCount
    var currentLba = startLba
    var currentOffset = srcOffset

    while (remainingBlocks > 0) {
      val chunkBlocks = remainingBlocks.coerceAtMost(MAX_WRITE_BLOCKS_PER_TRANSFER)
      val chunkBytes = chunkBlocks * blockSizeBytes

      val cdb = ByteArray(10)
      cdb[0] = SCSI_OP_WRITE_10.toByte()
      writeBe32(cdb, 2, currentLba)
      writeBe16(cdb, 7, chunkBlocks)

      executeScsiWriteWithRetry(
        cdb = cdb,
        src = src,
        srcOffset = currentOffset,
        totalBytes = chunkBytes,
      )
      currentLba += chunkBlocks.toLong()
      currentOffset += chunkBytes
      remainingBlocks -= chunkBlocks
    }
  }

  @Synchronized
  override fun flush() {
    if (closed) return
    // Best-effort SYNCHRONIZE CACHE (10); some Generalplus bridges ignore it cleanly.
    val syncCdb = ByteArray(10).apply { this[0] = SCSI_OP_SYNCHRONIZE_CACHE_10.toByte() }
    runCatching { executeScsiRead(syncCdb, ByteArray(0), 0, 0) }
  }

  private fun executeScsiWriteWithRetry(
    cdb: ByteArray,
    src: ByteArray,
    srcOffset: Int,
    totalBytes: Int,
  ) {
    var lastErr: Throwable? = null
    for (attempt in 0 until 2) {
      try {
        executeScsiWrite(cdb, src, srcOffset, totalBytes)
        return
      } catch (t: Throwable) {
        lastErr = t
        if (attempt == 0) {
          performBotResetRecovery()
        }
      }
    }
    throw IOException("USB SCSI write failed: ${lastErr?.message}", lastErr)
  }

  private fun executeScsiWrite(
    cdb: ByteArray,
    src: ByteArray,
    srcOffset: Int,
    totalBytes: Int,
  ) {
    val tag = ++tagCounter
    val cbw = buildCbw(tag = tag, dataLength = totalBytes, directionIn = false, cdb = cdb)

    val sentCbw = connection.bulkTransfer(bulkOut, cbw, cbw.size, USB_TIMEOUT_MS)
    if (sentCbw != cbw.size) {
      throw IOException("USB write CBW send failed ($sentCbw/${cbw.size})")
    }

    var written = 0
    if (totalBytes > 0) {
      val chunkBuf = ByteArray(totalBytes.coerceAtMost(MAX_BULK_CHUNK_BYTES))
      while (written < totalBytes) {
        val toSend = (totalBytes - written).coerceAtMost(chunkBuf.size)
        src.copyInto(chunkBuf, destinationOffset = 0, startIndex = srcOffset + written, endIndex = srcOffset + written + toSend)
        val n = connection.bulkTransfer(bulkOut, chunkBuf, toSend, USB_TIMEOUT_MS)
        if (n < 0) {
          clearEndpointHalt(bulkOut)
          throw IOException("USB bulk OUT write stalled at $written/$totalBytes")
        }
        if (n == 0) throw IOException("USB bulk OUT write returned 0 bytes")
        written += n
      }
    }

    val csw = readCsw(tag)
    val status = csw[12].toInt() and 0xFF
    if (status == CSW_STATUS_PHASE_ERROR) {
      performBotResetRecovery()
      throw IOException("USB BOT write phase error")
    }
    if (status != CSW_STATUS_PASSED) {
      throw ScsiCheckConditionException("SCSI write status=$status")
    }
  }

  private fun executeScsiReadWithRetry(
    cdb: ByteArray,
    dest: ByteArray,
    destOffset: Int,
    expectedBytes: Int,
  ): Int {
    var lastErr: Throwable? = null
    for (attempt in 0 until 2) {
      try {
        return executeScsiRead(cdb, dest, destOffset, expectedBytes)
      } catch (t: Throwable) {
        lastErr = t
        if (attempt == 0) {
          performBotResetRecovery()
        }
      }
    }
    throw IOException("USB SCSI read failed: ${lastErr?.message}", lastErr)
  }

  private fun executeScsiRead(
    cdb: ByteArray,
    dest: ByteArray,
    destOffset: Int,
    expectedBytes: Int,
  ): Int {
    val tag = ++tagCounter
    val cbw = buildCbw(tag = tag, dataLength = expectedBytes, directionIn = true, cdb = cdb)

    val sent = connection.bulkTransfer(bulkOut, cbw, cbw.size, USB_TIMEOUT_MS)
    if (sent != cbw.size) {
      throw IOException("USB CBW send failed ($sent/${cbw.size})")
    }

    var totalRead = 0
    if (expectedBytes > 0) {
      val transferBuf = ByteArray(expectedBytes.coerceAtMost(MAX_BULK_CHUNK_BYTES))
      while (totalRead < expectedBytes) {
        val toRead = (expectedBytes - totalRead).coerceAtMost(transferBuf.size)
        val n = connection.bulkTransfer(bulkIn, transferBuf, toRead, USB_TIMEOUT_MS)
        if (n < 0) {
          clearEndpointHalt(bulkIn)
          break
        }
        if (n == 0) break
        transferBuf.copyInto(dest, destinationOffset = destOffset + totalRead, startIndex = 0, endIndex = n)
        totalRead += n
      }
    }

    val csw = readCsw(tag)
    val status = csw[12].toInt() and 0xFF
    if (status == CSW_STATUS_PHASE_ERROR) {
      performBotResetRecovery()
      throw IOException("USB BOT phase error")
    }
    if (status != CSW_STATUS_PASSED) {
      throw ScsiCheckConditionException("SCSI status=$status")
    }
    return totalRead
  }

  private fun readCsw(expectedTag: Int): ByteArray {
    val csw = ByteArray(13)
    var n = connection.bulkTransfer(bulkIn, csw, csw.size, USB_TIMEOUT_MS)
    if (n < 0) {
      clearEndpointHalt(bulkIn)
      n = connection.bulkTransfer(bulkIn, csw, csw.size, USB_TIMEOUT_MS)
    }
    if (n != 13) {
      throw IOException("Short USB CSW response ($n/13)")
    }
    val sig = readLe32(csw, 0)
    val tag = readLe32(csw, 4)
    if (sig != CSW_SIGNATURE || tag != expectedTag) {
      throw IOException("Invalid CSW header (sig=0x${sig.toString(16)}, tag=$tag vs $expectedTag)")
    }
    return csw
  }

  private fun clearEndpointHalt(endpoint: UsbEndpoint) {
    connection.controlTransfer(
      0x02, // Host-to-device, Standard, Endpoint
      0x01, // CLEAR_FEATURE
      0x00, // ENDPOINT_HALT
      endpoint.address,
      null,
      0,
      USB_TIMEOUT_MS,
    )
  }

  private fun performBotResetRecovery() {
    runCatching {
      connection.controlTransfer(
        0x21, // Host-to-device, Class, Interface
        0xFF, // Bulk-Only Mass Storage Reset
        0,
        usbInterface.id,
        null,
        0,
        USB_TIMEOUT_MS,
      )
      clearEndpointHalt(bulkIn)
      clearEndpointHalt(bulkOut)
    }
  }

  @Synchronized
  override fun close() {
    if (closed) return
    closed = true
    runCatching { connection.releaseInterface(usbInterface) }
    runCatching { connection.close() }
  }

  private class ScsiCheckConditionException(message: String) : IOException(message)

  companion object {
    private const val USB_CLASS_MASS_STORAGE = 0x08
    private const val USB_PROTOCOL_BULK_ONLY = 0x50

    private const val CBW_SIGNATURE = 0x43425355
    private const val CSW_SIGNATURE = 0x53425355
    private const val CSW_STATUS_PASSED = 0x00
    private const val CSW_STATUS_PHASE_ERROR = 0x02

    // SCSI opcodes (read-only + bounded WRITE(10) / SYNCHRONIZE CACHE(10) for user-confirmed cleanup)
    private const val SCSI_OP_TEST_UNIT_READY = 0x00
    private const val SCSI_OP_REQUEST_SENSE = 0x03
    private const val SCSI_OP_INQUIRY = 0x12
    private const val SCSI_OP_READ_CAPACITY_10 = 0x25
    private const val SCSI_OP_READ_10 = 0x28
    private const val SCSI_OP_WRITE_10 = 0x2A
    private const val SCSI_OP_SYNCHRONIZE_CACHE_10 = 0x35

    private const val USB_TIMEOUT_MS = 5_000
    private const val MAX_BLOCKS_PER_TRANSFER = 64 // 32 KB per SCSI READ(10) for Generalplus stability
    private const val MAX_WRITE_BLOCKS_PER_TRANSFER = 32 // 16 KB per SCSI WRITE(10)
    private const val MAX_BULK_CHUNK_BYTES = 16 * 1024

    fun openReadOnly(
      usbManager: UsbManager,
      device: UsbDevice,
    ): Result<UsbMassStorageBlockDevice> = runCatching {
      val (usbInterface, bulkIn, bulkOut) = findBulkMassStorageInterface(device)
        ?: error("USB device does not expose a Bulk-Only Mass Storage interface.")

      val connection = usbManager.openDevice(device)
        ?: error("Unable to open USB device connection (check USB permission).")

      if (!connection.claimInterface(usbInterface, true)) {
        connection.close()
        error("Unable to claim USB Mass Storage interface.")
      }

      val temp = UsbMassStorageBlockDevice(
        connection = connection,
        usbInterface = usbInterface,
        bulkIn = bulkIn,
        bulkOut = bulkOut,
        blockSizeBytes = 512,
        blockCount = 1L,
        inquiryLabel = device.productName ?: "Charmera",
      )

      try {
        // 1. INQUIRY (36 bytes)
        val inquiryBuf = ByteArray(36)
        val inquiryCdb = byteArrayOf(SCSI_OP_INQUIRY.toByte(), 0, 0, 0, 36, 0)
        runCatching { temp.executeScsiRead(inquiryCdb, inquiryBuf, 0, 36) }
        val productStr = buildString {
          for (i in 16 until 32) {
            val ch = inquiryBuf[i].toInt() and 0xFF
            if (ch in 0x20..0x7E) append(ch.toChar())
          }
        }.trim().ifBlank { device.productName ?: "Charmera" }

        // 2. TEST UNIT READY loop (handles initial UNIT ATTENTION on Generalplus Charmera bridges)
        val turCdb = ByteArray(6).apply { this[0] = SCSI_OP_TEST_UNIT_READY.toByte() }
        val senseCdb = byteArrayOf(SCSI_OP_REQUEST_SENSE.toByte(), 0, 0, 0, 18, 0)
        val senseBuf = ByteArray(18)
        var ready = false
        for (attempt in 0 until 6) {
          try {
            temp.executeScsiRead(turCdb, ByteArray(0), 0, 0)
            ready = true
            break
          } catch (_: ScsiCheckConditionException) {
            runCatching { temp.executeScsiRead(senseCdb, senseBuf, 0, 18) }
            Thread.sleep(150)
          } catch (_: IOException) {
            temp.performBotResetRecovery()
            Thread.sleep(200)
          }
        }
        if (!ready) {
          error("Camera storage did not report ready (is a microSD card inserted in Charmera?).")
        }

        // 3. READ CAPACITY (10) (8 bytes: lastLba BE32 + blockSize BE32)
        val capBuf = ByteArray(8)
        val capCdb = ByteArray(10).apply { this[0] = SCSI_OP_READ_CAPACITY_10.toByte() }
        val capRead = temp.executeScsiReadWithRetry(capCdb, capBuf, 0, 8)
        if (capRead < 8) error("Short READ CAPACITY response ($capRead bytes).")

        val lastLba = readBe32Unsigned(capBuf, 0)
        val blockSize = readBe32Unsigned(capBuf, 4).toInt()
        if (blockSize !in setOf(512, 1024, 2048, 4096) || lastLba <= 0L) {
          error("Unexpected USB storage geometry (lastLba=$lastLba, blockSize=$blockSize).")
        }

        UsbMassStorageBlockDevice(
          connection = connection,
          usbInterface = usbInterface,
          bulkIn = bulkIn,
          bulkOut = bulkOut,
          blockSizeBytes = blockSize,
          blockCount = lastLba + 1L,
          inquiryLabel = productStr,
        )
      } catch (t: Throwable) {
        temp.close()
        throw t
      }
    }

    private fun findBulkMassStorageInterface(
      device: UsbDevice,
    ): Triple<UsbInterface, UsbEndpoint, UsbEndpoint>? {
      for (i in 0 until device.interfaceCount) {
        val intf = device.getInterface(i)
        if (intf.interfaceClass != USB_CLASS_MASS_STORAGE) continue
        if (intf.interfaceProtocol != USB_PROTOCOL_BULK_ONLY) continue

        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null
        for (e in 0 until intf.endpointCount) {
          val ep = intf.getEndpoint(e)
          if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
            if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep
            if (ep.direction == UsbConstants.USB_DIR_OUT) epOut = ep
          }
        }
        if (epIn != null && epOut != null) {
          return Triple(intf, epIn, epOut)
        }
      }
      return null
    }

    private fun buildCbw(
      tag: Int,
      dataLength: Int,
      directionIn: Boolean,
      cdb: ByteArray,
    ): ByteArray {
      val cbw = ByteArray(31)
      writeLe32(cbw, 0, CBW_SIGNATURE)
      writeLe32(cbw, 4, tag)
      writeLe32(cbw, 8, dataLength)
      cbw[12] = if (directionIn) 0x80.toByte() else 0x00
      cbw[13] = 0 // LUN 0
      cbw[14] = cdb.size.coerceAtMost(16).toByte()
      cdb.copyInto(cbw, destinationOffset = 15, startIndex = 0, endIndex = cdb.size.coerceAtMost(16))
      return cbw
    }

    private fun writeLe32(buf: ByteArray, offset: Int, value: Int) {
      buf[offset] = (value and 0xFF).toByte()
      buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
      buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
      buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readLe32(buf: ByteArray, offset: Int): Int =
      (buf[offset].toInt() and 0xFF) or
        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
        ((buf[offset + 2].toInt() and 0xFF) shl 16) or
        ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun writeBe16(buf: ByteArray, offset: Int, value: Int) {
      buf[offset] = ((value ushr 8) and 0xFF).toByte()
      buf[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeBe32(buf: ByteArray, offset: Int, value: Long) {
      buf[offset] = ((value ushr 24) and 0xFFL).toByte()
      buf[offset + 1] = ((value ushr 16) and 0xFFL).toByte()
      buf[offset + 2] = ((value ushr 8) and 0xFFL).toByte()
      buf[offset + 3] = (value and 0xFFL).toByte()
    }

    private fun readBe32Unsigned(buf: ByteArray, offset: Int): Long =
      ((buf[offset].toLong() and 0xFFL) shl 24) or
        ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
        ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
        (buf[offset + 3].toLong() and 0xFFL)
  }
}
