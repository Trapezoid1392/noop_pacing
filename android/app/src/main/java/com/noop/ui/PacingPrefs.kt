package com.noop.ui

import android.content.Context
import com.noop.analytics.PacingConfig
import com.noop.analytics.PacingZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Preferences and live process-wide state bus for ME/CFS health maintenance pacing.
 *
 * Stored in [NoopPrefs] so settings survive process restarts and are readable from both
 * [com.noop.ble.WhoopConnectionService] and the Compose UI.
 */
object PacingPrefs {
    private const val KEY_ALERT_ENABLED = "pacing.alertEnabled"
    private const val KEY_ACTIVITY_BPM = "pacing.activityBpm"
    private const val KEY_EXERTION_BPM = "pacing.exertionBpm"
    private const val KEY_BREACH_DWELL_SEC = "pacing.breachDwellSec"
    private const val KEY_REPEAT_INTERVAL_SEC = "pacing.repeatIntervalSec"
    private const val KEY_HAPTIC_LOOPS = "pacing.hapticLoops"
    private const val KEY_CONFIRM_RECOVERY = "pacing.confirmRecoveryBuzz"
    private const val KEY_BASE_BUDGET = "pacing.baseDailyBudget"
    private const val KEY_AUTO_ADJUST_BUDGET = "pacing.autoAdjustBudget"
    private const val KEY_REST_PTS_PER_HR = "pacing.restPtsPerHour"
    private const val KEY_ACTIVITY_PTS_PER_HR = "pacing.activityPtsPerHour"
    private const val KEY_EXERTION_PTS_PER_HR = "pacing.exertionPtsPerHour"
    private const val KEY_WAKE_HOUR = "pacing.wakeHour"
    private const val KEY_BED_HOUR = "pacing.bedHour"
    private const val KEY_OVERRIDE_DAY = "pacing.overrideDayKey"
    private const val KEY_OVERRIDE_BUDGET = "pacing.overrideBudget"

    const val DEFAULT_ACTIVITY_BPM = 80
    const val DEFAULT_EXERTION_BPM = 105
    const val DEFAULT_BREACH_DWELL_SEC = 90
    const val DEFAULT_REPEAT_INTERVAL_SEC = 15
    const val DEFAULT_HAPTIC_LOOPS = 3
    const val DEFAULT_BASE_BUDGET = 15.0
    const val DEFAULT_REST_PTS_PER_HR = 0.0
    const val DEFAULT_ACTIVITY_PTS_PER_HR = 1.0
    const val DEFAULT_EXERTION_PTS_PER_HR = 4.0
    const val DEFAULT_WAKE_HOUR = 7
    const val DEFAULT_BED_HOUR = 22

    private val _revision = MutableStateFlow(0)
    /** Incremented on every pacing setting write so screens and the foreground service react immediately. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun p(ctx: Context) = NoopPrefs.of(ctx)
    private fun bump() { _revision.value = _revision.value + 1 }

    /** Always-on HR pacing vibration alert (>90s breach → buzz every 15s until safe). Default ON for ME/CFS fork. */
    fun alertEnabled(ctx: Context): Boolean = p(ctx).getBoolean(KEY_ALERT_ENABLED, true)
    fun setAlertEnabled(ctx: Context, on: Boolean) {
        p(ctx).edit().putBoolean(KEY_ALERT_ENABLED, on).apply()
        bump()
    }

    /** Lower boundary of Activity zone (BPM). Below this is Rest. */
    fun activityBpm(ctx: Context): Int = p(ctx).getInt(KEY_ACTIVITY_BPM, DEFAULT_ACTIVITY_BPM).coerceIn(40, 180)
    fun setActivityBpm(ctx: Context, bpm: Int) {
        val maxAct = (exertionBpm(ctx) - 5).coerceAtLeast(40)
        p(ctx).edit().putInt(KEY_ACTIVITY_BPM, bpm.coerceIn(40, maxAct)).apply()
        bump()
    }

    /** Over-Exertion threshold (BPM) — also the HR ceiling that triggers the >90s / 15s wrist vibration. */
    fun exertionBpm(ctx: Context): Int = p(ctx).getInt(KEY_EXERTION_BPM, DEFAULT_EXERTION_BPM).coerceIn(50, 200)
    fun setExertionBpm(ctx: Context, bpm: Int) {
        val safeEx = bpm.coerceIn(50, 200)
        val curAct = activityBpm(ctx)
        val edit = p(ctx).edit().putInt(KEY_EXERTION_BPM, safeEx)
        if (curAct > safeEx - 5) edit.putInt(KEY_ACTIVITY_BPM, (safeEx - 5).coerceAtLeast(40))
        edit.apply()
        bump()
    }

    /** Continuous seconds above exertion threshold before first buzz (default 90s). */
    fun breachDwellSec(ctx: Context): Int = p(ctx).getInt(KEY_BREACH_DWELL_SEC, DEFAULT_BREACH_DWELL_SEC).coerceIn(10, 600)
    fun setBreachDwellSec(ctx: Context, sec: Int) {
        p(ctx).edit().putInt(KEY_BREACH_DWELL_SEC, sec.coerceIn(10, 600)).apply()
        bump()
    }

    /** Repeat buzz cadence in seconds while HR stays over threshold (default 15s). */
    fun repeatIntervalSec(ctx: Context): Int = p(ctx).getInt(KEY_REPEAT_INTERVAL_SEC, DEFAULT_REPEAT_INTERVAL_SEC).coerceIn(5, 120)
    fun setRepeatIntervalSec(ctx: Context, sec: Int) {
        p(ctx).edit().putInt(KEY_REPEAT_INTERVAL_SEC, sec.coerceIn(5, 120)).apply()
        bump()
    }

    /** WHOOP haptic buzz loop count per warning pulse (1–6, default 3). */
    fun hapticLoops(ctx: Context): Int = p(ctx).getInt(KEY_HAPTIC_LOOPS, DEFAULT_HAPTIC_LOOPS).coerceIn(1, 6)
    fun setHapticLoops(ctx: Context, loops: Int) {
        p(ctx).edit().putInt(KEY_HAPTIC_LOOPS, loops.coerceIn(1, 6)).apply()
        bump()
    }

    /** Optional single gentle tap when HR returns safely below ceiling. */
    fun confirmRecoveryBuzz(ctx: Context): Boolean = p(ctx).getBoolean(KEY_CONFIRM_RECOVERY, true)
    fun setConfirmRecoveryBuzz(ctx: Context, on: Boolean) {
        p(ctx).edit().putBoolean(KEY_CONFIRM_RECOVERY, on).apply()
        bump()
    }

    /** Base daily PacePoints budget before morning HRV/RHR stability scaling (default 15.0). */
    fun baseDailyBudget(ctx: Context): Double =
        p(ctx).getFloat(KEY_BASE_BUDGET, DEFAULT_BASE_BUDGET.toFloat()).toDouble().coerceIn(3.0, 60.0)
    fun setBaseDailyBudget(ctx: Context, pts: Double) {
        p(ctx).edit().putFloat(KEY_BASE_BUDGET, pts.coerceIn(3.0, 60.0).toFloat()).apply()
        bump()
    }

    /** Auto-adjust daily PacePoints budget each morning based on HRV/RHR Stability score (default ON). */
    fun autoAdjustBudget(ctx: Context): Boolean = p(ctx).getBoolean(KEY_AUTO_ADJUST_BUDGET, true)
    fun setAutoAdjustBudget(ctx: Context, on: Boolean) {
        p(ctx).edit().putBoolean(KEY_AUTO_ADJUST_BUDGET, on).apply()
        bump()
    }

    fun restPtsPerHour(ctx: Context): Double =
        p(ctx).getFloat(KEY_REST_PTS_PER_HR, DEFAULT_REST_PTS_PER_HR.toFloat()).toDouble().coerceIn(0.0, 2.0)

    fun activityPtsPerHour(ctx: Context): Double =
        p(ctx).getFloat(KEY_ACTIVITY_PTS_PER_HR, DEFAULT_ACTIVITY_PTS_PER_HR.toFloat()).toDouble().coerceIn(0.1, 5.0)

    fun exertionPtsPerHour(ctx: Context): Double =
        p(ctx).getFloat(KEY_EXERTION_PTS_PER_HR, DEFAULT_EXERTION_PTS_PER_HR.toFloat()).toDouble().coerceIn(0.5, 12.0)

    fun wakeHour(ctx: Context): Int = p(ctx).getInt(KEY_WAKE_HOUR, DEFAULT_WAKE_HOUR).coerceIn(0, 22)
    fun bedHour(ctx: Context): Int = p(ctx).getInt(KEY_BED_HOUR, DEFAULT_BED_HOUR).coerceIn(wakeHour(ctx) + 1, 24)

    /** Optional per-day manual budget override (e.g., lowering today's budget on a flare/PEM day). */
    fun manualOverrideForDay(ctx: Context, dayKey: String): Double? {
        val storedDay = p(ctx).getString(KEY_OVERRIDE_DAY, null) ?: return null
        if (storedDay != dayKey) return null
        val v = p(ctx).getFloat(KEY_OVERRIDE_BUDGET, -1f).toDouble()
        return if (v >= 1.0) v else null
    }

    fun setManualOverrideForDay(ctx: Context, dayKey: String, pts: Double?) {
        val edit = p(ctx).edit()
        if (pts == null || pts < 1.0) {
            edit.remove(KEY_OVERRIDE_DAY).remove(KEY_OVERRIDE_BUDGET)
        } else {
            edit.putString(KEY_OVERRIDE_DAY, dayKey).putFloat(KEY_OVERRIDE_BUDGET, pts.coerceIn(1.0, 60.0).toFloat())
        }
        edit.apply()
        bump()
    }

    fun config(ctx: Context): PacingConfig = PacingConfig(
        activityBpm = activityBpm(ctx),
        exertionBpm = exertionBpm(ctx),
        baseDailyBudget = baseDailyBudget(ctx),
        autoAdjustBudget = autoAdjustBudget(ctx),
        restPtsPerHour = restPtsPerHour(ctx),
        activityPtsPerHour = activityPtsPerHour(ctx),
        exertionPtsPerHour = exertionPtsPerHour(ctx),
        wakeHour = wakeHour(ctx),
        bedHour = bedHour(ctx),
    )
}

/**
 * Single source of truth for live pacing status shared between [com.noop.ble.WhoopConnectionService]
 * (notification + background haptic controller) and Compose UI screens.
 */
data class LivePacingStatus(
    val alertEnabled: Boolean = true,
    val liveBpm: Int? = null,
    val zone: PacingZone? = null,
    val exertionThresholdBpm: Int = PacingPrefs.DEFAULT_EXERTION_BPM,
    val breachDwellSec: Int = PacingPrefs.DEFAULT_BREACH_DWELL_SEC,
    val breachElapsedSec: Int = 0,
    val episodeActive: Boolean = false,
    val warningCount: Int = 0,
    val pointsUsed: Double? = null,
    val dailyBudget: Double? = null,
) {
    val pointsRemaining: Double?
        get() = if (pointsUsed != null && dailyBudget != null) dailyBudget - pointsUsed else null
}

/** Process-wide live pacing state bus updated by [com.noop.ble.WhoopConnectionService]. */
object PacingLiveBus {
    private val _status = MutableStateFlow(LivePacingStatus())
    val status: StateFlow<LivePacingStatus> = _status.asStateFlow()

    fun update(transform: (LivePacingStatus) -> LivePacingStatus) {
        _status.value = transform(_status.value)
    }
}
