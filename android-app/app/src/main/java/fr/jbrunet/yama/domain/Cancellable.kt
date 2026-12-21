package fr.jbrunet.yama.domain

import kotlinx.coroutines.CancellationException

/**
 * [runCatching] that never swallows coroutine cancellation: a cancelled load must stop,
 * not turn into a fallback value that overwrites newer state.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
