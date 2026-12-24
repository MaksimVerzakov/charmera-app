package com.charmera.core.gallery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BentoGridLayoutTest {

  private val columnCounts = listOf(BentoGridPlanner.NARROW_COLUMNS, BentoGridPlanner.WIDE_COLUMNS)

  /** Fails on overlaps and on tiles outside the block, and returns how many squares stay empty. */
  private fun emptySquares(block: BentoBlock): Int {
    val occupied = Array(block.rowCount) { BooleanArray(block.columns) }
    for (cell in block.cells) {
      for (r in cell.row until cell.row + cell.rowSpan) {
        for (c in cell.col until cell.col + cell.colSpan) {
          assertTrue(!occupied[r][c], "Overlapping cell in ${block.pattern}")
          occupied[r][c] = true
        }
      }
    }
    return occupied.sumOf { row -> row.count { !it } }
  }

  @Test
  fun placesEveryItemOnceInOrderWithoutOverlap() {
    for (columns in columnCounts) {
      for (count in 0..120) {
        for (seed in 0..9) {
          val blocks = BentoGridPlanner.partition(count, seed, columns)
          assertEquals((0 until count).toList(), blocks.flatMap { it.cells }.map { it.itemIndex })
          for ((idx, block) in blocks.withIndex()) {
            assertEquals(columns, block.columns)
            val gaps = emptySquares(block)
            if (idx < blocks.lastIndex) assertEquals(0, gaps, "Hole in ${block.pattern}")
          }
        }
      }
    }
  }

  @Test
  fun wideGalleryEndsWithoutAGap() {
    for (count in 2..120) {
      for (seed in 0..9) {
        val last = BentoGridPlanner.partition(count, seed, BentoGridPlanner.WIDE_COLUMNS).last()
        assertEquals(0, emptySquares(last), "Gap at the end with $count items: ${last.pattern}")
      }
    }
  }

  @Test
  fun bothWidthsMixPlainAndLargerTiles() {
    for (columns in columnCounts) {
      val sizes = BentoGridPlanner.partition(itemCount = 100, columns = columns)
        .flatMap { it.cells }
        .map { it.colSpan to it.rowSpan }
        .toSet()
      assertEquals(setOf(1 to 1, 2 to 2, 3 to 2, 2 to 3), sizes)
    }
  }
}
