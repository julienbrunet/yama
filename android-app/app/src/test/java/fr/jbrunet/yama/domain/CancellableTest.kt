package fr.jbrunet.yama.domain

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CancellableTest {
    @Test
    fun cancellationIsRethrownNotCaptured() {
        try {
            runCatchingCancellable { throw CancellationException("cancelled") }
            fail("CancellationException must propagate")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun otherFailuresAreCaptured() {
        val result = runCatchingCancellable { error("boom") }
        assertTrue(result.isFailure)
        assertEquals(42, runCatchingCancellable { 42 }.getOrNull())
    }
}
