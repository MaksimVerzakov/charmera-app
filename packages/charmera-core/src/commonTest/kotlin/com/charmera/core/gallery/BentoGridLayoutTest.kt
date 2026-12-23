package com.charmera.core.gallery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BentoGridLayoutTest {

  @Test
  fun partitionsEveryItemExactlyOnceWithZeroOverlapAcrossAllCounts() {
    for (count in 0..32) {
      for (seed in 0..6) {
        val blocks = BentoGridPlanner.partition(count, seed)
        val seenIndices = mutableListOf<Int>()

        for (block in blocks) {
          val occupied = Array(block.rowCount) { BooleanArray(3) }
          for (cell in block.cells) {
            seenIndices += cell.itemIndex
            assertTrue(cell.col in 0..2, "col out of bounds")
            assertTrue(cell.col + cell.colSpan <= 3, "colSpan overflow")
            assertTrue(cell.row >= 0 && cell.row + cell.rowSpan <= block.rowCount, "rowSpan overflow")
            for (r in cell.row until cell.row + cell.rowSpan) {
              for (c in cell.col until cell.col + cell.colSpan) {
                assertTrue(!occupied[r][c], "Overlapping cell in ${block.variant}")
                occupied[r][c] = true
              }
            }
          }
          // Every 3x3 bento block must fill all 9 grid cells with zero gaps
          if (block.variant != BentoBlockVariant.TrailingRow) {
            assertEquals(3, block.rowCount)
            for (r in 0 until 3) {
              for (c in 0 until 3) {
                assertTrue(occupied[r][c], "Hole in 3x3 block ${block.variant} at ($c,$r)")
              }
            }
          }
        }

        assertEquals((0 until count).toList(), seenIndices)
      }
    }
  }

  @Test
  fun coversAllSevenThreeByThreeVariants() {
    val variantsSeen = mutableSetOf<BentoBlockVariant>()
    val blocks = BentoGridPlanner.partition(itemCount = 60, seed = 0)
    blocks.forEach { variantsSeen += it.variant }

    assertTrue(BentoBlockVariant.Uniform3x3 in variantsSeen)
    assertTrue(BentoBlockVariant.Hero2x3Left in variantsSeen)
    assertTrue(BentoBlockVariant.Hero2x3Right in variantsSeen)
    assertTrue(BentoBlockVariant.Hero3x2Top in variantsSeen)
    assertTrue(BentoBlockVariant.Hero3x2Bottom in variantsSeen)
    assertTrue(BentoBlockVariant.Hero2x2TopLeft in variantsSeen)
    assertTrue(BentoBlockVariant.Hero2x2BottomRight in variantsSeen)
  }
}
