package com.charmera.core.fat32

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone

class Fat32FileSystemTest {

  private class InMemoryBlockDevice(
    private val image: ByteArray,
    override val blockSizeBytes: Int = 512,
  ) : ReadOnlyBlockDevice {
    override val blockCount: Long = (image.size / blockSizeBytes).toLong()

    override fun readBlocks(startLba: Long, blockCount: Int, dest: ByteArray, destOffset: Int): Int {
      val byteOffset = (startLba * blockSizeBytes).toInt()
      val len = blockCount * blockSizeBytes
      image.copyInto(dest, destinationOffset = destOffset, startIndex = byteOffset, endIndex = byteOffset + len)
      return len
    }
  }

  @Test
  fun mountsMbrFat32ScansDcimAndStreamsMultiClusterFiles() {
    val photoPayload = ByteArray(1200) { idx -> ((idx * 37) and 0xFF).toByte() } // Spans 3 clusters (512B/cluster)
    val videoPayload = ByteArray(700) { idx -> ((idx * 13 + 7) and 0xFF).toByte() } // Spans 2 clusters
    val img = buildSyntheticCharmeraFat32Image(photoPayload, videoPayload)

    val mountResult = Fat32FileSystem.mount(InMemoryBlockDevice(img))
    val fs = assertIs<Fat32MountResult.Success>(mountResult).fileSystem
    assertEquals("CHARMERA", fs.volumeLabel)

    val items = fs.scanCameraMedia(TimeZone.UTC)
    assertEquals(2, items.size)

    val photo = items.first { it.displayName == "PICT0000.jpg" }
    assertEquals("DCIM/PICT0000.jpg", photo.relativePath)
    assertEquals(photoPayload.size.toLong(), photo.sizeBytes)
    assertTrue(photo.lastModifiedEpochMs > 1_700_000_000_000L, "Expected valid 2026 DOS timestamp")

    val readPhoto = ByteArray(photoPayload.size)
    val photoSource = fs.openFile(photo)
    // Test split random-access reads across cluster boundaries
    assertEquals(400, photoSource.readAt(0L, readPhoto, 0, 400))
    assertEquals(800, photoSource.readAt(400L, readPhoto, 400, 800))
    assertContentEquals(photoPayload, readPhoto)

    val video = items.first { it.displayName == "MOVI0004.avi" }
    assertEquals("DCIM/MOVI0004.avi", video.relativePath)
    val readVideo = ByteArray(videoPayload.size)
    assertEquals(videoPayload.size, fs.openFile(video).readAt(0L, readVideo, 0, videoPayload.size))
    assertContentEquals(videoPayload, readVideo)
  }

  @Test
  fun rejectsCorruptBootSignatureCleanly() {
    val blank = ByteArray(512 * 16)
    val result = Fat32FileSystem.mount(InMemoryBlockDevice(blank))
    assertIs<Fat32MountResult.Failure>(result)
  }

  private fun buildSyntheticCharmeraFat32Image(
    photoBytes: ByteArray,
    videoBytes: ByteArray,
  ): ByteArray {
    val sectorSize = 512
    val partStartLba = 2
    val reservedSectors = 2
    val numFats = 1
    val sectorsPerFat = 2
    val totalPartSectors = 64
    val totalSectors = partStartLba + totalPartSectors
    val img = ByteArray(totalSectors * sectorSize)

    // 1. MBR at LBA 0 pointing partition 0 (type 0x0C FAT32 LBA) to LBA 2
    img[446 + 4] = 0x0C
    writeU32Le(img, 446 + 8, partStartLba.toLong())
    writeU32Le(img, 446 + 12, totalPartSectors.toLong())
    img[510] = 0x55
    img[511] = 0xAA.toByte()

    // 2. FAT32 VBR at LBA 2 (sectorsPerCluster = 1 -> 512 bytes/cluster for multi-cluster testing)
    val vbr = partStartLba * sectorSize
    writeU16Le(img, vbr + 11, sectorSize)
    img[vbr + 13] = 1 // sectorsPerCluster
    writeU16Le(img, vbr + 14, reservedSectors)
    img[vbr + 16] = numFats.toByte()
    writeU16Le(img, vbr + 17, 0) // rootEntryCount = 0 for FAT32
    writeU32Le(img, vbr + 32, totalPartSectors.toLong())
    writeU32Le(img, vbr + 36, sectorsPerFat.toLong())
    writeU32Le(img, vbr + 44, 2L) // rootCluster = 2
    "CHARMERA   ".encodeToByteArray().copyInto(img, vbr + 71)
    img[vbr + 510] = 0x55
    img[vbr + 511] = 0xAA.toByte()

    // 3. FAT table at LBA (partStartLba + reservedSectors) = LBA 4
    val fatBase = (partStartLba + reservedSectors) * sectorSize
    val dataBaseLba = partStartLba + reservedSectors + sectorsPerFat // LBA 6 (cluster 2)

    fun setFat(cluster: Int, value: Long) = writeU32Le(img, fatBase + cluster * 4, value)
    fun clusterOffset(cluster: Int): Int = (dataBaseLba + (cluster - 2)) * sectorSize

    setFat(0, 0x0FFFFFF8L)
    setFat(1, 0x0FFFFFFFL)
    setFat(2, 0x0FFFFFFFL) // Root dir (cluster 2)
    setFat(3, 0x0FFFFFFFL) // DCIM dir (cluster 3)
    // Photo chain: clusters 4 -> 5 -> 6
    setFat(4, 5L)
    setFat(5, 6L)
    setFat(6, 0x0FFFFFFFL)
    // Video chain: clusters 7 -> 8
    setFat(7, 8L)
    setFat(8, 0x0FFFFFFFL)

    // Root directory entry: DCIM (cluster 3)
    val rootOff = clusterOffset(2)
    writeShortDirEntry(
      img = img,
      offset = rootOff,
      name83 = "DCIM       ",
      attr = 0x10,
      ntFlags = 0x00,
      firstCluster = 3,
      sizeBytes = 0,
      dosDate = encodeDosDate(2026, 12, 21),
      dosTime = encodeDosTime(19, 12, 34),
    )

    // DCIM directory entries: PICT0000.jpg (cluster 4) and MOVI0004.avi (cluster 7)
    val dcimOff = clusterOffset(3)
    writeShortDirEntry(
      img = img,
      offset = dcimOff,
      name83 = "PICT0000JPG",
      attr = 0x20,
      ntFlags = 0x10, // lowercase extension -> PICT0000.jpg
      firstCluster = 4,
      sizeBytes = photoBytes.size,
      dosDate = encodeDosDate(2026, 12, 21),
      dosTime = encodeDosTime(19, 12, 34),
    )
    writeShortDirEntry(
      img = img,
      offset = dcimOff + 32,
      name83 = "MOVI0004AVI",
      attr = 0x20,
      ntFlags = 0x10, // lowercase extension -> MOVI0004.avi
      firstCluster = 7,
      sizeBytes = videoBytes.size,
      dosDate = encodeDosDate(2026, 12, 21),
      dosTime = encodeDosTime(19, 15, 0),
    )

    // Write file payloads across clusters
    photoBytes.copyInto(img, clusterOffset(4), 0, 512)
    photoBytes.copyInto(img, clusterOffset(5), 512, 1024)
    photoBytes.copyInto(img, clusterOffset(6), 1024, photoBytes.size)

    videoBytes.copyInto(img, clusterOffset(7), 0, 512)
    videoBytes.copyInto(img, clusterOffset(8), 512, videoBytes.size)

    return img
  }

  private fun writeShortDirEntry(
    img: ByteArray,
    offset: Int,
    name83: String,
    attr: Int,
    ntFlags: Int,
    firstCluster: Int,
    sizeBytes: Int,
    dosDate: Int,
    dosTime: Int,
  ) {
    name83.encodeToByteArray().copyInto(img, offset)
    img[offset + 11] = attr.toByte()
    img[offset + 12] = ntFlags.toByte()
    writeU16Le(img, offset + 14, dosTime)
    writeU16Le(img, offset + 16, dosDate)
    writeU16Le(img, offset + 20, (firstCluster ushr 16) and 0xFFFF)
    writeU16Le(img, offset + 22, dosTime)
    writeU16Le(img, offset + 24, dosDate)
    writeU16Le(img, offset + 26, firstCluster and 0xFFFF)
    writeU32Le(img, offset + 28, sizeBytes.toLong())
  }

  private fun encodeDosDate(year: Int, month: Int, day: Int): Int =
    (((year - 1980) and 0x7F) shl 9) or ((month and 0x0F) shl 5) or (day and 0x1F)

  private fun encodeDosTime(hour: Int, minute: Int, second: Int): Int =
    ((hour and 0x1F) shl 11) or ((minute and 0x3F) shl 5) or ((second / 2) and 0x1F)

  private fun writeU16Le(buf: ByteArray, offset: Int, value: Int) {
    buf[offset] = (value and 0xFF).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
  }

  private fun writeU32Le(buf: ByteArray, offset: Int, value: Long) {
    buf[offset] = (value and 0xFFL).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
    buf[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
    buf[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
  }
}
