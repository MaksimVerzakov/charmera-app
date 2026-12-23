package com.charmera.core.exfat

import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.fat32.CameraFileEntry
import com.charmera.core.fat32.CameraFileSystem
import com.charmera.core.fat32.CameraMountResult
import com.charmera.core.fat32.Fat32DeleteResult
import com.charmera.core.fat32.WritableBlockDevice
import com.charmera.core.fat32.mountCameraCard
import com.charmera.core.forEachDamagedCopy
import com.charmera.core.sync.ContentFingerprinter
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ExFatFileSystemTest {
  private val photo = ByteArray(1200) { (it * 7).toByte() }
  private val video = ByteArray(2000) { (it * 13).toByte() }

  @Test
  fun listsAndReadsContiguousAndScatteredFiles() {
    val fs = mount(card())
    val files = fs.scanCameraMedia(TimeZone.UTC)

    assertEquals(
      listOf("DCIM/PICT0000.jpg", "DCIM/A long name for a video 0004.avi"),
      files.map { it.relativePath },
    )
    assertEquals(listOf(1200L, 2000L), files.map { it.sizeBytes })
    assertContentEquals(photo, fs.openFile(files[0]).readAll())
    assertContentEquals(video, fs.openFile(files[1]).readAll())
    assertEquals("CHARMERA", fs.volumeLabel)
  }

  @Test
  fun readsTheCaptureTimeAsLocalTimeAndIgnoresTheUtcOffset() {
    val zone = TimeZone.of("Pacific/Auckland")
    val expected = LocalDateTime(2026, 12, 24, 10, 30, 8).toInstant(zone).toEpochMilliseconds()

    assertTrue(mount(card()).scanCameraMedia(zone).all { it.lastModifiedEpochMs == expected })
  }

  @Test
  fun findsExFatWithoutAPartitionTable() {
    val withoutMbr = card().let { it.copyOfRange(PARTITION_LBA * SECTOR, it.size) }
    assertEquals(2, mount(withoutMbr).scanCameraMedia(TimeZone.UTC).size)
  }

  @Test
  fun reportsUsedSpaceFromTheAllocationBitmap() {
    val stats = mount(card()).readStorageStats()
    assertEquals(CLUSTERS * CLUSTER.toLong(), stats.totalBytes)
    assertEquals(12L * CLUSTER, stats.usedBytes)
    assertEquals(stats.totalBytes - stats.usedBytes, stats.freeBytes)
  }

  @Test
  fun readsBytesThatWereReservedButNeverWrittenAsZeros() {
    val img = card()
    writeU64(img, PHOTO_SLOT + 32 + 8, 700)
    val fs = mount(img)

    val expected = photo.copyOf(700).copyOf(1200)
    assertContentEquals(expected, fs.openFile(fs.scanCameraMedia(TimeZone.UTC).first()).readAll())
  }

  @Test
  fun deletesAFileAndFreesOnlyItsClusters() {
    for ((index, clusters) in mapOf(0 to listOf(5, 6, 7), 1 to listOf(8, 10, 12, 14))) {
      val img = card()
      val expected = img.copyOf()
      val fs = mount(img)
      val files = fs.scanCameraMedia(TimeZone.UTC)
      val target = files[index] as ExFatFileEntry
      for (slot in target.slots) {
        val at = slot.lba.toInt() * SECTOR + slot.byteOffset
        expected[at] = (expected[at].toInt() and 0x7F).toByte()
      }
      for (cluster in clusters) setUsed(expected, cluster, false)

      assertEquals(Fat32DeleteResult.Deleted(clusters.size), fs.deleteFile(target))

      assertContentEquals(expected, img)
      assertEquals(listOf(files[1 - index].displayName), fs.scanCameraMedia(TimeZone.UTC).map { it.displayName })
      assertEquals((12L - clusters.size) * CLUSTER, fs.readStorageStats().usedBytes)
    }
  }

  @Test
  fun deleteLeavesTheCardUntouchedWhenAnythingIsUnexpected() {
    val stream = PHOTO_SLOT + 32
    val changes = mapOf<String, (ByteArray) -> Unit>(
      "already deleted" to { it[PHOTO_SLOT] = 0x05 },
      "another name" to { it[PHOTO_SLOT + 64 + 2] = 'X'.code.toByte(); fixChecksum(it, PHOTO_SLOT) },
      "another first cluster" to { writeU32(it, stream + 20, 20); fixChecksum(it, PHOTO_SLOT) },
      "another size" to { writeU64(it, stream + 24, 1201); fixChecksum(it, PHOTO_SLOT) },
      "a wrong checksum" to { it[PHOTO_SLOT + 2] = (it[PHOTO_SLOT + 2] + 1).toByte() },
      "clusters that are already free" to { setUsed(it, 6, false) },
    )
    for ((name, change) in changes) {
      val img = card()
      val fs = mount(img)
      val photo = fs.scanCameraMedia(TimeZone.UTC).first()
      change(img)
      assertDeleteFailsWithoutWriting(fs, photo, img, name)
    }
  }

  @Test
  fun deleteRefusesFilesWithDamagedClusterRecords() {
    // The video's chain ends early, loops, runs on, or enters the root folder.
    for ((at, next) in listOf(8 to 0xFFFFFFFFL, 14 to 8L, 14 to 20L, 12 to 3L)) {
      val img = card()
      writeU32(img, FAT_AT + at * 4, next)
      val fs = mount(img)
      assertDeleteFailsWithoutWriting(fs, fs.scanCameraMedia(TimeZone.UTC).last(), img, "cluster $at to $next")
    }
  }

  private fun assertDeleteFailsWithoutWriting(fs: CameraFileSystem, file: CameraFileEntry, img: ByteArray, name: String) {
    val before = img.copyOf()
    assertIs<Fat32DeleteResult.Failed>(fs.deleteFile(file), name)
    assertContentEquals(before, img, name)
  }

  @Test
  fun skipsDeletedFiles() {
    val img = card()
    // Deleting clears the top bit of each of the file's three slots.
    for (slot in 0 until 3) img[PHOTO_SLOT + slot * 32] = (img[PHOTO_SLOT + slot * 32].toInt() and 0x7F).toByte()
    assertEquals(listOf("A long name for a video 0004.avi"), mount(img).scanCameraMedia(TimeZone.UTC).map { it.displayName })
  }

  @Test
  fun aFileWithABrokenOrLoopingChainReadsShort() {
    for (next in listOf(0xFFFFFFFFL, 8L, 5_000L, 0L)) {
      val img = card()
      writeU32(img, FAT_AT + 8 * 4, next) // the video's chain is 8, 10, 12, 14
      val fs = mount(img)
      val source = fs.openFile(fs.scanCameraMedia(TimeZone.UTC).last())

      assertEquals(CLUSTER, source.readAt(0L, ByteArray(2000), 0, 2000), "next cluster $next")
      assertFailsWith<IllegalStateException> { ContentFingerprinter.fingerprint(source) }
    }
  }

  @Test
  fun aFileThatRunsPastTheEndOfTheCardReadsShort() {
    val img = card()
    writeU64(img, PHOTO_SLOT + 32 + 8, Long.MAX_VALUE)
    writeU64(img, PHOTO_SLOT + 32 + 24, Long.MAX_VALUE)
    val fs = mount(img)
    val entry = fs.scanCameraMedia(TimeZone.UTC).first()
    val buffer = ByteArray(CLUSTERS * CLUSTER * 2)

    assertEquals((CLUSTERS - 3) * CLUSTER, fs.openFile(entry).readAt(0L, buffer, 0, buffer.size))
  }

  @Test
  fun refusesImpossibleCardGeometry() {
    val boot = PARTITION_LBA * SECTOR
    val changes = mapOf<String, (ByteArray) -> Unit>(
      "sector size" to { it[boot + 108] = 12 },
      "cluster size" to { it[boot + 109] = 40 },
      "no FAT" to { it[boot + 110] = 0 },
      "data area inside the FAT" to { writeU32(it, boot + 88, 24) },
      "more clusters than the card holds" to { writeU32(it, boot + 92, 0xFFFFFFFFL) },
      "root folder outside the card" to { writeU32(it, boot + 96, 9_999) },
    )
    for ((name, change) in changes) {
      val result = mountCameraCard(Card(card().also(change)))
      assertTrue(assertIs<CameraMountResult.Failure>(result, name).reason.contains("damaged"), name)
    }
  }

  @Test
  fun damagedCardsNeverCrashOrHangTheReader() {
    forEachDamagedCopy(card()) { damaged ->
      if (damaged.size < SECTOR) return@forEachDamagedCopy
      try {
        val mounted = mountCameraCard(Card(damaged))
        if (mounted is CameraMountResult.Success) {
          val fs = mounted.fileSystem
          fs.volumeLabel
          fs.readStorageStats()
          val buffer = ByteArray(4096)
          fs.scanCameraMedia(TimeZone.UTC).forEach {
            fs.openFile(it).readAt(0L, buffer, 0, buffer.size)
            fs.deleteFile(it)
          }
        }
      } catch (_: IllegalStateException) {
        // A block that can't be read is reported this way. Anything else is a bug.
      }
    }
  }

  private fun mount(image: ByteArray): CameraFileSystem =
    assertIs<CameraMountResult.Success>(mountCameraCard(Card(image))).fileSystem

  private fun RandomAccessByteSource.readAll(): ByteArray {
    // Odd-sized pieces, so that reads start and end inside sectors.
    val out = ByteArray(sizeBytes.toInt())
    var position = 0
    while (position < out.size) {
      val read = readAt(position.toLong(), out, position, minOf(333, out.size - position))
      check(read > 0) { "Read stopped at $position" }
      position += read
    }
    return out
  }

  /** Like a real card: blocks outside it can't be read, but asking for them is not a crash. */
  private class Card(private val image: ByteArray) : WritableBlockDevice {
    override val blockSizeBytes: Int = SECTOR
    override val blockCount: Long = (image.size / SECTOR).toLong()

    override fun readBlocks(startLba: Long, blockCount: Int, dest: ByteArray, destOffset: Int): Int {
      if (startLba !in 0 until this.blockCount) return 0
      val blocks = minOf(blockCount.toLong(), this.blockCount - startLba).toInt()
      val start = startLba.toInt() * SECTOR
      image.copyInto(dest, destOffset, start, start + blocks * SECTOR)
      return blocks * SECTOR
    }

    override fun writeBlocks(startLba: Long, blockCount: Int, src: ByteArray, srcOffset: Int) {
      if (startLba < PARTITION_LBA + HEAP_OFFSET && image.size == CARD_BYTES) {
        throw AssertionError("Only folders and the allocation bitmap may be written, not block $startLba")
      }
      src.copyInto(image, startLba.toInt() * SECTOR, srcOffset, srcOffset + blockCount * SECTOR)
    }
  }

  /**
   * An MBR card with one exFAT partition. Clusters: 2 bitmap, 3 root folder, 4 DCIM, 5 to 7 the photo
   * (contiguous, with nothing in the FAT), and 8, 10, 12, 14 the video.
   */
  private fun card(): ByteArray {
    val img = ByteArray((PARTITION_LBA + HEAP_OFFSET + CLUSTERS) * SECTOR)
    img[446 + 4] = 0x07
    writeU32(img, 446 + 8, PARTITION_LBA.toLong())
    writeU32(img, 446 + 12, (HEAP_OFFSET + CLUSTERS).toLong())
    writeSignature(img, 0)

    val boot = PARTITION_LBA * SECTOR
    "EXFAT   ".encodeToByteArray().copyInto(img, boot + 3)
    writeU64(img, boot + 72, (HEAP_OFFSET + CLUSTERS).toLong())
    writeU32(img, boot + 80, FAT_OFFSET.toLong())
    writeU32(img, boot + 84, 1)
    writeU32(img, boot + 88, HEAP_OFFSET.toLong())
    writeU32(img, boot + 92, CLUSTERS.toLong())
    writeU32(img, boot + 96, 3)
    img[boot + 108] = 9
    img[boot + 109] = 0
    img[boot + 110] = 1
    writeSignature(img, boot)

    for (cluster in 2..4) writeU32(img, FAT_AT + cluster * 4, 0xFFFFFFFFL)
    val videoClusters = listOf(8, 10, 12, 14)
    videoClusters.forEachIndexed { index, cluster ->
      writeU32(img, FAT_AT + cluster * 4, videoClusters.getOrNull(index + 1)?.toLong() ?: 0xFFFFFFFFL)
    }

    // Used: clusters 2 to 8, 10, 12, 14, and two more that belong to nothing listed.
    for (cluster in (2..8) + listOf(10, 12, 14, 30, 31)) {
      setUsed(img, cluster, true)
    }

    val root = clusterAt(3)
    img[root] = 0x83.toByte()
    img[root + 1] = 8
    writeUtf16(img, root + 2, "CHARMERA")
    img[root + 32] = 0x81.toByte()
    writeU32(img, root + 32 + 20, 2)
    writeU64(img, root + 32 + 24, ((CLUSTERS + 7) / 8).toLong())
    writeFile(img, root + 64, "DCIM", firstCluster = 4, size = CLUSTER, contiguous = true, folder = true)

    val next = writeFile(img, PHOTO_SLOT, "PICT0000.jpg", firstCluster = 5, size = photo.size, contiguous = true)
    writeFile(img, next, "A long name for a video 0004.avi", firstCluster = 8, size = video.size, contiguous = false)

    photo.copyInto(img, clusterAt(5))
    videoClusters.forEachIndexed { index, cluster ->
      video.copyInto(img, clusterAt(cluster), index * CLUSTER, minOf(video.size, (index + 1) * CLUSTER))
    }
    return img
  }

  private fun writeFile(
    img: ByteArray,
    at: Int,
    name: String,
    firstCluster: Int,
    size: Int,
    contiguous: Boolean,
    folder: Boolean = false,
  ): Int {
    val nameParts = name.chunked(15)
    img[at] = 0x85.toByte()
    img[at + 1] = (1 + nameParts.size).toByte()
    img[at + 4] = if (folder) 0x10 else 0x20
    // 2026-12-24 10:30:08, with a UTC offset of +8 hours.
    writeU32(img, at + 12, ((46L shl 9 or (12L shl 5) or 24L) shl 16) or (10L shl 11) or (30L shl 5) or 4L)
    img[at + 23] = 0xA0.toByte()

    img[at + 32] = 0xC0.toByte()
    img[at + 33] = if (contiguous) 0x03 else 0x01
    img[at + 35] = name.length.toByte()
    writeU64(img, at + 40, size.toLong())
    writeU32(img, at + 52, firstCluster.toLong())
    writeU64(img, at + 56, size.toLong())

    nameParts.forEachIndexed { index, part ->
      img[at + 64 + index * 32] = 0xC1.toByte()
      writeUtf16(img, at + 66 + index * 32, part)
    }
    fixChecksum(img, at)
    return at + 64 + nameParts.size * 32
  }

  private fun fixChecksum(img: ByteArray, at: Int) {
    var sum = 0
    for (index in 0 until (1 + img[at + 1]) * 32) {
      if (index == 2 || index == 3) continue
      sum = (((sum and 1) shl 15) + (sum shr 1) + (img[at + index].toInt() and 0xFF)) and 0xFFFF
    }
    img[at + 2] = sum.toByte()
    img[at + 3] = (sum shr 8).toByte()
  }

  private fun setUsed(img: ByteArray, cluster: Int, used: Boolean) {
    val at = clusterAt(2) + (cluster - 2) / 8
    val mask = 1 shl (cluster - 2) % 8
    img[at] = (if (used) img[at].toInt() or mask else img[at].toInt() and mask.inv()).toByte()
  }

  private fun writeSignature(img: ByteArray, sectorAt: Int) {
    img[sectorAt + 510] = 0x55
    img[sectorAt + 511] = 0xAA.toByte()
  }

  private fun writeUtf16(img: ByteArray, at: Int, text: String) =
    text.forEachIndexed { index, char -> img[at + index * 2] = char.code.toByte() }

  private fun writeU32(img: ByteArray, at: Int, value: Long) {
    for (i in 0 until 4) img[at + i] = (value ushr (8 * i)).toByte()
  }

  private fun writeU64(img: ByteArray, at: Int, value: Long) {
    for (i in 0 until 8) img[at + i] = (value ushr (8 * i)).toByte()
  }

  private companion object {
    const val SECTOR = 512
    const val CLUSTER = SECTOR
    const val PARTITION_LBA = 2
    const val FAT_OFFSET = 24
    const val HEAP_OFFSET = 25
    const val CLUSTERS = 40
    const val CARD_BYTES = (PARTITION_LBA + HEAP_OFFSET + CLUSTERS) * SECTOR
    const val FAT_AT = (PARTITION_LBA + FAT_OFFSET) * SECTOR
    const val PHOTO_SLOT = (PARTITION_LBA + HEAP_OFFSET + 2) * SECTOR

    fun clusterAt(cluster: Int): Int = (PARTITION_LBA + HEAP_OFFSET + cluster - 2) * SECTOR
  }
}
