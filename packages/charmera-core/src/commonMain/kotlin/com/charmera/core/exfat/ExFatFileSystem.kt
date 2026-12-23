package com.charmera.core.exfat

import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.fat32.CameraDirEntry
import com.charmera.core.fat32.CameraFileEntry
import com.charmera.core.fat32.CameraFileSystem
import com.charmera.core.fat32.Fat32DeleteResult
import com.charmera.core.fat32.Fat32FileSystem
import com.charmera.core.fat32.Fat32StorageStats
import com.charmera.core.fat32.ReadOnlyBlockDevice
import com.charmera.core.fat32.readBlocksFully
import com.charmera.core.fat32.scanCameraFolders
import com.charmera.core.scanner.CameraPathPolicy
import kotlinx.datetime.TimeZone

class ExFatFileEntry internal constructor(
  override val displayName: String,
  override val relativePath: String,
  override val sizeBytes: Long,
  override val lastModifiedEpochMs: Long,
  internal val data: ExFatStream,
) : CameraFileEntry

/** Where a file's or folder's bytes are on the card. */
internal data class ExFatStream(
  val firstCluster: Long,
  val sizeBytes: Long,
  /** Bytes past this point were reserved but never written, and read as zeros. */
  val writtenBytes: Long,
  /** The clusters follow each other, and the FAT says nothing about them. */
  val isContiguous: Boolean,
)

sealed interface ExFatMountResult {
  data class Success(val fileSystem: ExFatFileSystem) : ExFatMountResult
  data class Damaged(val reason: String) : ExFatMountResult
  data object NotExFat : ExFatMountResult
}

/**
 * Bounds-checked exFAT reader for camera cards. It only ever reads: there is no code here that
 * writes, so "Clean up space" is not available on these cards.
 *
 * Every number on the card is untrusted (SECURITY.md §4). A cluster outside the card ends the file
 * there, which readers report as an incomplete file, and a block that can't be read throws.
 *
 * Format: https://learn.microsoft.com/windows/win32/fileio/exfat-specification
 */
class ExFatFileSystem private constructor(
  private val device: ReadOnlyBlockDevice,
  private val fatStartLba: Long,
  private val fatSectors: Long,
  private val heapStartLba: Long,
  private val clusterCount: Long,
  private val sectorsPerCluster: Long,
  private val rootCluster: Long,
) : CameraFileSystem {
  private val sectorSize = device.blockSizeBytes
  private val clusterSize = sectorsPerCluster * sectorSize

  /** Clusters can be up to 32 MB, so data is read and kept in smaller chunks. */
  private val chunkSize = minOf(clusterSize, MAX_CHUNK_BYTES).toInt()

  private var cachedFatLba = -1L
  private val cachedFatSector = ByteArray(sectorSize)

  private val rootSlots: ByteArray by lazy {
    // The root folder has no recorded size: it ends with its cluster chain.
    readDirectorySlots(clusterChain(rootCluster, maxClustersFor(MAX_DIRECTORY_BYTES)))
  }

  override val canDeleteFiles: Boolean = false

  override val volumeLabel: String by lazy {
    val slot = findRootSlot(TYPE_VOLUME_LABEL) ?: return@lazy ""
    val length = rootSlots.u8(slot + 1).coerceAtMost(MAX_LABEL_CHARS)
    rootSlots.utf16(slot + 2, length).filter { it.code >= 0x20 }.trim()
  }

  override fun scanCameraMedia(timeZone: TimeZone, maxDepth: Int): List<ExFatFileEntry> =
    scanCameraFolders(parseDirectory(rootSlots, timeZone), maxDepth) { folder ->
      val size = folder.data.sizeBytes.coerceAtMost(MAX_DIRECTORY_BYTES)
      parseDirectory(readDirectorySlots(clustersOf(folder.data, size)), timeZone)
    }.map { (path, entry) ->
      ExFatFileEntry(
        displayName = entry.name,
        relativePath = path,
        sizeBytes = entry.sizeBytes,
        lastModifiedEpochMs = entry.lastModifiedEpochMs,
        data = entry.data,
      )
    }

  override fun openFile(entry: CameraFileEntry): RandomAccessByteSource {
    require(entry is ExFatFileEntry) { "Not an exFAT file: '${entry.displayName}'" }
    return FileByteSource(clustersOf(entry.data, entry.data.writtenBytes), entry.data)
  }

  override fun deleteFile(entry: CameraFileEntry): Fat32DeleteResult =
    Fat32DeleteResult.Failed("The app can't delete from exFAT cards yet.")

  override fun flushWrites() = Unit

  override fun readStorageStats(fallbackMediaUsedBytes: Long): Fat32StorageStats {
    val totalBytes = clusterCount * clusterSize
    val usedBytes = runCatching { countUsedClusters() }.getOrNull()?.let { it * clusterSize }
      ?: fallbackMediaUsedBytes.coerceIn(0L, totalBytes)
    return Fat32StorageStats(totalBytes = totalBytes, usedBytes = usedBytes, freeBytes = totalBytes - usedBytes)
  }

  /** Counts the set bits in the allocation bitmap, which has one bit per cluster. */
  private fun countUsedClusters(): Long? {
    val slot = findRootSlot(TYPE_ALLOCATION_BITMAP) ?: return null
    val bitmapBytes = (clusterCount + 7) / 8
    val recordedBytes = rootSlots.i64(slot + 24)
    if (recordedBytes < bitmapBytes || bitmapBytes > MAX_BITMAP_BYTES) return null

    val stream = ExFatStream(rootSlots.u32(slot + 20), bitmapBytes, bitmapBytes, isContiguous = false)
    val bitmap = FileByteSource(clustersOf(stream, bitmapBytes), stream)
    val buffer = ByteArray(chunkSize)
    var used = 0L
    var position = 0L
    while (position < bitmapBytes) {
      val read = bitmap.readAt(position, buffer, 0, buffer.size)
      if (read <= 0) return null
      for (i in 0 until read) used += buffer.u8(i).countOneBits()
      position += read
    }
    return used.coerceAtMost(clusterCount)
  }

  // --- Clusters ---

  private fun isValidCluster(cluster: Long): Boolean = cluster >= 2L && cluster - 2L < clusterCount

  private fun maxClustersFor(bytes: Long): Int =
    // Written this way round so that a huge size from the card can't overflow.
    minOf(if (bytes <= 0L) 0L else (bytes - 1L) / clusterSize + 1L, MAX_CLUSTERS_PER_FILE).toInt()

  /** The clusters that hold the first [bytes] of [stream], or fewer if the card is damaged. */
  private fun clustersOf(stream: ExFatStream, bytes: Long): LongArray {
    val count = maxClustersFor(bytes)
    if (!stream.isContiguous) return clusterChain(stream.firstCluster, count)
    if (!isValidCluster(stream.firstCluster)) return LongArray(0)
    val available = clusterCount - (stream.firstCluster - 2L)
    return LongArray(minOf(count.toLong(), available).toInt()) { stream.firstCluster + it }
  }

  private fun clusterChain(firstCluster: Long, maxClusters: Int): LongArray {
    val chain = LinkedHashSet<Long>()
    var cluster = firstCluster
    // A cluster that comes back a second time means the chain loops.
    while (chain.size < maxClusters && isValidCluster(cluster) && chain.add(cluster)) {
      if (chain.size < maxClusters) cluster = nextCluster(cluster)
    }
    return chain.toLongArray()
  }

  private fun nextCluster(cluster: Long): Long {
    val offset = cluster * 4L
    val sector = offset / sectorSize
    if (sector >= fatSectors) return END_OF_CHAIN
    val lba = fatStartLba + sector
    if (lba != cachedFatLba) {
      cachedFatLba = -1L // a failed read leaves the buffer half filled
      device.readBlocksFully(lba, 1, cachedFatSector)
      cachedFatLba = lba
    }
    return cachedFatSector.u32((offset % sectorSize).toInt())
  }

  private fun readChunk(cluster: Long, chunkInCluster: Long, dest: ByteArray) {
    val sectorsPerChunk = chunkSize / sectorSize
    val lba = heapStartLba + (cluster - 2L) * sectorsPerCluster + chunkInCluster * sectorsPerChunk
    device.readBlocksFully(lba, sectorsPerChunk, dest)
  }

  // --- Folders ---

  private class DirEntry(
    override val name: String,
    override val isDirectory: Boolean,
    val lastModifiedEpochMs: Long,
    val data: ExFatStream,
  ) : CameraDirEntry {
    override val sizeBytes: Long get() = data.sizeBytes
  }

  /** Reads a folder up to its end marker. */
  private fun readDirectorySlots(clusters: LongArray): ByteArray {
    val chunks = mutableListOf<ByteArray>()
    val maxChunks = MAX_DIRECTORY_BYTES / chunkSize
    read@ for (cluster in clusters) {
      for (index in 0 until clusterSize / chunkSize) {
        if (chunks.size >= maxChunks) break@read
        val chunk = ByteArray(chunkSize)
        readChunk(cluster, index, chunk)
        chunks += chunk
        if ((0 until chunkSize step SLOT_BYTES).any { chunk[it] == END_OF_DIRECTORY }) break@read
      }
    }
    val slots = ByteArray(chunks.size * chunkSize)
    chunks.forEachIndexed { index, chunk -> chunk.copyInto(slots, index * chunkSize) }
    return slots
  }

  private fun findRootSlot(type: Int): Int? {
    for (slot in rootSlots.indices step SLOT_BYTES) {
      if (rootSlots[slot] == END_OF_DIRECTORY) return null
      if (rootSlots.u8(slot) == type) return slot
    }
    return null
  }

  private fun parseDirectory(slots: ByteArray, timeZone: TimeZone): List<DirEntry> {
    val entries = mutableListOf<DirEntry>()
    var slot = 0
    while (slot < slots.size && slots[slot] != END_OF_DIRECTORY) {
      val entry = if (slots.u8(slot) == TYPE_FILE) parseFile(slots, slot, timeZone) else null
      if (entry != null && CameraPathPolicy.isSafeName(entry.name)) entries += entry
      // The slots that follow a file have their own types, so they are passed over here.
      slot += SLOT_BYTES
    }
    return entries
  }

  /**
   * Reads one file: a file slot, a stream slot, and the slots with its name. Returns null if they
   * don't belong together. The checksum is not enforced: nothing is written based on this data, and a
   * shot is better imported than hidden.
   */
  private fun parseFile(slots: ByteArray, fileSlot: Int, timeZone: TimeZone): DirEntry? {
    val streamSlot = fileSlot + SLOT_BYTES
    val secondarySlots = slots.u8(fileSlot + 1)
    if (fileSlot + (1 + secondarySlots) * SLOT_BYTES > slots.size) return null
    if (secondarySlots < 2 || slots.u8(streamSlot) != TYPE_STREAM) return null

    val nameLength = slots.u8(streamSlot + 3)
    val nameSlots = (nameLength + CHARS_PER_NAME_SLOT - 1) / CHARS_PER_NAME_SLOT
    if (nameLength == 0 || nameSlots > secondarySlots - 1) return null
    val name = StringBuilder(nameLength)
    for (index in 0 until nameSlots) {
      val nameSlot = streamSlot + (1 + index) * SLOT_BYTES
      if (slots.u8(nameSlot) != TYPE_NAME) return null
      name.append(slots.utf16(nameSlot + 2, minOf(CHARS_PER_NAME_SLOT, nameLength - name.length)))
    }

    val sizeBytes = slots.i64(streamSlot + 24)
    val writtenBytes = slots.i64(streamSlot + 8)
    // Read as signed, so a size past 8 exabytes is negative.
    if (sizeBytes < 0L || writtenBytes !in 0L..sizeBytes) return null

    return DirEntry(
      name = name.toString(),
      isDirectory = slots.u16(fileSlot + 4) and ATTR_DIRECTORY != 0,
      // The camera has no time zone setting, so the slot's UTC offset is ignored and the time is
      // read as local time, the same as on FAT32 cards.
      lastModifiedEpochMs = Fat32FileSystem.decodeDosDateTime(
        dosDate = slots.u16(fileSlot + 14),
        dosTime = slots.u16(fileSlot + 12),
        timeZone = timeZone,
      ),
      data = ExFatStream(
        firstCluster = slots.u32(streamSlot + 20),
        sizeBytes = sizeBytes,
        writtenBytes = writtenBytes,
        isContiguous = slots.u8(streamSlot + 1) and FLAG_CONTIGUOUS != 0,
      ),
    )
  }

  // --- Files ---

  /** Reads a file in chunks and keeps the last one. Returns fewer bytes if clusters are missing. */
  private inner class FileByteSource(
    private val clusters: LongArray,
    private val stream: ExFatStream,
  ) : RandomAccessByteSource {
    override val sizeBytes: Long = stream.sizeBytes
    private val chunk = ByteArray(chunkSize)
    private var chunkIndex = -1L

    override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
      if (offset < 0L || offset >= sizeBytes || length <= 0) return 0
      val wanted = minOf(length.toLong(), sizeBytes - offset).toInt()
      var done = 0
      while (done < wanted) {
        val position = offset + done
        val outStart = destOffset + done
        if (position >= stream.writtenBytes) {
          buffer.fill(0, outStart, destOffset + wanted)
          return wanted
        }
        if (!loadChunk(position / chunkSize)) return done
        val inChunk = (position % chunkSize).toInt()
        val count = minOf((wanted - done).toLong(), (chunkSize - inChunk).toLong(), stream.writtenBytes - position).toInt()
        chunk.copyInto(buffer, outStart, inChunk, inChunk + count)
        done += count
      }
      return done
    }

    private fun loadChunk(index: Long): Boolean {
      if (index == chunkIndex) return true
      val chunksPerCluster = clusterSize / chunkSize
      val clusterIndex = index / chunksPerCluster
      if (clusterIndex >= clusters.size) return false
      chunkIndex = -1L // a failed read leaves the buffer half filled
      readChunk(clusters[clusterIndex.toInt()], index % chunksPerCluster, chunk)
      chunkIndex = index
      return true
    }
  }

  companion object {
    private const val SLOT_BYTES = 32
    private const val CHARS_PER_NAME_SLOT = 15
    private const val MAX_LABEL_CHARS = 11
    private const val END_OF_DIRECTORY: Byte = 0
    private const val END_OF_CHAIN = 0xFFFFFFFFL
    private const val TYPE_ALLOCATION_BITMAP = 0x81
    private const val TYPE_VOLUME_LABEL = 0x83
    private const val TYPE_FILE = 0x85
    private const val TYPE_STREAM = 0xC0
    private const val TYPE_NAME = 0xC1
    private const val ATTR_DIRECTORY = 0x10
    private const val FLAG_CONTIGUOUS = 0x02

    private const val MAX_CHUNK_BYTES = 64L * 1024
    private const val MAX_DIRECTORY_BYTES = 8L * 1024 * 1024
    private const val MAX_BITMAP_BYTES = 16L * 1024 * 1024
    private const val MAX_CLUSTERS_PER_FILE = 262_144L

    /** Looks for exFAT in each MBR partition, then at the start of the card. */
    fun mount(device: ReadOnlyBlockDevice): ExFatMountResult {
      if (device.blockSizeBytes !in setOf(512, 1024, 2048, 4096) || device.blockCount <= 0L) {
        return ExFatMountResult.NotExFat
      }
      val sector0 = readSector(device, 0L) ?: return ExFatMountResult.NotExFat
      val partitionStarts = (0 until 4)
        .map { sector0.u32(446 + it * 16 + 8) }
        .filter { it > 0L && it < device.blockCount }

      for (startLba in partitionStarts + 0L) {
        val bootSector = readSector(device, startLba) ?: continue
        if (isExFat(bootSector)) return parseBootSector(device, startLba, bootSector)
      }
      return ExFatMountResult.NotExFat
    }

    private fun readSector(device: ReadOnlyBlockDevice, lba: Long): ByteArray? =
      runCatching { ByteArray(device.blockSizeBytes).also { device.readBlocksFully(lba, 1, it) } }.getOrNull()

    private fun isExFat(sector: ByteArray): Boolean =
      "EXFAT   ".indices.all { sector.u8(3 + it) == "EXFAT   "[it].code } &&
        sector.u8(510) == 0x55 && sector.u8(511) == 0xAA

    private fun parseBootSector(
      device: ReadOnlyBlockDevice,
      partitionLba: Long,
      sector: ByteArray,
    ): ExFatMountResult {
      val volumeSectors = sector.i64(72)
      val fatOffset = sector.u32(80)
      val fatSectors = sector.u32(84)
      val heapOffset = sector.u32(88)
      val clusterCount = sector.u32(92)
      val rootCluster = sector.u32(96)
      val sectorShift = sector.u8(108)
      val clusterShift = sector.u8(109)
      val fatCount = sector.u8(110)

      fun damaged(what: String) = ExFatMountResult.Damaged("This exFAT card looks damaged ($what).")

      // The shifts are checked first: everything below multiplies by them.
      if (sectorShift !in 9..12 || 1 shl sectorShift != device.blockSizeBytes) return damaged("sector size")
      if (clusterShift > 25 - sectorShift) return damaged("cluster size")
      if (fatCount !in 1..2 || fatOffset == 0L || fatSectors == 0L) return damaged("file table")
      if (heapOffset < fatOffset + fatCount * fatSectors) return damaged("data area")
      if (clusterCount == 0L || heapOffset + (clusterCount shl clusterShift) > volumeSectors) return damaged("size")
      if (rootCluster < 2L || rootCluster - 2L >= clusterCount) return damaged("root folder")

      // With two FATs, a flag says which one is in use.
      val activeFat = if (fatCount == 2) sector.u16(106) and 1 else 0
      return ExFatMountResult.Success(
        ExFatFileSystem(
          device = device,
          fatStartLba = partitionLba + fatOffset + activeFat * fatSectors,
          fatSectors = fatSectors,
          heapStartLba = partitionLba + heapOffset,
          clusterCount = clusterCount,
          sectorsPerCluster = 1L shl clusterShift,
          rootCluster = rootCluster,
        ),
      )
    }

    private fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xFF

    private fun ByteArray.u16(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

    private fun ByteArray.u32(offset: Int): Long = u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)

    private fun ByteArray.i64(offset: Int): Long = u32(offset) or (u32(offset + 4) shl 32)

    private fun ByteArray.utf16(offset: Int, length: Int): String =
      CharArray(length) { u16(offset + it * 2).toChar() }.concatToString()
  }
}
