package com.charmera.core

import kotlin.random.Random

/**
 * Runs [check] on many damaged copies of [original]: cut off at every length, and with random bytes
 * changed. The seed is fixed, so a failure is repeatable, and the message says which copy broke.
 */
internal fun forEachDamagedCopy(original: ByteArray, changedCopies: Int = 4_000, check: (ByteArray) -> Unit) {
  val cutStep = maxOf(1, original.size / 1_000)
  for (length in 0 until original.size step cutStep) {
    runCheck("cut to $length bytes") { check(original.copyOf(length)) }
  }

  val random = Random(1987)
  repeat(changedCopies) { copyIndex ->
    val damaged = original.copyOf()
    repeat(random.nextInt(1, 9)) {
      // Extreme values are the likeliest to break size and offset arithmetic.
      damaged[random.nextInt(damaged.size)] = when (random.nextInt(4)) {
        0 -> 0x00
        1 -> 0xFF.toByte()
        2 -> 0x7F
        else -> random.nextInt(256).toByte()
      }
    }
    runCheck("changed copy $copyIndex") { check(damaged) }
  }
}

private fun runCheck(description: String, block: () -> Unit) {
  try {
    block()
  } catch (t: Throwable) {
    throw AssertionError("Damaged input ($description) was not handled: $t", t)
  }
}
