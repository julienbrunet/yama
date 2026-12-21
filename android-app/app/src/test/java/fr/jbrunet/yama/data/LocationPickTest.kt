package fr.jbrunet.yama.data

import fr.jbrunet.yama.data.location.pickLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationPickTest {
    private data class Fix(val elapsedMs: Long, val accuracy: Float?)

    @Test
    fun staleAndImpreciseFixesAreRejected() {
        val now = 10_000_000L
        val fixes = listOf(
            Fix(now - 3 * 60 * 60_000L, 10f), // too old
            Fix(now - 60_000L, 50_000f), // too imprecise
            Fix(now - 5 * 60_000L, 100f),
        )
        assertEquals(fixes[2], pickLocation(fixes, 30 * 60_000L, now, { it.elapsedMs }, { it.accuracy }))
        assertNull(pickLocation(fixes.take(2), 30 * 60_000L, now, { it.elapsedMs }, { it.accuracy }))
    }

    @Test
    fun futureFixIsRejected() {
        val now = 1_000_000L
        assertNull(pickLocation(listOf(Fix(now + 60_000L, 10f)), 30 * 60_000L, now, { it.elapsedMs }, { it.accuracy }))
    }
}
