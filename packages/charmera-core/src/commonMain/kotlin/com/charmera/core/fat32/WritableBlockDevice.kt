package com.charmera.core.fat32

/**
 * Opt-in writable block storage extension used ONLY for user-confirmed cleanup of already-synced
 * files on Kodak Charmera microSD storage (SECURITY.md §1).
 *
 * Normal sync and media reading continue to depend solely on [ReadOnlyBlockDevice].
 */
interface WritableBlockDevice : ReadOnlyBlockDevice {
  /**
   * Writes [blockCount] contiguous blocks starting at [startLba] from [src] at [srcOffset].
   * Implementations MUST reject LBA 0 (MBR) and out-of-bounds ranges.
   */
  fun writeBlocks(
    startLba: Long,
    blockCount: Int,
    src: ByteArray,
    srcOffset: Int = 0,
  )

  /** Best-effort device cache flush after completing FAT32 unlink operations. */
  fun flush() {}
}
