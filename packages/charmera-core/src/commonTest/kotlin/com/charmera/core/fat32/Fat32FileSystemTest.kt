package com.charmera.core.fat32

import com.charmera.core.forEachDamagedCopy
import com.charmera.core.sync.ContentFingerprinter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone

class Fat32FileSystemTest {

  private class InMemoryReadOnlyBlockDevice(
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

  private class InMemoryWritableBlockDevice(
    val image: ByteArray,
    override val blockSizeBytes: Int = 512,
  ) : WritableBlockDevice {
    var flushedCount: Int = 0
    var emptyReadLba: Long? = null
    override val blockCount: Long = (image.size / blockSizeBytes).toLong()

    override fun readBlocks(startLba: Long, blockCount: Int, dest: ByteArray, destOffset: Int): Int {
      if (startLba == emptyReadLba) return 0
      val byteOffset = (startLba * blockSizeBytes).toInt()
      val len = blockCount * blockSizeBytes
      image.copyInto(dest, destinationOffset = destOffset, startIndex = byteOffset, endIndex = byteOffset + len)
      return len
    }

    override fun writeBlocks(startLba: Long, blockCount: Int, src: ByteArray, srcOffset: Int) {
      require(startLba > 0L) { "Refusing to overwrite MBR at LBA 0" }
      val byteOffset = (startLba * blockSizeBytes).toInt()
      val len = blockCount * blockSizeBytes
      src.copyInto(image, destinationOffset = byteOffset, startIndex = srcOffset, endIndex = srcOffset + len)
    }

    override fun flush() {
      flushedCount++
    }
  }

  @Test
  fun mountsMbrFat32ScansDcimAndStreamsMultiClusterFiles() {
    val photoPayload = ByteArray(1200) { idx -> ((idx * 37) and 0xFF).toByte() } // Spans 3 clusters (512B/cluster)
    val videoPayload = ByteArray(700) { idx -> ((idx * 13 + 7) and 0xFF).toByte() } // Spans 2 clusters
    val img = buildSyntheticCharmeraFat32Image(photoPayload, videoPayload)

    val mountResult = Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(img))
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
  fun deletesOnlyTargetedFileAcrossBothFatsUpdatesFsInfoAndPreservesRemainingFiles() {
    val photoPayload = ByteArray(1200) { idx -> ((idx * 37) and 0xFF).toByte() } // 3 clusters (4, 5, 6)
    val videoPayload = ByteArray(700) { idx -> ((idx * 13 + 7) and 0xFF).toByte() } // 2 clusters (7, 8)
    val img = buildSyntheticCharmeraFat32Image(photoPayload, videoPayload, numFats = 2, initialFreeClusters = 40L)
    val dev = InMemoryWritableBlockDevice(img)

    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(dev)).fileSystem
    val beforeItems = fs.scanCameraMedia(TimeZone.UTC)
    assertEquals(2, beforeItems.size)

    val syncedPhoto = beforeItems.first { it.displayName == "PICT0000.jpg" }
    val delResult = fs.deleteFile(syncedPhoto)
    val deleted = assertIs<Fat32DeleteResult.Deleted>(delResult)
    assertEquals(3, deleted.freedClusters)
    fs.flushWrites()
    assertEquals(1, dev.flushedCount)

    // Verify FAT1 and FAT2 both cleared clusters 4, 5, 6 while leaving video clusters 7, 8 intact
    val fat1Base = (2 + 2) * 512
    val fat2Base = (2 + 2 + 2) * 512
    for (cluster in 4..6) {
      assertEquals(0L, readU32Le(dev.image, fat1Base + cluster * 4) and 0x0FFFFFFFL)
      assertEquals(0L, readU32Le(dev.image, fat2Base + cluster * 4) and 0x0FFFFFFFL)
    }
    assertEquals(8L, readU32Le(dev.image, fat1Base + 7 * 4) and 0x0FFFFFFFL)
    assertEquals(8L, readU32Le(dev.image, fat2Base + 7 * 4) and 0x0FFFFFFFL)

    // Verify FSInfo free count increased from 40 -> 43
    val fsInfoBase = (2 + 1) * 512
    assertEquals(43L, readU32Le(dev.image, fsInfoBase + 488))

    // Remount from scratch and confirm only unsynced MOVI0004.avi remains, 100% intact
    val remounted = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(dev.image))).fileSystem
    val afterItems = remounted.scanCameraMedia(TimeZone.UTC)
    assertEquals(listOf("MOVI0004.avi"), afterItems.map { it.displayName })

    val remainingVideo = afterItems.single()
    val readVideo = ByteArray(videoPayload.size)
    assertEquals(videoPayload.size, remounted.openFile(remainingVideo).readAt(0L, readVideo, 0, videoPayload.size))
    assertContentEquals(videoPayload, readVideo)

    // Verify storage stats reflect updated FSInfo free clusters (43 free out of 58 total data clusters)
    val stats = remounted.readStorageStats()
    assertEquals(58L * 512L, stats.totalBytes)
    assertEquals(43L * 512L, stats.freeBytes)
    assertEquals(15L * 512L, stats.usedBytes)
  }

  @Test
  fun readsStorageStatsViaFat1FallbackWhenFsInfoFreeCountIsUnknown() {
    val photoPayload = ByteArray(1200) { idx -> (idx and 0xFF).toByte() } // 3 clusters (4,5,6)
    val videoPayload = ByteArray(700) { idx -> (idx and 0xFF).toByte() }  // 2 clusters (7,8)
    val img = buildSyntheticCharmeraFat32Image(
      photoBytes = photoPayload,
      videoBytes = videoPayload,
      initialFreeClusters = 0xFFFFFFFFL, // unknown -> forces FAT1 scan fallback
    )
    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(img))).fileSystem
    val stats = fs.readStorageStats()
    // Occupied clusters in synthetic image: 2 (root), 3 (DCIM), 4..6 (photo), 7..8 (video) = 7 clusters used out of 60
    assertEquals(60L * 512L, stats.totalBytes)
    assertEquals(7L * 512L, stats.usedBytes)
    assertEquals(53L * 512L, stats.freeBytes)
    assertEquals(11, stats.usedPercent)
  }

  @Test
  fun refusesDeleteWhenMountedReadOnly() {
    val img = buildSyntheticCharmeraFat32Image(ByteArray(300) { 1 }, ByteArray(300) { 2 })
    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(img))).fileSystem
    val photo = fs.scanCameraMedia(TimeZone.UTC).first()
    val res = fs.deleteFile(photo)
    assertIs<Fat32DeleteResult.Failed>(res)
  }

  @Test
  fun deleteLeavesTheCardUntouchedWhenADirectoryReadComesBackEmpty() {
    val dev = InMemoryWritableBlockDevice(buildSyntheticCharmeraFat32Image(ByteArray(1200) { 1 }, ByteArray(700) { 2 }))
    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(dev)).fileSystem
    val photo = fs.scanCameraMedia(TimeZone.UTC).first { it.displayName == "PICT0000.jpg" }
    val before = dev.image.copyOf()

    dev.emptyReadLba = photo.dirEntrySlots.single().lba
    assertIs<Fat32DeleteResult.Failed>(fs.deleteFile(photo))

    assertContentEquals(before, dev.image)
  }

  @Test
  fun deleteRefusesASlotThatNowBelongsToAnotherFile() {
    // Same slot, but a different name, first cluster (offset 26), or size (offset 28) than at scan time.
    val changes = listOf<(ByteArray, Int) -> Unit>(
      { img, slot -> "PICT0099".encodeToByteArray().copyInto(img, slot) },
      { img, slot -> writeU16Le(img, slot + 26, 7) },
      { img, slot -> writeU32Le(img, slot + 28, 999L) },
      { img, slot -> img[slot] = 0xE5.toByte() },
    )
    for ((index, change) in changes.withIndex()) {
      val dev = InMemoryWritableBlockDevice(buildSyntheticCharmeraFat32Image(ByteArray(1200) { 1 }, ByteArray(700) { 2 }))
      val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(dev)).fileSystem
      val photo = fs.scanCameraMedia(TimeZone.UTC).first { it.displayName == "PICT0000.jpg" }
      val slot = photo.dirEntrySlots.single()
      change(dev.image, slot.lba.toInt() * 512 + slot.byteOffset)
      val before = dev.image.copyOf()

      assertIs<Fat32DeleteResult.Failed>(fs.deleteFile(photo), "change #$index")
      assertContentEquals(before, dev.image, "change #$index")
    }
  }

  @Test
  fun deletesAFileWithALongNameButNotAfterItsLongNameChanges() {
    fun imageWithLongName(): ByteArray {
      val img = buildSyntheticCharmeraFat32Image(ByteArray(1200) { 1 }, ByteArray(700) { 2 })
      val dcim = DCIM_LBA * 512
      img.copyInto(img, dcim + 32, dcim, dcim + 64) // make room for the long-name slot
      writeLongNameSlot(img, dcim, "Beach.jpg")
      return img
    }

    val changed = InMemoryWritableBlockDevice(imageWithLongName())
    val changedFs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(changed)).fileSystem
    val scanned = changedFs.scanCameraMedia(TimeZone.UTC).first { it.displayName == "Beach.jpg" }
    writeLongNameSlot(changed.image, DCIM_LBA * 512, "Beech.jpg")
    assertIs<Fat32DeleteResult.Failed>(changedFs.deleteFile(scanned))

    val dev = InMemoryWritableBlockDevice(imageWithLongName())
    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(dev)).fileSystem
    val photo = fs.scanCameraMedia(TimeZone.UTC).first { it.displayName == "Beach.jpg" }
    assertIs<Fat32DeleteResult.Deleted>(fs.deleteFile(photo))
    assertEquals(listOf("MOVI0004.avi"), fs.scanCameraMedia(TimeZone.UTC).map { it.displayName })
  }

  @Test
  fun fileWithABrokenClusterChainReadsShortAndCannotBeFingerprinted() {
    val img = buildSyntheticCharmeraFat32Image(ByteArray(1200) { 1 }, ByteArray(700) { 2 })
    writeU32Le(img, 4 * 512 + 4 * 4, 0x0FFFFFFFL) // the photo's chain ends after its first cluster
    val fs = assertIs<Fat32MountResult.Success>(Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(img))).fileSystem
    val source = fs.openFile(fs.scanCameraMedia(TimeZone.UTC).first { it.displayName == "PICT0000.jpg" })

    assertEquals(512, source.readAt(0L, ByteArray(1200), 0, 1200))
    assertFailsWith<IllegalStateException> { ContentFingerprinter.fingerprint(source) }
  }

  @Test
  fun rejectsCorruptBootSignatureCleanly() {
    val blank = ByteArray(512 * 16)
    val result = Fat32FileSystem.mount(InMemoryReadOnlyBlockDevice(blank))
    assertIs<Fat32MountResult.Failure>(result)
  }

  @Test
  fun damagedCardsNeverCrashOrHangTheReader() {
    val img = buildSyntheticCharmeraFat32Image(ByteArray(1200) { 1 }, ByteArray(700) { 2 }, numFats = 2, initialFreeClusters = 40L)
    forEachDamagedCopy(img) { damaged ->
      try {
        val mounted = Fat32FileSystem.mount(PartlyReadableBlockDevice(damaged))
        if (mounted is Fat32MountResult.Success) {
          val fs = mounted.fileSystem
          fs.readStorageStats()
          val buffer = ByteArray(2048)
          fs.scanCameraMedia(TimeZone.UTC).forEach { fs.openFile(it).readAt(0L, buffer, 0, buffer.size) }
        }
      } catch (_: IllegalStateException) {
        // A block that can't be read is reported this way. Anything else is a bug.
      }
    }
  }

  /** Like a real card: blocks outside it can't be read, but asking for them is not a crash. */
  private class PartlyReadableBlockDevice(
    private val image: ByteArray,
    override val blockSizeBytes: Int = 512,
  ) : ReadOnlyBlockDevice {
    override val blockCount: Long = (image.size / blockSizeBytes).toLong()

    override fun readBlocks(startLba: Long, blockCount: Int, dest: ByteArray, destOffset: Int): Int {
      if (startLba !in 0 until this.blockCount) return 0
      val blocks = minOf(blockCount.toLong(), this.blockCount - startLba).toInt()
      val start = startLba.toInt() * blockSizeBytes
      image.copyInto(dest, destOffset, start, start + blocks * blockSizeBytes)
      return blocks * blockSizeBytes
    }
  }

  private fun buildSyntheticCharmeraFat32Image(
    photoBytes: ByteArray,
    videoBytes: ByteArray,
    numFats: Int = 1,
    initialFreeClusters: Long? = null,
  ): ByteArray {
    val sectorSize = 512
    val partStartLba = 2
    val reservedSectors = 2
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
    if (initialFreeClusters != null) {
      writeU16Le(img, vbr + 48, 1) // FSInfo at sector offset 1
      val fsInfo = (partStartLba + 1) * sectorSize
      writeU32Le(img, fsInfo + 0, 0x41615252L)
      writeU32Le(img, fsInfo + 484, 0x61417272L)
      writeU32Le(img, fsInfo + 488, initialFreeClusters)
      writeU32Le(img, fsInfo + 508, 0xAA550000L)
    }
    "CHARMERA   ".encodeToByteArray().copyInto(img, vbr + 71)
    img[vbr + 510] = 0x55
    img[vbr + 511] = 0xAA.toByte()

    // 3. FAT tables starting at LBA (partStartLba + reservedSectors) = LBA 4
    val fatBaseLba = partStartLba + reservedSectors
    val dataBaseLba = fatBaseLba + (numFats * sectorsPerFat)

    fun setFat(cluster: Int, value: Long) {
      for (fatCopy in 0 until numFats) {
        val base = (fatBaseLba + fatCopy * sectorsPerFat) * sectorSize
        writeU32Le(img, base + cluster * 4, value)
      }
    }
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
    photoBytes.copyInto(img, clusterOffset(4), 0, photoBytes.size.coerceAtMost(512))
    if (photoBytes.size > 512) photoBytes.copyInto(img, clusterOffset(5), 512, photoBytes.size.coerceAtMost(1024))
    if (photoBytes.size > 1024) photoBytes.copyInto(img, clusterOffset(6), 1024, photoBytes.size)

    videoBytes.copyInto(img, clusterOffset(7), 0, videoBytes.size.coerceAtMost(512))
    if (videoBytes.size > 512) videoBytes.copyInto(img, clusterOffset(8), 512, videoBytes.size)

    return img
  }

  private fun writeLongNameSlot(img: ByteArray, offset: Int, name: String) {
    require(name.length <= 13)
    img.fill(0, offset, offset + 32)
    img[offset] = 0x41 // last (and only) long-name part, sequence 1
    img[offset + 11] = 0x0F
    val charOffsets = (0 until 5).map { 1 + it * 2 } + (0 until 6).map { 14 + it * 2 } + (0 until 2).map { 28 + it * 2 }
    charOffsets.forEachIndexed { i, at ->
      writeU16Le(img, offset + at, if (i < name.length) name[i].code else if (i == name.length) 0 else 0xFFFF)
    }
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

  private fun readU32Le(buf: ByteArray, offset: Int): Long =
    (buf[offset].toLong() and 0xFFL) or
      ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
      ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
      ((buf[offset + 3].toLong() and 0xFFL) shl 24)

  private companion object {
    // Data area starts at LBA 6 (cluster 2) in the single-FAT image; DCIM is cluster 3.
    const val DCIM_LBA = 7
  }
}
