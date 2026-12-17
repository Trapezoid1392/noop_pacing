package com.noop.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PacingEngineTest {

    @Test
    fun `classifies 3 pacing zones accurately`() {
        val cfg = PacingConfig(activityBpm = 80, exertionBpm = 105)
        assertEquals(PacingZone.REST, PacingEngine.classify(79.9, cfg))
        assertEquals(PacingZone.ACTIVITY, PacingEngine.classify(80.0, cfg))
        assertEquals(PacingZone.ACTIVITY, PacingEngine.classify(104.9, cfg))
        assertEquals(PacingZone.EXERTION, PacingEngine.classify(105.0, cfg))
    }

    @Test
    fun `accumulates PacePoints across mixed zones and calculates remaining budget`() {
        val cfg = PacingConfig(
            activityBpm = 80,
            exertionBpm = 105,
            baseDailyBudget = 15.0,
            autoAdjustBudget = false,
            restPtsPerHour = 0.0,
            activityPtsPerHour = 1.0,
            exertionPtsPerHour = 4.0,
            wakeHour = 7,
            bedHour = 22,
        )
        val dayStart = 1_700_000_000L
        // Build 5-minute buckets:
        // 1 hr Rest (0 pts), 2 hr Activity (2.0 pts), 0.5 hr Exertion (2.0 pts) => 4.0 pts total
        val samples = mutableListOf<PacingHrSample>()
        var t = dayStart + 7 * 3600L
        repeat(12) { samples += PacingHrSample(t, 68.0); t += 300L } // 60 min rest
        repeat(24) { samples += PacingHrSample(t, 90.0); t += 300L } // 120 min activity
        repeat(6) { samples += PacingHrSample(t, 115.0); t += 300L } // 30 min exertion

        val summary = PacingEngine.evaluateDay(
            samples = samples,
            config = cfg,
            dayStartTs = dayStart,
            nowTs = t,
            morningHrv = null,
            baselineHrv = null,
            morningRhr = null,
            baselineRhr = null,
        )

        assertEquals(4.0, summary.pointsUsed, 0.05)
        assertEquals(15.0, summary.dailyBudget, 0.01)
        assertEquals(11.0, summary.pointsRemaining, 0.05)
        assertEquals(60.0, summary.restMinutes, 0.1)
        assertEquals(120.0, summary.activityMinutes, 0.1)
        assertEquals(30.0, summary.exertionMinutes, 0.1)
        assertFalse(summary.stability.hasBiometrics)
    }

    @Test
    fun `auto-adjusts daily budget from Morning HRV and RHR Stability score`() {
        val cfg = PacingConfig(baseDailyBudget = 20.0, autoAdjustBudget = true)
        val dayStart = 1_700_000_000L

        // Crash / PEM risk: HRV -35%, RHR +8 bpm -> Stability 1 (45% -> 9.0 pts)
        val crash = PacingEngine.evaluateDay(
            samples = emptyList(), config = cfg, dayStartTs = dayStart, nowTs = dayStart + 36000,
            morningHrv = 32.5, baselineHrv = 50.0, morningRhr = 72.0, baselineRhr = 64.0,
        )
        assertEquals(1, crash.stability.score)
        assertEquals(0.45, crash.stability.multiplier, 0.001)
        assertEquals(9.0, crash.dailyBudget, 0.01)
        assertTrue(crash.stability.hasBiometrics)

        // Optimal: HRV +20%, RHR -3 bpm -> Stability 5 (110% -> 22.0 pts)
        val optimal = PacingEngine.evaluateDay(
            samples = emptyList(), config = cfg, dayStartTs = dayStart, nowTs = dayStart + 36000,
            morningHrv = 60.0, baselineHrv = 50.0, morningRhr = 61.0, baselineRhr = 64.0,
        )
        assertEquals(5, optimal.stability.score)
        assertEquals(1.10, optimal.stability.multiplier, 0.001)
        assertEquals(22.0, optimal.dailyBudget, 0.01)

        // Manual flare-day override takes precedence over auto-budget
        val overrideSummary = PacingEngine.evaluateDay(
            samples = emptyList(), config = cfg, dayStartTs = dayStart, nowTs = dayStart + 36000,
            morningHrv = 60.0, baselineHrv = 50.0, morningRhr = 61.0, baselineRhr = 64.0,
            manualBudgetOverride = 8.0,
        )
        assertEquals(8.0, overrideSummary.dailyBudget, 0.01)
        assertTrue(overrideSummary.budgetIsManualOverride)
    }
}
