package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PemSymptomStoreTest {

    @Test
    fun `analyzes 24 to 72 hour delayed PEM triggers before crash days`() {
        val entries = listOf(
            PemDayEntry("2026-12-15", crashLevel = 0, pacePointsSpent = 12.0, exertionMinutes = 4.0, dailyBudget = 15.0),
            PemDayEntry("2026-12-16", crashLevel = 0, pacePointsSpent = 18.5, exertionMinutes = 16.0, dailyBudget = 15.0),
            PemDayEntry("2026-12-17", crashLevel = 0, pacePointsSpent = 10.0, exertionMinutes = 2.0, dailyBudget = 15.0),
            PemDayEntry("2026-12-18", crashLevel = 2, fatigue = 3, brainFog = 2, orthostatic = 2),
        )

        val summary = PemTriggerAnalyzer.analyze(entries, "2026-12-18")
        assertEquals(1, summary.crashDayCount30d)
        assertEquals(3, summary.latestCrashWindow.size)
        // 48h prior (2026-12-16) was the over-budget peak
        val lag48 = summary.latestCrashWindow.first { it.lagHours == 48 }
        assertEquals("2026-12-16", lag48.dayKey)
        assertEquals(18.5, lag48.pacePointsSpent!!, 0.01)
        assertTrue(lag48.overBudget)
        assertEquals(18.5, summary.avgPeakPtsBeforeCrash!!, 0.01)
        assertEquals(16.0, summary.avgPeakExertionMinBeforeCrash!!, 0.01)
    }

    @Test
    fun `serializes and deserializes PemDayEntry list cleanly`() {
        val list = listOf(
            PemDayEntry("2026-12-18", crashLevel = 2, fatigue = 3, brainFog = 2, orthostatic = 1, pacePointsSpent = 14.2, exertionMinutes = 9.0, dailyBudget = 15.0, stabilityScore = 3),
        )
        val raw = PemSymptomStore.serialize(list)
        val decoded = PemSymptomStore.deserialize(raw)
        assertEquals(list, decoded)
    }
}
