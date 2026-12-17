package com.noop.ble

import android.content.Context
import com.noop.analytics.PacingEngine
import com.noop.analytics.PacingHrAlertEngine
import com.noop.ui.PacingLiveBus
import com.noop.ui.PacingPrefs

/**
 * Service-owned controller for the constantly-active ME/CFS HR ceiling vibration alert.
 *
 * Lives in [WhoopConnectionService] (not Activity-scoped `AppViewModel`) so it continues monitoring
 * live heart rate and vibrating the WHOOP strap even while the phone screen is off or the app is closed.
 */
internal class PacingAlertController(private val appContext: Context) {
    private var engine = createEngine()
    private var lastDwellSec = PacingPrefs.breachDwellSec(appContext)
    private var lastRepeatSec = PacingPrefs.repeatIntervalSec(appContext)
    private var lastThresholdBpm = PacingPrefs.exertionBpm(appContext)

    private fun createEngine(): PacingHrAlertEngine = PacingHrAlertEngine(
        breachDwellSec = PacingPrefs.breachDwellSec(appContext),
        repeatIntervalSec = PacingPrefs.repeatIntervalSec(appContext),
    )

    /**
     * Advance the pacing alert with the latest [LiveState] tick and trigger [buzz] when the >90s
     * dwell or 15s repeat fires (or optional single tap on recovery).
     */
    fun onLiveState(state: LiveState, nowSec: Long, buzz: (Int) -> Unit) {
        val enabled = PacingPrefs.alertEnabled(appContext)
        val cfg = PacingPrefs.config(appContext)
        val threshold = cfg.safeExertionBpm
        val dwellSec = PacingPrefs.breachDwellSec(appContext)
        val repeatSec = PacingPrefs.repeatIntervalSec(appContext)

        if (dwellSec != lastDwellSec || repeatSec != lastRepeatSec || threshold != lastThresholdBpm) {
            lastDwellSec = dwellSec
            lastRepeatSec = repeatSec
            lastThresholdBpm = threshold
            engine = PacingHrAlertEngine(breachDwellSec = dwellSec, repeatIntervalSec = repeatSec)
        }

        val linkedAndWorn = state.connected && state.bonded && state.worn
        val hr = state.heartRate?.takeIf { linkedAndWorn }
        val zone = hr?.let { PacingEngine.classify(it.toDouble(), cfg) }

        val cue = engine.update(
            nowSec = nowSec,
            bpm = hr,
            ceilingBpm = threshold.toDouble(),
            enabled = enabled && linkedAndWorn,
        )

        when (cue) {
            PacingHrAlertEngine.Cue.WARNING -> buzz(PacingPrefs.hapticLoops(appContext))
            PacingHrAlertEngine.Cue.RECOVERED -> if (PacingPrefs.confirmRecoveryBuzz(appContext)) buzz(1)
            null -> Unit
        }

        PacingLiveBus.update { prev ->
            prev.copy(
                alertEnabled = enabled,
                liveBpm = hr,
                zone = zone,
                exertionThresholdBpm = threshold,
                breachDwellSec = dwellSec,
                breachElapsedSec = if (enabled && linkedAndWorn) engine.breachElapsedSec(nowSec) else 0,
                episodeActive = enabled && linkedAndWorn && engine.episodeActive,
                warningCount = if (enabled && linkedAndWorn) engine.warningCount else 0,
            )
        }
    }

    fun reset() {
        engine.reset()
        PacingLiveBus.update { prev ->
            prev.copy(breachElapsedSec = 0, episodeActive = false, warningCount = 0)
        }
    }
}
