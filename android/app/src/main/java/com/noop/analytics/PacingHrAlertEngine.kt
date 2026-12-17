package com.noop.analytics

/**
 * Pure ME/CFS heart-rate pacing alert state machine.
 *
 * Mirrors `HRCeilingAlertEngine` (`.pacing` mode) in `Packages/StrandAnalytics`:
 * - Requires heart rate to stay at or above [ceilingBpm] continuously for [breachDwellSec] (default 90s)
 *   before firing the first [Cue.WARNING].
 * - Once active, repeats [Cue.WARNING] every [repeatIntervalSec] (default 15s) with NO warning cap
 *   until heart rate drops to `<= ceilingBpm - recoveryHysteresisBpm` and holds for [recoveryDwellSec].
 * - Tolerates brief sensor dropouts up to [maxSampleGapSec] (5s); longer gaps or null readings reset
 *   incomplete breach/recovery dwell timers and anchor repeat timing so reconnects never false-buzz.
 */
class PacingHrAlertEngine(
    private val breachDwellSec: Int = DEFAULT_BREACH_DWELL_SEC,
    private val repeatIntervalSec: Int = DEFAULT_REPEAT_INTERVAL_SEC,
    private val recoveryDwellSec: Int = DEFAULT_RECOVERY_DWELL_SEC,
    private val recoveryHysteresisBpm: Double = DEFAULT_RECOVERY_HYSTERESIS_BPM,
    private val maxSampleGapSec: Int = DEFAULT_MAX_SAMPLE_GAP_SEC,
) {
    companion object {
        const val DEFAULT_BREACH_DWELL_SEC = 90
        const val DEFAULT_REPEAT_INTERVAL_SEC = 15
        const val DEFAULT_RECOVERY_DWELL_SEC = 15
        const val DEFAULT_RECOVERY_HYSTERESIS_BPM = 3.0
        const val DEFAULT_MAX_SAMPLE_GAP_SEC = 5
    }

    enum class Cue { WARNING, RECOVERED }

    private var breachSince: Long? = null
    private var recoverySince: Long? = null
    private var lastWarningAt: Long? = null
    private var lastSampleAt: Long? = null

    var warningCount: Int = 0
        private set

    val episodeActive: Boolean
        get() = warningCount > 0

    fun breachElapsedSec(nowSec: Long): Int {
        val since = breachSince ?: return 0
        return (nowSec - since).coerceAtLeast(0L).toInt()
    }

    fun update(nowSec: Long, bpm: Int?, ceilingBpm: Double, enabled: Boolean): Cue? {
        if (!enabled || ceilingBpm < 40.0 || ceilingBpm > 220.0) {
            reset()
            return null
        }
        if (bpm == null || bpm < 30 || bpm > 220) {
            breachSince = null
            recoverySince = null
            lastSampleAt = nowSec
            if (episodeActive) lastWarningAt = nowSec
            return null
        }

        val prev = lastSampleAt
        if (prev != null && nowSec - prev > maxSampleGapSec) {
            breachSince = null
            recoverySince = null
            if (episodeActive) lastWarningAt = nowSec
        }
        lastSampleAt = nowSec

        val value = bpm.toDouble()
        if (!episodeActive) {
            recoverySince = null
            if (value < ceilingBpm) {
                breachSince = null
                return null
            }
            val since = breachSince ?: nowSec.also { breachSince = it }
            if (nowSec - since < breachDwellSec.coerceAtLeast(0)) {
                return null
            }
            warningCount = 1
            lastWarningAt = nowSec
            return Cue.WARNING
        }

        val recoveryCeiling = ceilingBpm - recoveryHysteresisBpm
        if (value <= recoveryCeiling) {
            val since = recoverySince ?: nowSec.also { recoverySince = it }
            if (nowSec - since >= recoveryDwellSec) {
                reset()
                return Cue.RECOVERED
            }
            return null
        }

        recoverySince = null
        val lastWarn = lastWarningAt ?: return null
        val interval = repeatIntervalSec.coerceAtLeast(1)
        if (value >= ceilingBpm && nowSec - lastWarn >= interval) {
            warningCount += 1
            lastWarningAt = nowSec
            return Cue.WARNING
        }
        return null
    }

    fun reset() {
        breachSince = null
        recoverySince = null
        lastWarningAt = null
        lastSampleAt = null
        warningCount = 0
    }
}
