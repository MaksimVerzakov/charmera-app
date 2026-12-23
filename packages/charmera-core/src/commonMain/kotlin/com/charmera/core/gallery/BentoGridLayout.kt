package com.charmera.core.gallery

enum class BentoBlockVariant {
  Uniform3x3,
  Hero2x3Left,
  Hero2x3Right,
  Hero3x2Top,
  Hero3x2Bottom,
  Hero2x2TopLeft,
  Hero2x2BottomRight,
  TrailingRow,
}

data class BentoCell(
  val itemIndex: Int,
  val col: Int,
  val row: Int,
  val colSpan: Int,
  val rowSpan: Int,
)

data class BentoBlock(
  val variant: BentoBlockVariant,
  val rowCount: Int,
  val cells: List<BentoCell>,
)

/**
 * Deterministic Google Photos-style 3-column bento layout planner supporting all 7 3x3 block
 * variations plus clean trailing rows for remaining 1-3 items.
 */
object BentoGridPlanner {
  private val fullCycle = listOf(
    BentoBlockVariant.Hero2x2TopLeft,
    BentoBlockVariant.Hero3x2Top,
    BentoBlockVariant.Uniform3x3,
    BentoBlockVariant.Hero2x3Left,
    BentoBlockVariant.Hero2x2BottomRight,
    BentoBlockVariant.Hero3x2Bottom,
    BentoBlockVariant.Hero2x3Right,
  )

  private val sixItemVariants = listOf(
    BentoBlockVariant.Hero2x2TopLeft,
    BentoBlockVariant.Hero2x2BottomRight,
  )

  private val fourItemVariants = listOf(
    BentoBlockVariant.Hero3x2Top,
    BentoBlockVariant.Hero2x3Left,
    BentoBlockVariant.Hero3x2Bottom,
    BentoBlockVariant.Hero2x3Right,
  )

  fun partition(
    itemCount: Int,
    seed: Int = 0,
  ): List<BentoBlock> {
    if (itemCount <= 0) return emptyList()
    val blocks = mutableListOf<BentoBlock>()
    var cursor = 0
    var blockIndex = 0
    val safeSeed = seed and 0x7FFFFFFF

    while (cursor < itemCount) {
      val remaining = itemCount - cursor
      val variant = when {
        remaining >= 9 -> fullCycle[(safeSeed + blockIndex) % fullCycle.size]
        remaining >= 6 -> sixItemVariants[(safeSeed + blockIndex) % sixItemVariants.size]
        remaining >= 4 -> fourItemVariants[(safeSeed + blockIndex) % fourItemVariants.size]
        else -> BentoBlockVariant.TrailingRow
      }

      val block = buildBlock(variant, cursor, remaining)
      blocks += block
      cursor += block.cells.size
      blockIndex++
    }

    return blocks
  }

  private fun buildBlock(
    variant: BentoBlockVariant,
    startIndex: Int,
    remaining: Int,
  ): BentoBlock = when (variant) {
    BentoBlockVariant.Uniform3x3 -> {
      val cells = List(9) { i ->
        BentoCell(
          itemIndex = startIndex + i,
          col = i % 3,
          row = i / 3,
          colSpan = 1,
          rowSpan = 1,
        )
      }
      BentoBlock(variant = variant, rowCount = 3, cells = cells)
    }

    BentoBlockVariant.Hero2x3Left -> {
      // One 2x3 vertical hero on left + three 1x1 squares stacked on right
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 2, rowSpan = 3),
          BentoCell(startIndex + 1, col = 2, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 2, row = 1, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 2, row = 2, colSpan = 1, rowSpan = 1),
        ),
      )
    }

    BentoBlockVariant.Hero2x3Right -> {
      // Three 1x1 squares stacked on left + one 2x3 vertical hero on right
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 1, col = 0, row = 1, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 0, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 1, row = 0, colSpan = 2, rowSpan = 3),
        ),
      )
    }

    BentoBlockVariant.Hero3x2Top -> {
      // One 3x2 wide hero on top + three 1x1 squares along bottom
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 3, rowSpan = 2),
          BentoCell(startIndex + 1, col = 0, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 1, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 2, row = 2, colSpan = 1, rowSpan = 1),
        ),
      )
    }

    BentoBlockVariant.Hero3x2Bottom -> {
      // Three 1x1 squares along top + one 3x2 wide hero on bottom
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 1, col = 1, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 2, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 0, row = 1, colSpan = 3, rowSpan = 2),
        ),
      )
    }

    BentoBlockVariant.Hero2x2TopLeft -> {
      // One 2x2 square at top-left + 5 regular squares on right and bottom
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 2, rowSpan = 2),
          BentoCell(startIndex + 1, col = 2, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 2, row = 1, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 0, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 4, col = 1, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 5, col = 2, row = 2, colSpan = 1, rowSpan = 1),
        ),
      )
    }

    BentoBlockVariant.Hero2x2BottomRight -> {
      // 5 regular squares on top and left + one 2x2 square at bottom-right
      BentoBlock(
        variant = variant,
        rowCount = 3,
        cells = listOf(
          BentoCell(startIndex, col = 0, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 1, col = 1, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 2, col = 2, row = 0, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 3, col = 0, row = 1, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 4, col = 0, row = 2, colSpan = 1, rowSpan = 1),
          BentoCell(startIndex + 5, col = 1, row = 1, colSpan = 2, rowSpan = 2),
        ),
      )
    }

    BentoBlockVariant.TrailingRow -> {
      val count = remaining.coerceIn(1, 3)
      val cells = List(count) { i ->
        BentoCell(
          itemIndex = startIndex + i,
          col = i,
          row = 0,
          colSpan = 1,
          rowSpan = 1,
        )
      }
      BentoBlock(variant = variant, rowCount = 1, cells = cells)
    }
  }
}
