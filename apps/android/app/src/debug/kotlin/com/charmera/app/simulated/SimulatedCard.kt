package com.charmera.app.simulated

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime

/**
 * Writes files to a 32 GB FAT32 card image laid out as the camera formats it (docs/HARDWARE.md §1 and §3):
 * MBR, 32 KB clusters, label `NO NAME`, everything in `/DCIM`. The empty space takes no room on the phone.
 */
internal class SimulatedCard private constructor(private val image: RandomAccessFile) : Closeable {

  /** Photos and videos share one counter. A deleted shot keeps its slot, so its number isn't used again. */
  val nextShotNumber: Int
    get() = (0 until MAX_SHOTS).first { slot ->
      image.seek(clusterOffset(DCIM_CLUSTER) + slot * DIR_ENTRY_BYTES)
      image.read() == 0
    }

  fun addFile(prefix: String, extension: String, content: ByteArray, modified: LocalDateTime) {
    val number = nextShotNumber
    val firstCluster = readInt(FS_INFO + FS_INFO_NEXT_FREE)
    val clusterCount = (content.size + CLUSTER_BYTES - 1) / CLUSTER_BYTES
    image.seek(clusterOffset(firstCluster))
    image.write(content)
    val chain = ByteBuffer.allocate(clusterCount * 4).order(ByteOrder.LITTLE_ENDIAN)
    repeat(clusterCount) { chain.putInt(if (it == clusterCount - 1) END_OF_CHAIN else firstCluster + it + 1) }
    writeToBothFats(firstCluster, chain.array())
    writeInt(FS_INFO + FS_INFO_FREE_COUNT, readInt(FS_INFO + FS_INFO_FREE_COUNT) - clusterCount)
    writeInt(FS_INFO + FS_INFO_NEXT_FREE, firstCluster + clusterCount)
    image.seek(clusterOffset(DCIM_CLUSTER) + number * DIR_ENTRY_BYTES)
    image.write(
      directoryEntry("%s%04d%s".format(prefix, number, extension), ATTRIBUTE_FILE, firstCluster, content.size, modified),
    )
  }

  private fun writeToBothFats(firstCluster: Int, entries: ByteArray) {
    for (fat in 0 until FAT_COUNT) {
      image.seek((FAT_START + fat * FAT_SECTORS) * SECTOR_BYTES + firstCluster * 4L)
      image.write(entries)
    }
  }

  private fun readInt(offset: Long): Int {
    image.seek(offset)
    return Integer.reverseBytes(image.readInt())
  }

  private fun writeInt(offset: Long, value: Int) {
    image.seek(offset)
    image.writeInt(Integer.reverseBytes(value))
  }

  override fun close() = image.close()

  companion object {
    const val SECTOR_BYTES = 512
    private const val SECTORS_PER_CLUSTER = 64
    private const val CLUSTER_BYTES = SECTORS_PER_CLUSTER * SECTOR_BYTES
    private const val CARD_SECTORS = 62_333_952L
    private const val PARTITION_START = 8_192L
    private const val PARTITION_SECTORS = CARD_SECTORS - PARTITION_START
    private const val RESERVED_SECTORS = 32
    private const val FAT_COUNT = 2
    private const val FAT_SECTORS = (PARTITION_SECTORS / SECTORS_PER_CLUSTER + 2) * 4 / SECTOR_BYTES + 1
    private const val FAT_START = PARTITION_START + RESERVED_SECTORS
    private const val DATA_START = FAT_START + FAT_COUNT * FAT_SECTORS
    private const val CLUSTER_COUNT = (PARTITION_SECTORS - (DATA_START - PARTITION_START)) / SECTORS_PER_CLUSTER

    private const val FS_INFO = (PARTITION_START + 1) * SECTOR_BYTES
    private const val FS_INFO_FREE_COUNT = 488
    private const val FS_INFO_NEXT_FREE = 492

    private const val ROOT_CLUSTER = 2
    private const val DCIM_CLUSTER = 3
    private const val FIRST_FILE_CLUSTER = 4
    private const val END_OF_CHAIN = 0x0FFFFFFF
    private const val DIR_ENTRY_BYTES = 32L
    private const val MAX_SHOTS = CLUSTER_BYTES / 32
    private const val ATTRIBUTE_DIRECTORY = 0x10
    private const val ATTRIBUTE_FILE = 0x20
    private const val LOWERCASE_EXTENSION = 0x10

    fun open(file: File) = SimulatedCard(RandomAccessFile(file, "rw"))

    fun createBlank(file: File) = RandomAccessFile(file, "rw").use { it.setLength(CARD_SECTORS * SECTOR_BYTES) }

    fun format(file: File) {
      file.delete()
      createBlank(file)
      open(file).use { card ->
        card.image.seek(0)
        card.image.write(masterBootRecord())
        card.image.write(ByteArray((PARTITION_START * SECTOR_BYTES - SECTOR_BYTES).toInt()))
        card.image.write(bootSector())
        card.image.write(fsInfo())
        card.writeToBothFats(
          firstCluster = 0,
          entries = sector(16) { putInt(0x0FFFFFF8).putInt(END_OF_CHAIN).putInt(END_OF_CHAIN).putInt(END_OF_CHAIN) },
        )
        card.image.seek(clusterOffset(ROOT_CLUSTER))
        card.image.write(directoryEntry("DCIM", ATTRIBUTE_DIRECTORY, DCIM_CLUSTER, 0, LocalDateTime.now()))
      }
    }

    private fun clusterOffset(cluster: Int): Long =
      (DATA_START + (cluster - 2L) * SECTORS_PER_CLUSTER) * SECTOR_BYTES

    private fun sector(size: Int = SECTOR_BYTES, fill: ByteBuffer.() -> Unit): ByteArray =
      ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private fun masterBootRecord() = sector {
      put(446 + 4, 0x0C) // FAT32 with LBA addressing
      putInt(446 + 8, PARTITION_START.toInt())
      putInt(446 + 12, PARTITION_SECTORS.toInt())
      putShort(510, 0xAA55.toShort())
    }

    private fun bootSector() = sector {
      put(0, 0xEB.toByte()).put(1, 0x58).put(2, 0x90.toByte())
      putShort(11, SECTOR_BYTES.toShort())
      put(13, SECTORS_PER_CLUSTER.toByte())
      putShort(14, RESERVED_SECTORS.toShort())
      put(16, FAT_COUNT.toByte())
      put(21, 0xF8.toByte())
      putInt(32, PARTITION_SECTORS.toInt())
      putInt(36, FAT_SECTORS.toInt())
      putInt(44, ROOT_CLUSTER)
      putShort(48, 1) // FSInfo sector
      put(66, 0x29)
      position(71)
      put("NO NAME    FAT32   ".encodeToByteArray())
      putShort(510, 0xAA55.toShort())
    }

    private fun fsInfo() = sector {
      putInt(0, 0x41615252)
      putInt(484, 0x61417272)
      putInt(FS_INFO_FREE_COUNT, (CLUSTER_COUNT - 2).toInt())
      putInt(FS_INFO_NEXT_FREE, FIRST_FILE_CLUSTER)
      putInt(508, 0xAA550000.toInt())
    }

    private fun directoryEntry(name: String, attribute: Int, cluster: Int, size: Int, modified: LocalDateTime) =
      sector(DIR_ENTRY_BYTES.toInt()) {
        val time = ((modified.hour shl 11) or (modified.minute shl 5) or (modified.second / 2)).toShort()
        val date = (((modified.year - 1980) shl 9) or (modified.monthValue shl 5) or modified.dayOfMonth).toShort()
        put(name.padEnd(11).encodeToByteArray())
        put(attribute.toByte())
        put(if (attribute == ATTRIBUTE_FILE) LOWERCASE_EXTENSION.toByte() else 0)
        putShort(14, time).putShort(16, date)
        putShort(20, (cluster ushr 16).toShort())
        putShort(22, time).putShort(24, date)
        putShort(26, cluster.toShort())
        putInt(28, size)
      }
  }
}
