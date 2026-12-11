package com.screentracker.usage

import android.app.usage.UsageEvents.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionBuilderTest {
    private fun build(vararg events: Triple<Int, String?, Long>) =
        SessionBuilder(null, null).apply { events.forEach { (t, p, ms) -> accept(t, p, ms) } }.finish()

    @Test fun pauseThenResumeOfSameAppWithinGapIsOneSession() {
        val r = build(
            Triple(Event.ACTIVITY_RESUMED, "a", 0),
            Triple(Event.ACTIVITY_PAUSED, "a", 10_000),
            Triple(Event.ACTIVITY_RESUMED, "a", 11_000),
            Triple(Event.ACTIVITY_PAUSED, "a", 20_000),
            Triple(Event.ACTIVITY_RESUMED, "b", 20_100),
            Triple(Event.SCREEN_NON_INTERACTIVE, null, 30_000),
        )
        assertEquals(listOf(Triple("a", 0L, 20_000L), Triple("b", 20_100L, 30_000L)), r.sessions)
        assertEquals(null, r.openPackage)
    }

    @Test fun openSessionCarriesOverAndUnlocksAreCounted() {
        val r = build(
            Triple(Event.KEYGUARD_HIDDEN, null, 0),
            Triple(Event.ACTIVITY_RESUMED, "a", 1_000),
        )
        assertEquals(emptyList<Triple<String, Long, Long>>(), r.sessions)
        assertEquals("a", r.openPackage)
        assertEquals(1_000L, r.openSinceMs)
        assertEquals(listOf(0L), r.unlocks)
    }
}
