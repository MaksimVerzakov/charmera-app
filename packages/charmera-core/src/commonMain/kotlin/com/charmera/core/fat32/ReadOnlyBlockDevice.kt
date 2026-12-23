package com.charmera.core.fat32

/**
 * Strictly read-only block storage abstraction (SECURITY.md §1).
 * Intentionally exposes NO write, erase, or trim operations so camera storage
 * cannot be modified at the protocol layer.
 */
interface ReadOnlyBlockDevice {
  val blockSizeBytes: Int
  val blockCount: Long

  /**
   * Reads [blockCount] contiguous blocks starting at [startLba] into [dest] at [destOffset].
   * Returns total bytes read, or throws on I/O failure.
   */
  fun readBlocks(
    startLba: Long,
    blockCount: Int,
    dest: ByteArray,
    destOffset: Int = 0,
  ): Int
}

/**
 * Reads every requested block or throws. A short read leaves stale or zeroed bytes in [dest], which
 * would otherwise be mistaken for real FAT, directory, or file content (and written back on delete).
 */
internal fun ReadOnlyBlockDevice.readBlocksFully(
  startLba: Long,
  blockCount: Int,
  dest: ByteArray,
  destOffset: Int = 0,
) {
  val expectedBytes = blockCount * blockSizeBytes
  val readBytes = readBlocks(startLba, blockCount, dest, destOffset)
  check(readBytes == expectedBytes) {
    "Short read from camera storage at LBA $startLba ($readBytes of $expectedBytes bytes)."
  }
}
