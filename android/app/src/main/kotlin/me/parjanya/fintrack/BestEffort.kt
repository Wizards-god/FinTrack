// For calls whose failure must not matter: a retry later, or nothing at all, is the plan.

package me.parjanya.fintrack

import kotlinx.coroutines.CancellationException

/**
 * Runs [block] and carries on if it fails; the failure is dropped and the answer is null.
 * Unlike runCatching, a cancelled coroutine is let through: swallowing that would keep work
 * running after the screen or the job that started it has gone.
 */
@IgnorableReturnValue
inline fun <T> bestEffort(block: () -> T): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
