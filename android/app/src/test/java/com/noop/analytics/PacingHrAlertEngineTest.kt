package com.noop.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacingHrAlertEngineTest {

    @Test
    fun `does not vibrate before 90 seconds then vibrates every 15 seconds unbounded`() {
        val engine = PacingHrAlertEngine(breachDwellSec = 90, repeatIntervalSec = 15)
        val ceiling = 105.0

        // Seconds 0..89 above ceiling -> silent while counting dwell
        for (sec in 0L..89L) {
            assertNull("Should stay silent at ${sec}s", engine.update(sec, 112, ceiling, enabled = true))
            assertFalse(engine.episodeActive)
            assertEquals(sec.toInt(), engine.breachElapsedSec(sec))
        }

        // Second 90 -> first warning fires
        assertEquals(PacingHrAlertEngine.Cue.WARNING, engine.update(90L, 112, ceiling, enabled = true))
        assertTrue(engine.episodeActive)
        assertEquals(1, engine.warningCount)

        // Continues vibrating every 15 seconds with no 3-warning cap (test 6 repeats: 105, 120, 135, 150, 165, 180)
        val repeatTimes = mutableListOf<Long>()
        for (sec in 91L..180L) {
            if (engine.update(sec, 112, ceiling, enabled = true) == PacingHrAlertEngine.Cue.WARNING) {
                repeatTimes += sec
            }
        }
        assertEquals(listOf(105L, 120L, 135L, 150L, 165L, 180L), repeatTimes)
        assertEquals(7, engine.warningCount)
    }

    @Test
    fun `dipping below ceiling before 90s resets dwell timer`() {
        val engine = PacingHrAlertEngine(breachDwellSec = 90, repeatIntervalSec = 15)
        val ceiling = 105.0

        for (sec in 0L..60L) {
            assertNull(engine.update(sec, 110, ceiling, enabled = true))
        }
        assertEquals(60, engine.breachElapsedSec(60L))

        // Drop below ceiling at 61s -> dwell resets
        assertNull(engine.update(61L, 100, ceiling, enabled = true))
        assertEquals(0, engine.breachElapsedSec(61L))

        // Re-breach at 62s -> must wait a full 90s again (fires at 152s, not 90s)
        for (sec in 62L..151L) {
            assertNull("Should not fire early at ${sec}s", engine.update(sec, 110, ceiling, enabled = true))
        }
        assertEquals(PacingHrAlertEngine.Cue.WARNING, engine.update(152L, 110, ceiling, enabled = true))
    }

    @Test
    fun `stops vibrating and emits recovery cue once HR returns to safe range with hysteresis`() {
        val engine = PacingHrAlertEngine(breachDwellSec = 90, repeatIntervalSec = 15)
        val ceiling = 105.0

        for (sec in 0L..90L) engine.update(sec, 115, ceiling, enabled = true)
        assertTrue(engine.episodeActive)

        // 103 BPM is inside 3-BPM hysteresis band (105 - 3 = 102) -> neither warns nor recovers
        for (sec in 91L..120L) {
            assertNull(engine.update(sec, 103, ceiling, enabled = true))
            assertTrue(engine.episodeActive)
        }

        // 102 BPM for 15 seconds (121..136) -> recovers at 136s
        for (sec in 121L..135L) {
            assertNull(engine.update(sec, 102, ceiling, enabled = true))
        }
        assertEquals(PacingHrAlertEngine.Cue.RECOVERED, engine.update(136L, 102, ceiling, enabled = true))
        assertFalse(engine.episodeActive)
    }

    @Test
    fun `brief 3s gap preserves dwell while long disconnect resets safely`() {
        val engine = PacingHrAlertEngine(breachDwellSec = 90, repeatIntervalSec = 15)
        val ceiling = 105.0

        for (sec in 0L..50L) assertNull(engine.update(sec, 112, ceiling, enabled = true))
        // 3s gap (50 -> 53) is within maxSampleGapSec (5s) -> dwell continues
        for (sec in 53L..89L) assertNull(engine.update(sec, 112, ceiling, enabled = true))
        assertEquals(PacingHrAlertEngine.Cue.WARNING, engine.update(90L, 112, ceiling, enabled = true))

        // Reset and test long 30s disconnect before first buzz -> dwell resets cleanly
        engine.reset()
        for (sec in 0L..50L) assertNull(engine.update(sec, 112, ceiling, enabled = true))
        assertNull(engine.update(80L, 112, ceiling, enabled = true))
        assertEquals(0, engine.breachElapsedSec(80L))
    }
}
