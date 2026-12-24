package com.charmera.core.gallery

data class BentoCell(
  val itemIndex: Int,
  val col: Int,
  val row: Int,
  val colSpan: Int,
  val rowSpan: Int,
)

data class BentoBlock(
  /** The block drawn in letters, one letter per tile, with rows separated by `/`. */
  val pattern: String,
  val columns: Int,
  val rowCount: Int,
  val cells: List<BentoCell>,
)

/**
 * Deterministic Google Photos-style bento layout planner. Every block mixes plain tiles with larger
 * ones (`2x2`, `3x2`, `2x3`) and fills its rows without holes.
 *
 * Patterns read like the screen: each letter is one tile, `A` is the newest item, and a letter that
 * repeats across columns or rows is a larger tile.
 */
object BentoGridPlanner {
  const val NARROW_COLUMNS = 3
  const val WIDE_COLUMNS = 6

  private val narrowCycle = templates(
    "AAB/AAC/DEF",
    "AAA/AAA/BCD",
    "ABC/DEF/GHI",
    "AAB/AAC/AAD",
    "ABC/DFF/EFF",
    "ABC/DDD/DDD",
    "ADD/BDD/CDD",
  )
  private val narrowSixItems = templates("AAB/AAC/DEF", "ABC/DFF/EFF")
  private val narrowFourItems = templates("AAA/AAA/BCD", "AAB/AAC/AAD", "ABC/DDD/DDD", "ADD/BDD/CDD")
  private val narrowRows = templates("A..", "AB.", "ABC")

  private val wideCycle = templates(
    "AAABCD/AAAEFG",
    "AABCDD/AAEFDD/GHIJDD",
    "ABCCDE/FGCCHI",
    "AABCCC/AADCCC/AAEFGH",
    "ABCDEF",
    "ABCDEE/FGHIEE",
    "AAABCC/AAADCC/EFGHCC",
    "AABCDD/AAEFDD/AAGHIJ",
    "ABCDDD/EFGDDD",
  )

  /** The last block, by how many items are left, so that a wide gallery never ends in a gap. */
  private val wideEndings = templates(
    "AAA.../AAA...",
    "AAABBB/AAABBB",
    "AABBCC/AABBCC",
    "AAABBC/AAABBD",
    "AABBCC/AABBCC/AADECC",
    "AABBCD/AABBEF",
    "AAABCD/AAAEFG",
    "AABCCC/AADCCC/AAEFGH",
    "ABCCDE/FGCCHI",
    "AABCDD/AAEFDD/GHIJDD",
  ).associateBy { it.cells.size }

  fun partition(
    itemCount: Int,
    seed: Int = 0,
    columns: Int = NARROW_COLUMNS,
  ): List<BentoBlock> {
    require(columns == NARROW_COLUMNS || columns == WIDE_COLUMNS) { "No bento patterns for $columns columns" }
    val blocks = mutableListOf<BentoBlock>()
    var cursor = 0
    val safeSeed = seed and 0x7FFFFFFF

    while (cursor < itemCount) {
      val remaining = itemCount - cursor
      val turn = safeSeed + blocks.size
      val template = if (columns == WIDE_COLUMNS) wideTemplate(remaining, turn) else narrowTemplate(remaining, turn)
      blocks += template.copy(cells = template.cells.map { it.copy(itemIndex = cursor + it.itemIndex) })
      cursor += template.cells.size
    }

    return blocks
  }

  private fun narrowTemplate(remaining: Int, turn: Int): BentoBlock = when {
    remaining >= 9 -> narrowCycle.atTurn(turn)
    remaining >= 6 -> narrowSixItems.atTurn(turn)
    remaining >= 4 -> narrowFourItems.atTurn(turn)
    else -> narrowRows[remaining - 1]
  }

  private fun wideTemplate(remaining: Int, turn: Int): BentoBlock =
    wideEndings[remaining]
      // A single item left over is the only count that can't fill a block
      ?: wideCycle.indices.map { wideCycle.atTurn(turn + it) }.first { remaining - it.cells.size > 1 }

  private fun List<BentoBlock>.atTurn(turn: Int) = this[turn % size]

  private fun templates(vararg patterns: String): List<BentoBlock> = patterns.map { pattern ->
    val rows = pattern.split('/')
    val letters = rows.joinToString("").filter { it != '.' }.toSet().sorted()
    BentoBlock(
      pattern = pattern,
      columns = rows.first().length,
      rowCount = rows.size,
      cells = letters.mapIndexed { index, letter ->
        val rowsWithLetter = rows.indices.filter { letter in rows[it] }
        val line = rows[rowsWithLetter.first()]
        BentoCell(
          itemIndex = index,
          col = line.indexOf(letter),
          row = rowsWithLetter.first(),
          colSpan = line.count { it == letter },
          rowSpan = rowsWithLetter.size,
        )
      },
    )
  }
}
