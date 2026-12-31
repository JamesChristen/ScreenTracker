package com.screentracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetFitTest {
    private fun fit(height: Int, wanted: Int = 3, scale: Float = 1f, unlocks: Boolean = false, chart: Boolean = false) =
        WidgetFit.of(height.toFloat(), scale, wanted, unlocks, chart)

    @Test fun smallestTwoByTwoListsThreeApps() {
        assertEquals(WidgetFit(compact = true, showChart = false, rows = 3), fit(110))
    }

    @Test fun roomyLayoutWhenEverythingFits() {
        assertEquals(WidgetFit(compact = false, showChart = false, rows = 3), fit(150))
    }

    @Test fun oneRowHighShowsOnlyTheTotal() {
        assertEquals(0, fit(50).rows)
    }

    @Test fun largeFontsDropAppsRatherThanClipThem() {
        assertTrue(fit(110, scale = 1.5f).rows in 1..2)
    }

    @Test fun appsComeBeforeTheChart() {
        val small = fit(150, chart = true)
        assertFalse(small.showChart)
        assertEquals(3, small.rows)
        assertEquals(WidgetFit(compact = false, showChart = true, rows = 5), fit(240, wanted = 5, chart = true))
    }

    @Test fun totalOnlyKeepsTheRoomyLayout() {
        assertEquals(WidgetFit(compact = false, showChart = false, rows = 0), fit(110, wanted = 0))
    }
}
