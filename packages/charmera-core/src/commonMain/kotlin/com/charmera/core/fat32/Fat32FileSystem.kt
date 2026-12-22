package com.charmera.core.fat32

import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.scanner.CameraPathPolicy
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

data class Fat32FileEntry(
  val displayName: String,
  val relativePath: String,
  val sizeBytes: Long,
  val firstCluster: Long,
  val lastModifiedEpochMs: Long,
)

sealed interface Fat32MountResult {
  data class Success(val fileSystem: Fat32FileSystem) : Fat32MountResult
  data class Failure(val reason: String) : Fat32MountResult
}

/**
 * Pure Kotlin Multiplatform, strictly read-only, bounds-checked FAT32 filesystem parser
 * built for Kodak Charmera microSD volumes over USB Mass Storage.
 *
 * Security hardening (SECURITY.md §1 & §4):
 * - Strictly read-only: operates solely on [ReadOnlyBlockDevice].
 * - Rejects malformed BPB geometry, zero/non-power-of-2 cluster sizes, and integer overflows.
 * - Caps FAT chain traversal to prevent infinite loops on corrupted FAT tables.
 * - Sanitizes every filename via [CameraPathPolicy.isSafeName].
 */
class Fat32FileSystem private constructor(
  private val device: ReadOnlyBlockDevice,
  val volumeLabel: String,
  private val partitionStartLba: Long,
  private val bytesPerSector: Int,
  private val sectorsPerCluster: Int,
  private val reservedSectors: Int,
  private val sectorsPerFat: Long,
  private val fatStartLba: Long,
  private val dataStartLba: Long,
  private val rootCluster: Long,
  private val totalDataClusters: Long,
) {
  private val bytesPerCluster: Int = bytesPerSector * sectorsPerCluster

  // Tiny LRU-style sector cache for FAT table lookups
  private val fatSectorCache = LinkedHashMap<Long, ByteArray>(FAT_CACHE_CAPACITY + 1)

  /**
   * Scans `/DCIM` (and standard camera folders `/PHOTO`, `/VIDEO` if present) strictly read-only
   * and returns all valid photo/video [Fat32FileEntry] items.
   */
  fun scanCameraMedia(
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    maxDepth: Int = 3,
  ): List<Fat32FileEntry> {
    val results = mutableListOf<Fat32FileEntry>()
    val rootEntries = readDirectory(rootCluster, timeZone)

    // Prioritize /DCIM (verified Kodak Charmera layout); also scan top-level /PHOTO & /VIDEO if present.
    val cameraDirs = rootEntries.filter { entry ->
      entry.isDirectory && entry.name.uppercase() in CAMERA_ROOT_DIRS
    }

    if (cameraDirs.isNotEmpty()) {
      for (dir in cameraDirs) {
        scanDirectoryRecursive(
          cluster = dir.firstCluster,
          parentPath = dir.name,
          depth = 1,
          maxDepth = maxDepth,
          timeZone = timeZone,
          out = results,
        )
      }
    } else {
      // Fallback: scan root files directly if a card stores media without /DCIM
      for (entry in rootEntries) {
        if (!entry.isDirectory && isSupportedMedia(entry.name) && entry.sizeBytes > 0L) {
          results += Fat32FileEntry(
            displayName = entry.name,
            relativePath = entry.name,
            sizeBytes = entry.sizeBytes,
            firstCluster = entry.firstCluster,
            lastModifiedEpochMs = entry.lastModifiedEpochMs,
          )
        }
      }
    }

    return results
  }

  /**
   * Opens a strictly read-only [RandomAccessByteSource] over a FAT32 file's cluster chain.
   * Safe for large `.avi` clips (streams cluster-by-cluster without loading whole file in RAM).
   */
  fun openFile(entry: Fat32FileEntry): RandomAccessByteSource {
    val maxExpectedClusters = if (entry.sizeBytes <= 0L) {
      0
    } else {
      ((entry.sizeBytes + bytesPerCluster - 1L) / bytesPerCluster.toLong()).toInt()
        .coerceAtMost(MAX_FILE_CLUSTERS)
    }
    val chain = resolveClusterChain(entry.firstCluster, maxExpectedClusters)
    return Fat32FileByteSource(
      fileSystem = this,
      clusterChain = chain,
      sizeBytes = entry.sizeBytes,
    )
  }

  internal fun readCluster(cluster: Long, dest: ByteArray) {
    val lba = clusterToLba(cluster)
    device.readBlocks(lba, sectorsPerCluster, dest, 0)
  }

  internal val clusterSizeBytes: Int
    get() = bytesPerCluster

  private fun clusterToLba(cluster: Long): Long {
    require(cluster >= 2L && cluster < 2L + totalDataClusters) {
      "FAT32 cluster $cluster out of bounds (max ${2L + totalDataClusters - 1L})"
    }
    return dataStartLba + (cluster - 2L) * sectorsPerCluster.toLong()
  }

  private fun nextCluster(cluster: Long): Long? {
    val fatOffsetBytes = cluster * 4L
    val fatSectorIndex = fatOffsetBytes / bytesPerSector.toLong()
    if (fatSectorIndex < 0L || fatSectorIndex >= sectorsPerFat) return null
    val entryOffset = (fatOffsetBytes % bytesPerSector.toLong()).toInt()

    val sectorLba = fatStartLba + fatSectorIndex
    val sectorBytes = readFatSectorCached(sectorLba)
    val raw = readU32Le(sectorBytes, entryOffset) and 0x0FFFFFFFL
    if (raw < 2L || raw >= 0x0FFFFFF8L || raw >= 2L + totalDataClusters) {
      return null
    }
    return raw
  }

  private fun readFatSectorCached(sectorLba: Long): ByteArray {
    fatSectorCache[sectorLba]?.let { return it }
    val buf = ByteArray(bytesPerSector)
    device.readBlocks(sectorLba, 1, buf, 0)
    if (fatSectorCache.size >= FAT_CACHE_CAPACITY) {
      val oldestKey = fatSectorCache.keys.firstOrNull()
      if (oldestKey != null) fatSectorCache.remove(oldestKey)
    }
    fatSectorCache[sectorLba] = buf
    return buf
  }

  private fun resolveClusterChain(startCluster: Long, maxClusters: Int): LongArray {
    if (startCluster < 2L || maxClusters <= 0) return LongArray(0)
    val chain = ArrayList<Long>(maxClusters.coerceAtMost(256))
    val visited = HashSet<Long>()
    var current: Long? = startCluster
    while (current != null && chain.size < maxClusters) {
      if (!visited.add(current)) break // Guard against cyclic FAT corruption
      chain += current
      current = nextCluster(current)
    }
    return LongArray(chain.size) { chain[it] }
  }

  private data class RawDirEntry(
    val name: String,
    val isDirectory: Boolean,
    val firstCluster: Long,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
  )

  private fun scanDirectoryRecursive(
    cluster: Long,
    parentPath: String,
    depth: Int,
    maxDepth: Int,
    timeZone: TimeZone,
    out: MutableList<Fat32FileEntry>,
  ) {
    if (depth > maxDepth || out.size >= MAX_MEDIA_FILES) return
    val entries = readDirectory(cluster, timeZone)
    for (entry in entries) {
      if (out.size >= MAX_MEDIA_FILES) break
      val relPath = "$parentPath/${entry.name}"
      if (entry.isDirectory) {
        if (entry.firstCluster >= 2L && !entry.name.startsWith(".")) {
          scanDirectoryRecursive(
            cluster = entry.firstCluster,
            parentPath = relPath,
            depth = depth + 1,
            maxDepth = maxDepth,
            timeZone = timeZone,
            out = out,
          )
        }
      } else if (isSupportedMedia(entry.name) && entry.sizeBytes > 0L) {
        out += Fat32FileEntry(
          displayName = entry.name,
          relativePath = relPath,
          sizeBytes = entry.sizeBytes,
          firstCluster = entry.firstCluster,
          lastModifiedEpochMs = entry.lastModifiedEpochMs,
        )
      }
    }
  }

  private fun readDirectory(startCluster: Long, timeZone: TimeZone): List<RawDirEntry> {
    val chain = resolveClusterChain(startCluster, MAX_DIR_CLUSTERS)
    val clusterBuf = ByteArray(bytesPerCluster)
    val results = mutableListOf<RawDirEntry>()
    val pendingLfnParts = mutableListOf<Pair<Int, String>>()

    for (cluster in chain) {
      readCluster(cluster, clusterBuf)
      var offset = 0
      while (offset + 32 <= clusterBuf.size) {
        val firstByte = clusterBuf[offset].toInt() and 0xFF
        if (firstByte == 0x00) {
          return results // End of directory table
        }
        if (firstByte == 0xE5) {
          // Deleted entry
          pendingLfnParts.clear()
          offset += 32
          continue
        }

        val attr = clusterBuf[offset + 11].toInt() and 0xFF
        if (attr == ATTR_LONG_NAME) {
          val seq = firstByte and 0x1F
          val part = extractLfnSegment(clusterBuf, offset)
          pendingLfnParts += seq to part
          offset += 32
          continue
        }

        // Skip volume label entries
        if ((attr and ATTR_VOLUME_ID) != 0) {
          pendingLfnParts.clear()
          offset += 32
          continue
        }

        val shortName = parseShortName(clusterBuf, offset)
        val fullName = if (pendingLfnParts.isNotEmpty()) {
          val assembled = pendingLfnParts
            .sortedBy { it.first }
            .joinToString("") { it.second }
            .trimEnd('\u0000', ' ')
          pendingLfnParts.clear()
          assembled.ifBlank { shortName }
        } else {
          shortName
        }

        val isDir = (attr and ATTR_DIRECTORY) != 0
        if (fullName != "." && fullName != ".." && CameraPathPolicy.isSafeName(fullName)) {
          val highCluster = readU16Le(clusterBuf, offset + 20).toLong()
          val lowCluster = readU16Le(clusterBuf, offset + 26).toLong()
          val firstCluster = (highCluster shl 16) or lowCluster
          val sizeBytes = readU32Le(clusterBuf, offset + 28)

          val wrtTime = readU16Le(clusterBuf, offset + 22)
          val wrtDate = readU16Le(clusterBuf, offset + 24)
          val crtTime = readU16Le(clusterBuf, offset + 14)
          val crtDate = readU16Le(clusterBuf, offset + 16)
          val epochMs = decodeDosDateTime(
            dosDate = if (wrtDate != 0) wrtDate else crtDate,
            dosTime = if (wrtDate != 0) wrtTime else crtTime,
            timeZone = timeZone,
          )

          results += RawDirEntry(
            name = fullName,
            isDirectory = isDir,
            firstCluster = firstCluster,
            sizeBytes = sizeBytes,
            lastModifiedEpochMs = epochMs,
          )
        }

        offset += 32
      }
    }
    return results
  }

  private fun isSupportedMedia(fileName: String): Boolean =
    CameraPathPolicy.classifyMediaType(fileName) != null

  companion object {
    private const val ATTR_VOLUME_ID = 0x08
    private const val ATTR_DIRECTORY = 0x10
    private const val ATTR_LONG_NAME = 0x0F
    private const val FAT_CACHE_CAPACITY = 64
    private const val MAX_DIR_CLUSTERS = 256
    private const val MAX_FILE_CLUSTERS = 262_144 // Supports files up to ~1 GB+ safely
    private const val MAX_MEDIA_FILES = 10_000
    private val CAMERA_ROOT_DIRS = setOf("DCIM", "PHOTO", "VIDEO")

    fun mount(device: ReadOnlyBlockDevice): Fat32MountResult {
      if (device.blockSizeBytes !in setOf(512, 1024, 2048, 4096) || device.blockCount <= 0L) {
        return Fat32MountResult.Failure("Unsupported block geometry (${device.blockSizeBytes}B × ${device.blockCount}).")
      }

      val sector0 = ByteArray(device.blockSizeBytes)
      runCatching { device.readBlocks(0L, 1, sector0, 0) }
        .onFailure { return Fat32MountResult.Failure("Failed reading block 0 from USB camera: ${it.message}") }

      // Check 0x55 0xAA boot signature
      if ((sector0[510].toInt() and 0xFF) != 0x55 || (sector0[511].toInt() and 0xFF) != 0xAA) {
        return Fat32MountResult.Failure("Camera storage does not have a valid FAT32/MBR boot signature.")
      }

      // First try parsing sector 0 as an MBR partition table
      val mbrPartitionLba = findFat32PartitionLba(sector0, device.blockCount)
      if (mbrPartitionLba != null && mbrPartitionLba > 0L) {
        val vbr = ByteArray(device.blockSizeBytes)
        runCatching { device.readBlocks(mbrPartitionLba, 1, vbr, 0) }
          .onFailure { return Fat32MountResult.Failure("Failed reading FAT32 partition at LBA $mbrPartitionLba.") }
        val mounted = parseFat32Vbr(device, mbrPartitionLba, vbr)
        if (mounted is Fat32MountResult.Success) return mounted
      }

      // Fallback: superfloppy layout where VBR sits directly at LBA 0
      return parseFat32Vbr(device, 0L, sector0)
    }

    private fun findFat32PartitionLba(mbr: ByteArray, totalBlocks: Long): Long? {
      var fallbackLba: Long? = null
      for (slot in 0 until 4) {
        val base = 446 + slot * 16
        val partType = mbr[base + 4].toInt() and 0xFF
        val startLba = readU32Le(mbr, base + 8)
        val numSectors = readU32Le(mbr, base + 12)
        if (partType == 0 || startLba <= 0L || numSectors <= 0L || startLba >= totalBlocks) continue
        if (partType == 0x0B || partType == 0x0C) {
          return startLba
        }
        if (fallbackLba == null) fallbackLba = startLba
      }
      return fallbackLba
    }

    private fun parseFat32Vbr(
      device: ReadOnlyBlockDevice,
      partitionStartLba: Long,
      vbr: ByteArray,
    ): Fat32MountResult {
      if ((vbr[510].toInt() and 0xFF) != 0x55 || (vbr[511].toInt() and 0xFF) != 0xAA) {
        return Fat32MountResult.Failure("Invalid FAT32 volume boot record signature.")
      }

      val bytesPerSector = readU16Le(vbr, 11)
      val sectorsPerCluster = vbr[13].toInt() and 0xFF
      val reservedSectors = readU16Le(vbr, 14)
      val numFats = vbr[16].toInt() and 0xFF
      val rootEntryCount = readU16Le(vbr, 17)
      val totalSectors16 = readU16Le(vbr, 19).toLong()
      val fatSize16 = readU16Le(vbr, 22).toLong()
      val totalSectors32 = readU32Le(vbr, 32)
      val fatSize32 = readU32Le(vbr, 36)
      val rootCluster = readU32Le(vbr, 44)

      if (bytesPerSector != device.blockSizeBytes) {
        return Fat32MountResult.Failure("FAT32 sector size ($bytesPerSector) does not match USB block size (${device.blockSizeBytes}).")
      }
      if (sectorsPerCluster == 0 || (sectorsPerCluster and (sectorsPerCluster - 1)) != 0 || sectorsPerCluster > 128) {
        return Fat32MountResult.Failure("Invalid FAT32 sectorsPerCluster: $sectorsPerCluster")
      }
      if (reservedSectors <= 0 || numFats <= 0 || numFats > 4) {
        return Fat32MountResult.Failure("Invalid FAT32 header (reserved=$reservedSectors, fats=$numFats).")
      }

      val sectorsPerFat = if (fatSize16 != 0L) fatSize16 else fatSize32
      val totalSectors = if (totalSectors16 != 0L) totalSectors16 else totalSectors32
      if (rootEntryCount != 0 || fatSize16 != 0L || sectorsPerFat <= 0L || rootCluster < 2L) {
        return Fat32MountResult.Failure("Camera volume is not FAT32 (only FAT32 microSD cards are supported).")
      }

      val fatStartLba = partitionStartLba + reservedSectors.toLong()
      val dataStartLba = fatStartLba + (numFats.toLong() * sectorsPerFat)
      val dataSectors = totalSectors - reservedSectors.toLong() - (numFats.toLong() * sectorsPerFat)
      if (dataSectors <= 0L) {
        return Fat32MountResult.Failure("Invalid FAT32 data region size.")
      }
      val totalClusters = dataSectors / sectorsPerCluster.toLong()
      if (totalClusters < 2L) {
        return Fat32MountResult.Failure("FAT32 cluster count too small ($totalClusters).")
      }

      val labelRaw = buildString {
        for (i in 71 until 82) {
          val ch = vbr[i].toInt() and 0xFF
          if (ch in 0x20..0x7E) append(ch.toChar())
        }
      }.trim().ifBlank { "Charmera" }

      return Fat32MountResult.Success(
        Fat32FileSystem(
          device = device,
          volumeLabel = labelRaw,
          partitionStartLba = partitionStartLba,
          bytesPerSector = bytesPerSector,
          sectorsPerCluster = sectorsPerCluster,
          reservedSectors = reservedSectors,
          sectorsPerFat = sectorsPerFat,
          fatStartLba = fatStartLba,
          dataStartLba = dataStartLba,
          rootCluster = rootCluster,
          totalDataClusters = totalClusters,
        ),
      )
    }

    private fun extractLfnSegment(buf: ByteArray, offset: Int): String {
      val chars = StringBuilder(13)
      val ranges = intArrayOf(1, 5, 14, 6, 28, 2)
      var r = 0
      while (r < ranges.size) {
        val start = offset + ranges[r]
        val count = ranges[r + 1]
        for (i in 0 until count) {
          val codeUnit = readU16Le(buf, start + i * 2)
          if (codeUnit == 0x0000 || codeUnit == 0xFFFF) return chars.toString()
          chars.append(codeUnit.toChar())
        }
        r += 2
      }
      return chars.toString()
    }

    private fun parseShortName(buf: ByteArray, offset: Int): String {
      val ntFlags = buf[offset + 12].toInt() and 0xFF
      val lowerBase = (ntFlags and 0x08) != 0
      val lowerExt = (ntFlags and 0x10) != 0

      val base = buildString(8) {
        for (i in 0 until 8) {
          val b = buf[offset + i].toInt() and 0xFF
          val ch = if (i == 0 && b == 0x05) 0xE5.toChar() else b.toChar()
          append(ch)
        }
      }.trimEnd(' ')

      val ext = buildString(3) {
        for (i in 8 until 11) {
          append((buf[offset + i].toInt() and 0xFF).toChar())
        }
      }.trimEnd(' ')

      val styledBase = if (lowerBase) base.lowercase() else base
      val styledExt = if (lowerExt) ext.lowercase() else ext
      return if (styledExt.isEmpty()) styledBase else "$styledBase.$styledExt"
    }

    internal fun decodeDosDateTime(
      dosDate: Int,
      dosTime: Int,
      timeZone: TimeZone,
    ): Long {
      if (dosDate == 0) return 0L
      val year = ((dosDate ushr 9) and 0x7F) + 1980
      val month = ((dosDate ushr 5) and 0x0F).coerceIn(1, 12)
      val day = (dosDate and 0x1F).coerceIn(1, 31)
      val hour = ((dosTime ushr 11) and 0x1F).coerceIn(0, 23)
      val minute = ((dosTime ushr 5) and 0x3F).coerceIn(0, 59)
      val second = ((dosTime and 0x1F) * 2).coerceIn(0, 59)

      return runCatching {
        LocalDateTime(year, month, day, hour, minute, second).toInstant(timeZone).toEpochMilliseconds()
      }.getOrDefault(0L)
    }

    private fun readU16Le(buf: ByteArray, offset: Int): Int =
      (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

    private fun readU32Le(buf: ByteArray, offset: Int): Long =
      (buf[offset].toLong() and 0xFFL) or
        ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
        ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
        ((buf[offset + 3].toLong() and 0xFFL) shl 24)
  }
}

/**
 * Streaming random-access read-only byte source over a FAT32 cluster chain with single-cluster caching.
 */
private class Fat32FileByteSource(
  private val fileSystem: Fat32FileSystem,
  private val clusterChain: LongArray,
  override val sizeBytes: Long,
) : RandomAccessByteSource {

  private val clusterSize = fileSystem.clusterSizeBytes
  private var cachedClusterIndex: Int = -1
  private val cachedClusterData = ByteArray(clusterSize)

  override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
    if (offset < 0L || offset >= sizeBytes || length <= 0 || clusterChain.isEmpty()) return 0

    var remaining = length.toLong().coerceAtMost(sizeBytes - offset).toInt()
    var filePos = offset
    var outPos = destOffset
    var totalRead = 0

    while (remaining > 0) {
      val clusterIdx = (filePos / clusterSize.toLong()).toInt()
      if (clusterIdx < 0 || clusterIdx >= clusterChain.size) break

      if (cachedClusterIndex != clusterIdx) {
        fileSystem.readCluster(clusterChain[clusterIdx], cachedClusterData)
        cachedClusterIndex = clusterIdx
      }

      val inClusterOffset = (filePos % clusterSize.toLong()).toInt()
      val copyLen = remaining.coerceAtMost(clusterSize - inClusterOffset)
      cachedClusterData.copyInto(
        destination = buffer,
        destinationOffset = outPos,
        startIndex = inClusterOffset,
        endIndex = inClusterOffset + copyLen,
      )

      filePos += copyLen.toLong()
      outPos += copyLen
      remaining -= copyLen
      totalRead += copyLen
    }

    return totalRead
  }
}
