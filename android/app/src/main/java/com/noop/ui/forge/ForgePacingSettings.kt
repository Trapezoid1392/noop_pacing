package com.noop.ui.forge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.ble.WhoopConnectionService
import com.noop.ui.AppViewModel
import com.noop.ui.NoopPrefs
import com.noop.ui.PacingPrefs

/**
 * Settings screen for ME/CFS Health Maintenance Pacing:
 * - Always-on HR ceiling vibration (>90s breach dwell → vibrate every 15s until safe)
 * - 3-zone HR thresholds (Rest / Activity / Over-Exertion)
 * - Daily PacePoints base budget & Morning Stability HRV/RHR auto-adjustment
 */
@Composable
internal fun ForgePacingSettingsPage(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val live by viewModel.live.collectAsState()

    var alertOn by remember { mutableStateOf(PacingPrefs.alertEnabled(context)) }
    var exertionBpm by remember { mutableIntStateOf(PacingPrefs.exertionBpm(context)) }
    var activityBpm by remember { mutableIntStateOf(PacingPrefs.activityBpm(context)) }
    var dwellSec by remember { mutableIntStateOf(PacingPrefs.breachDwellSec(context)) }
    var repeatSec by remember { mutableIntStateOf(PacingPrefs.repeatIntervalSec(context)) }
    var loops by remember { mutableIntStateOf(PacingPrefs.hapticLoops(context)) }
    var confirmRecovery by remember { mutableStateOf(PacingPrefs.confirmRecoveryBuzz(context)) }
    var baseBudget by remember { mutableDoubleStateOf(PacingPrefs.baseDailyBudget(context)) }
    var autoAdjust by remember { mutableStateOf(PacingPrefs.autoAdjustBudget(context)) }

    BackHandler(onBack = onBack)

    SettingsColumn {
        PageTitle(stringResource(R.string.pacing_settings_title), onBack)

        // 1. Always-On HR Ceiling Vibration Alert
        SettingsCard(
            stringResource(R.string.pacing_settings_alert_section),
            stringResource(R.string.pacing_settings_alert_blurb),
            active = alertOn,
        ) {
            ToggleRow(
                stringResource(R.string.pacing_settings_alert_toggle),
                stringResource(R.string.pacing_settings_alert_help, dwellSec, repeatSec),
                alertOn,
            ) { on ->
                alertOn = on
                PacingPrefs.setAlertEnabled(context, on)
                if (on) {
                    NoopPrefs.setBackgroundConnection(context, true)
                    WhoopConnectionService.start(context)
                }
            }
            RowDivider()
            SettingRow(stringResource(R.string.pacing_settings_exertion_bpm)) {
                Stepper(
                    "$exertionBpm BPM",
                    onMinus = {
                        PacingPrefs.setExertionBpm(context, exertionBpm - 1)
                        exertionBpm = PacingPrefs.exertionBpm(context)
                        activityBpm = PacingPrefs.activityBpm(context)
                    },
                    onPlus = {
                        PacingPrefs.setExertionBpm(context, exertionBpm + 1)
                        exertionBpm = PacingPrefs.exertionBpm(context)
                    },
                )
            }
            RowDivider()
            SettingRow(stringResource(R.string.pacing_settings_dwell_sec)) {
                Stepper(
                    "${dwellSec}s",
                    onMinus = {
                        PacingPrefs.setBreachDwellSec(context, dwellSec - 15)
                        dwellSec = PacingPrefs.breachDwellSec(context)
                    },
                    onPlus = {
                        PacingPrefs.setBreachDwellSec(context, dwellSec + 15)
                        dwellSec = PacingPrefs.breachDwellSec(context)
                    },
                )
            }
            RowDivider()
            SettingRow(stringResource(R.string.pacing_settings_repeat_sec)) {
                Stepper(
                    "${repeatSec}s",
                    onMinus = {
                        PacingPrefs.setRepeatIntervalSec(context, repeatSec - 5)
                        repeatSec = PacingPrefs.repeatIntervalSec(context)
                    },
                    onPlus = {
                        PacingPrefs.setRepeatIntervalSec(context, repeatSec + 5)
                        repeatSec = PacingPrefs.repeatIntervalSec(context)
                    },
                )
            }
            RowDivider()
            SettingRow(stringResource(R.string.pacing_settings_haptic_loops)) {
                Stepper(
                    "$loops",
                    onMinus = {
                        PacingPrefs.setHapticLoops(context, loops - 1)
                        loops = PacingPrefs.hapticLoops(context)
                    },
                    onPlus = {
                        PacingPrefs.setHapticLoops(context, loops + 1)
                        loops = PacingPrefs.hapticLoops(context)
                    },
                )
            }
            RowDivider()
            ToggleRow(
                stringResource(R.string.pacing_settings_confirm_recovery),
                stringResource(R.string.pacing_settings_confirm_recovery_help),
                confirmRecovery,
            ) { on ->
                confirmRecovery = on
                PacingPrefs.setConfirmRecoveryBuzz(context, on)
            }
            RowDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val canTest = live.connected && live.bonded
                TextButton(
                    onClick = { viewModel.buzzStrapOnce() },
                    enabled = canTest,
                ) {
                    Text(
                        stringResource(R.string.pacing_settings_test_buzz),
                        color = if (canTest) Forge.colors.accent else Forge.colors.textSecondary.copy(alpha = 0.5f),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(8.dp)
                        .background(
                            if (canTest) ForgeTokens.Color.systemGreen.resolve() else ForgeTokens.Color.systemOrange.resolve(),
                            CircleShape,
                        ),
                )
                Spacer(Modifier.width(ForgeMetrics.space2))
                Text(
                    stringResource(if (canTest) R.string.fsp3_dt_bonded else R.string.forge_w_strap_not_connected),
                    style = Forge.type.footnote,
                    color = Forge.colors.textSecondary,
                )
            }
        }

        // 2. 3-Zone Pacing Thresholds & Daily PacePoints Budget
        SettingsCard(
            stringResource(R.string.pacing_settings_budget_section),
            stringResource(R.string.pacing_settings_budget_blurb),
            active = true,
        ) {
            SettingRow(stringResource(R.string.pacing_settings_activity_bpm)) {
                Stepper(
                    "$activityBpm BPM",
                    onMinus = {
                        PacingPrefs.setActivityBpm(context, activityBpm - 1)
                        activityBpm = PacingPrefs.activityBpm(context)
                    },
                    onPlus = {
                        PacingPrefs.setActivityBpm(context, activityBpm + 1)
                        activityBpm = PacingPrefs.activityBpm(context)
                    },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.pacing_settings_zone_summary_rest, activityBpm),
                    style = Forge.type.caption,
                    color = ForgeTokens.Color.systemTeal.resolve(),
                )
                Text(
                    stringResource(R.string.pacing_settings_zone_summary_act, activityBpm, exertionBpm - 1),
                    style = Forge.type.caption,
                    color = ForgeTokens.Color.systemOrange.resolve(),
                )
                Text(
                    stringResource(R.string.pacing_settings_zone_summary_ex, exertionBpm),
                    style = Forge.type.caption,
                    color = ForgeTokens.Color.systemRed.resolve(),
                )
            }
            RowDivider()
            SettingRow(stringResource(R.string.pacing_settings_base_budget)) {
                Stepper(
                    "%.1f pts".format(baseBudget),
                    onMinus = {
                        PacingPrefs.setBaseDailyBudget(context, baseBudget - 1.0)
                        baseBudget = PacingPrefs.baseDailyBudget(context)
                    },
                    onPlus = {
                        PacingPrefs.setBaseDailyBudget(context, baseBudget + 1.0)
                        baseBudget = PacingPrefs.baseDailyBudget(context)
                    },
                )
            }
            RowDivider()
            ToggleRow(
                stringResource(R.string.pacing_settings_auto_adjust),
                stringResource(R.string.pacing_settings_auto_adjust_help),
                autoAdjust,
            ) { on ->
                autoAdjust = on
                PacingPrefs.setAutoAdjustBudget(context, on)
            }
        }
    }
}
