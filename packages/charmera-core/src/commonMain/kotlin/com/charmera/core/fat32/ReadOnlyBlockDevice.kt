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
