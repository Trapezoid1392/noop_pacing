package com.noop.analytics

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** ME/CFS heart-rate pacing zones modeled after Visible's 3-zone energy pacing system. */
enum class PacingZone(val wire: String) {
    REST("rest"),
    ACTIVITY("activity"),
    EXERTION("exertion"),
}

/** Morning autonomic stability score (1–5) from morning HRV and RHR vs personal baseline. */
data class MorningStability(
    val score: Int,
    val multiplier: Double,
    val hasBiometrics: Boolean,
    val hrvDeltaPct: Double?,
    val rhrDeltaBpm: Double?,
)

/** Configuration for PacePoints accumulation and budget scaling. */
data class PacingConfig(
    val activityBpm: Int = 80,
    val exertionBpm: Int = 105,
    val baseDailyBudget: Double = 15.0,
    val autoAdjustBudget: Boolean = true,
    val restPtsPerHour: Double = 0.0,
    val activityPtsPerHour: Double = 1.0,
    val exertionPtsPerHour: Double = 4.0,
    val wakeHour: Int = 7,
    val bedHour: Int = 22,
) {
    val safeExertionBpm: Int = exertionBpm.coerceIn(50, 200)
    val safeActivityBpm: Int = activityBpm.coerceIn(40, safeExertionBpm - 5)
    val safeBaseBudget: Double = max(1.0, baseDailyBudget)
    val safeWakeHour: Int = wakeHour.coerceIn(0, 22)
    val safeBedHour: Int = bedHour.coerceIn(safeWakeHour + 1, 24)
}

/** A single timestamped HR sample (unix epoch seconds + BPM). */
data class PacingHrSample(val ts: Long, val bpm: Double)

/** One cumulative point along the day's PacePoints curve. */
data class PaceCurvePoint(val ts: Long, val cumulativePoints: Double)

/** Full evaluated pacing snapshot for one day. */
data class PacingDaySummary(
    val pointsUsed: Double,
    val dailyBudget: Double,
    val pointsRemaining: Double,
    val percentUsed: Double,
    val idealPaceNow: Double,
    val restMinutes: Double,
    val activityMinutes: Double,
    val exertionMinutes: Double,
    val stability: MorningStability,
    val budgetIsManualOverride: Boolean,
    val curve: List<PaceCurvePoint>,
)

/**
 * Pure Visible-style ME/CFS pacing calculator — byte-identical twin of
 * `Packages/StrandAnalytics/Sources/StrandAnalytics/PacingEngine.swift`.
 */
object PacingEngine {
    const val MAX_SAMPLE_SPAN_SEC = 600L
    const val DEFAULT_BUCKET_SPAN_SEC = 300L

    fun classify(bpm: Double, config: PacingConfig): PacingZone = when {
        bpm >= config.safeExertionBpm -> PacingZone.EXERTION
        bpm >= config.safeActivityBpm -> PacingZone.ACTIVITY
        else -> PacingZone.REST
    }

    fun pointsPerHour(zone: PacingZone, config: PacingConfig): Double = when (zone) {
        PacingZone.REST -> max(0.0, config.restPtsPerHour)
        PacingZone.ACTIVITY -> max(0.0, config.activityPtsPerHour)
        PacingZone.EXERTION -> max(0.0, config.exertionPtsPerHour)
    }

    fun stability(
        morningHrv: Double?,
        baselineHrv: Double?,
        morningRhr: Double?,
        baselineRhr: Double?,
    ): MorningStability {
        val components = mutableListOf<Double>()
        var hrvDeltaPct: Double? = null
        var rhrDeltaBpm: Double? = null

        if (morningHrv != null && baselineHrv != null && baselineHrv > 0.0) {
            val pct = ((morningHrv - baselineHrv) / baselineHrv) * 100.0
            hrvDeltaPct = pct
            components += pct / 15.0
        }
        if (morningRhr != null && baselineRhr != null && baselineRhr > 0.0) {
            val diff = morningRhr - baselineRhr
            rhrDeltaBpm = diff
            components += -diff / 4.0
        }

        if (components.isEmpty()) {
            return MorningStability(
                score = 4,
                multiplier = 1.0,
                hasBiometrics = false,
                hrvDeltaPct = null,
                rhrDeltaBpm = null,
            )
        }

        val composite = components.sum() / components.size
        val (score, multiplier) = when {
            composite >= 0.6 -> 5 to 1.10
            composite >= -0.25 -> 4 to 1.00
            composite >= -0.85 -> 3 to 0.85
            composite >= -1.50 -> 2 to 0.65
            else -> 1 to 0.45
        }
        return MorningStability(
            score = score,
            multiplier = multiplier,
            hasBiometrics = true,
            hrvDeltaPct = hrvDeltaPct,
            rhrDeltaBpm = rhrDeltaBpm,
        )
    }

    fun evaluateDay(
        samples: List<PacingHrSample>,
        config: PacingConfig,
        dayStartTs: Long,
        nowTs: Long,
        morningHrv: Double?,
        baselineHrv: Double?,
        morningRhr: Double?,
        baselineRhr: Double?,
        manualBudgetOverride: Double? = null,
    ): PacingDaySummary {
        val stabilityResult = stability(morningHrv, baselineHrv, morningRhr, baselineRhr)

        val dailyBudget: Double
        val isManual: Boolean
        if (manualBudgetOverride != null && manualBudgetOverride >= 1.0) {
            dailyBudget = round1(manualBudgetOverride)
            isManual = true
        } else if (config.autoAdjustBudget) {
            dailyBudget = round1(max(1.0, config.safeBaseBudget * stabilityResult.multiplier))
            isManual = false
        } else {
            dailyBudget = round1(config.safeBaseBudget)
            isManual = false
        }

        val sorted = samples
            .filter { it.bpm in 30.0..220.0 && it.ts in dayStartTs..nowTs }
            .sortedBy { it.ts }

        var totalPoints = 0.0
        var restSec = 0.0
        var activitySec = 0.0
        var exertionSec = 0.0
        val curve = mutableListOf<PaceCurvePoint>()

        if (sorted.isNotEmpty()) {
            curve += PaceCurvePoint(sorted[0].ts, 0.0)
            for (i in sorted.indices) {
                val cur = sorted[i]
                val spanSec = if (i + 1 < sorted.size) {
                    val gap = sorted[i + 1].ts - cur.ts
                    if (gap > 0) min(gap, MAX_SAMPLE_SPAN_SEC) else 0L
                } else {
                    val tail = nowTs - cur.ts
                    if (tail > 0) min(tail, DEFAULT_BUCKET_SPAN_SEC) else 0L
                }
                if (spanSec <= 0L) continue
                val zone = classify(cur.bpm, config)
                totalPoints += pointsPerHour(zone, config) * (spanSec.toDouble() / 3600.0)
                when (zone) {
                    PacingZone.REST -> restSec += spanSec
                    PacingZone.ACTIVITY -> activitySec += spanSec
                    PacingZone.EXERTION -> exertionSec += spanSec
                }
                val endTs = cur.ts + spanSec
                if (endTs - curve.last().ts >= 900L || i == sorted.lastIndex) {
                    curve += PaceCurvePoint(endTs, round2(totalPoints))
                }
            }
        }

        val wakeTs = dayStartTs + config.safeWakeHour * 3600L
        val bedTs = dayStartTs + config.safeBedHour * 3600L
        val idealFraction = when {
            nowTs <= wakeTs -> 0.0
            nowTs >= bedTs -> 1.0
            else -> (nowTs - wakeTs).toDouble() / max(1L, bedTs - wakeTs).toDouble()
        }
        val idealPaceNow = round1(dailyBudget * idealFraction)
        val roundedUsed = round1(totalPoints)
        val remaining = round1(dailyBudget - roundedUsed)
        val pctUsed = if (dailyBudget > 0.0) (roundedUsed / dailyBudget) * 100.0 else 0.0

        return PacingDaySummary(
            pointsUsed = roundedUsed,
            dailyBudget = dailyBudget,
            pointsRemaining = remaining,
            percentUsed = round1(pctUsed),
            idealPaceNow = idealPaceNow,
            restMinutes = round1(restSec / 60.0),
            activityMinutes = round1(activitySec / 60.0),
            exertionMinutes = round1(exertionSec / 60.0),
            stability = stabilityResult,
            budgetIsManualOverride = isManual,
            curve = curve,
        )
    }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
