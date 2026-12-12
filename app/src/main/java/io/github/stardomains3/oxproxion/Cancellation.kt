package io.github.stardomains3.oxproxion

import kotlinx.coroutines.TimeoutCancellationException
import kotlin.coroutines.cancellation.CancellationException

/**
 * True when the surrounding coroutine was cancelled (the user pressed stop, the screen
 * went away). A timeout is also a CancellationException, but it is a failure to report.
 */
val Throwable.isCancellation: Boolean
    get() = this is CancellationException && this !is TimeoutCancellationException

/**
 * First line of a broad `catch` in suspending code: lets a cancellation through instead
 * of handling it like an ordinary failure, so cancelled work actually stops.
 */
fun Throwable.rethrowIfCancelled() {
    if (isCancellation) throw this
}
