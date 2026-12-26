package com.charmera.app.data.media

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform

private const val ATTEMPTS = 5
private const val RETRY_DELAY_MS = 1_000L

/**
 * Loads the gallery again for each change, one load at a time. Changes during a load lead to one more load
 * after it, so an old result can't replace a newer one. When [minIntervalMs] is positive, rapid bursts of
 * changes (such as items arriving during a sync) coalesce during the cooldown after each emission instead of
 * hammering MediaStore back-to-back, while isolated changes still reload immediately. When loading keeps
 * failing, nothing is emitted.
 */
fun <T> Flow<Unit>.reloading(
  minIntervalMs: Long = 0L,
  load: suspend () -> T,
): Flow<T> = conflate().transform {
  repeat(ATTEMPTS) { attempt ->
    if (attempt > 0) delay(RETRY_DELAY_MS)
    val loaded = try {
      Result.success(load())
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
    if (loaded.isSuccess) {
      emit(loaded.getOrThrow())
      if (minIntervalMs > 0L) delay(minIntervalMs)
      return@transform
    }
  }
}
