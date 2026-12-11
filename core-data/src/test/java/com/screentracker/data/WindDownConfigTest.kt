package com.screentracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class WindDownConfigTest {
    private val zone = ZoneOffset.UTC
    private fun ms(h: Int, m: Int, day: Int = 10) =
        LocalDateTime.of(2026, 12, day, h, m).toInstant(zone).toEpochMilli()

    @Test fun windowCrossingMidnight() {
        val c = WindDownConfig(enabled = true, startMinute = 22 * 60, endMinute = 7 * 60)
        assertTrue(c.inWindow(23 * 60))
        assertTrue(c.inWindow(0))
        assertTrue(c.inWindow(6 * 60 + 59))
        assertFalse(c.inWindow(7 * 60))
        assertFalse(c.inWindow(12 * 60))
        assertTrue(c.inWindow(22 * 60))
    }

    @Test fun windowSameDay() {
        val c = WindDownConfig(startMinute = 13 * 60, endMinute = 14 * 60)
        assertTrue(c.inWindow(13 * 60 + 30))
        assertFalse(c.inWindow(14 * 60))
        assertFalse(c.inWindow(12 * 60))
    }

    @Test fun zeroLengthWindowIsOff() {
        assertFalse(WindDownConfig(startMinute = 600, endMinute = 600).inWindow(600))
    }

    @Test fun disabledOrPausedIsInactive() {
        val now = ms(23, 0)
        assertFalse(WindDownConfig(enabled = false).isActive(now, zone))
        assertTrue(WindDownConfig(enabled = true).isActive(now, zone))
        assertFalse(WindDownConfig(enabled = true, pausedUntilMs = now + 1).isActive(now, zone))
        assertTrue(WindDownConfig(enabled = true, pausedUntilMs = now).isActive(now, zone))
    }

    @Test fun windowEndIsNextMorning() {
        val c = WindDownConfig(enabled = true)
        assertEquals(ms(7, 0, day = 11), c.windowEndMs(ms(23, 0), zone))
        assertEquals(ms(7, 0, day = 10), c.windowEndMs(ms(2, 0), zone))
    }
}
