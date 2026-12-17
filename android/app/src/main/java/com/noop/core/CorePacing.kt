package com.noop.core

import com.noop.analytics.MorningStability
import com.noop.analytics.PaceCurvePoint
import com.noop.analytics.PacingConfig
import com.noop.analytics.PacingDaySummary
import com.noop.analytics.PacingEngine
import com.noop.analytics.PacingHrSample
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bridge to `CorePacing` (`pacing.evaluateDay`) in the shared Swift core, with an identical
 * pure-Kotlin fallback when `-Pnoop.swiftCore=false` or the native library is unavailable.
 */
object CorePacing {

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
        if (SwiftCore.available) {
            callSwiftCore(
                samples, config, dayStartTs, nowTs,
                morningHrv, baselineHrv, morningRhr, baselineRhr, manualBudgetOverride
            )?.let { return it }
        }
        return PacingEngine.evaluateDay(
            samples = samples,
            config = config,
            dayStartTs = dayStartTs,
            nowTs = nowTs,
            morningHrv = morningHrv,
            baselineHrv = baselineHrv,
            morningRhr = morningRhr,
            baselineRhr = baselineRhr,
            manualBudgetOverride = manualBudgetOverride,
        )
    }

    private fun callSwiftCore(
        samples: List<PacingHrSample>,
        config: PacingConfig,
        dayStartTs: Long,
        nowTs: Long,
        morningHrv: Double?,
        baselineHrv: Double?,
        morningRhr: Double?,
        baselineRhr: Double?,
        manualBudgetOverride: Double?,
    ): PacingDaySummary? {
        val sampleArray = JSONArray()
        for (s in samples) {
            sampleArray.put(JSONObject().put("ts", s.ts).put("bpm", s.bpm))
        }
        val args = JSONObject()
            .put("activityBpm", config.safeActivityBpm)
            .put("exertionBpm", config.safeExertionBpm)
            .put("baseDailyBudget", config.safeBaseBudget)
            .put("autoAdjustBudget", config.autoAdjustBudget)
            .put("restPtsPerHour", config.restPtsPerHour)
            .put("activityPtsPerHour", config.activityPtsPerHour)
            .put("exertionPtsPerHour", config.exertionPtsPerHour)
            .put("wakeHour", config.safeWakeHour)
            .put("bedHour", config.safeBedHour)
            .put("dayStartTs", dayStartTs)
            .put("nowTs", nowTs)
            .put("samples", sampleArray)
        if (morningHrv != null) args.put("morningHrv", morningHrv)
        if (baselineHrv != null) args.put("baselineHrv", baselineHrv)
        if (morningRhr != null) args.put("morningRhr", morningRhr)
        if (baselineRhr != null) args.put("baselineRhr", baselineRhr)
        if (manualBudgetOverride != null) args.put("manualBudgetOverride", manualBudgetOverride)

        val raw = SwiftCore.call("pacing.evaluateDay", args.toString()) ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (o.has("error")) return null
        val st = o.optJSONObject("stability") ?: return null
        val curveArr = o.optJSONArray("curve") ?: JSONArray()
        val curve = (0 until curveArr.length()).map { i ->
            val p = curveArr.getJSONObject(i)
            PaceCurvePoint(p.getLong("ts"), p.getDouble("cumulativePoints"))
        }
        return PacingDaySummary(
            pointsUsed = o.getDouble("pointsUsed"),
            dailyBudget = o.getDouble("dailyBudget"),
            pointsRemaining = o.getDouble("pointsRemaining"),
            percentUsed = o.getDouble("percentUsed"),
            idealPaceNow = o.getDouble("idealPaceNow"),
            restMinutes = o.getDouble("restMinutes"),
            activityMinutes = o.getDouble("activityMinutes"),
            exertionMinutes = o.getDouble("exertionMinutes"),
            stability = MorningStability(
                score = st.getInt("score"),
                multiplier = st.getDouble("multiplier"),
                hasBiometrics = st.getBoolean("hasBiometrics"),
                hrvDeltaPct = if (st.has("hrvDeltaPct") && !st.isNull("hrvDeltaPct")) st.getDouble("hrvDeltaPct") else null,
                rhrDeltaBpm = if (st.has("rhrDeltaBpm") && !st.isNull("rhrDeltaBpm")) st.getDouble("rhrDeltaBpm") else null,
            ),
            budgetIsManualOverride = o.optBoolean("budgetIsManualOverride", false),
            curve = curve,
        )
    }
}
