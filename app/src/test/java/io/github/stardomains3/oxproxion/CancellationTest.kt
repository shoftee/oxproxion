package io.github.stardomains3.oxproxion

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class CancellationTest {

    private fun timeout(): TimeoutCancellationException = runBlocking {
        try {
            withTimeout(1) { delay(1_000) }
            error("expected a timeout")
        } catch (e: TimeoutCancellationException) {
            e
        }
    }

    @Test
    fun `a cancelled coroutine counts as cancellation`() {
        assertEquals(true, CancellationException("stopped").isCancellation)
    }

    @Test
    fun `a timeout is a failure, not a cancellation`() {
        assertEquals(false, timeout().isCancellation)
    }

    @Test
    fun `ordinary failures are not cancellation`() {
        assertEquals(false, IOException("network").isCancellation)
    }

    @Test
    fun `rethrowIfCancelled throws only for cancellation`() {
        assertThrows(CancellationException::class.java) {
            CancellationException("stopped").rethrowIfCancelled()
        }
        IOException("network").rethrowIfCancelled()
        timeout().rethrowIfCancelled()
    }
}
