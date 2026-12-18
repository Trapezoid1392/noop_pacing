package com.noop.ui.forge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.PacingDaySummary
import com.noop.analytics.PacingHrSample
import com.noop.analytics.PacingZone
import com.noop.core.CorePacing
import com.noop.core.CoreRead
import com.noop.core.CoreShadow
import com.noop.ui.AppViewModel
import com.noop.ui.LivePacingStatus
import com.noop.ui.PacingLiveBus
import com.noop.ui.PacingPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Visible-style ME/CFS Pacing Hero Card for the Today screen.
 *
 * Displays:
 * - Remaining daily PacePoints budget & status (On Pace / Pace Ahead / Over Budget)
 * - Live HR + current Pacing Zone + 90s over-threshold countdown / active vibration banner
 * - Cumulative PacePoints curve plotted against the ideal time-of-day pace guide and daily cap
 * - Time spent in Rest, Activity, and Over-Exertion zones
 * - Morning Stability (1–5) from HRV & RHR vs baseline with auto-budget scaling & flare-day override
 */
@Composable
internal fun ForgePacingHeroCard(
    shown: LocalDate,
    isToday: Boolean,
    model: TodayModel?,
    viewModel: AppViewModel,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val prefsRevision by PacingPrefs.revision.collectAsState()
    val coreRevision by CoreShadow.dataRevision.collectAsState()
    val livePacing by PacingLiveBus.status.collectAsState()
    val liveBle by viewModel.live.collectAsState()

    var summary by remember(shown) { mutableStateOf<PacingDaySummary?>(null) }
    var editingOverride by remember(shown) { mutableStateOf(false) }

    val dayKey = shown.toString()
    val zoneId = remember { ZoneId.systemDefault() }
    val dayStartTs = remember(shown) { shown.atStartOfDay(zoneId).toEpochSecond() }
    val dayEndTs = remember(shown) { shown.plusDays(1).atStartOfDay(zoneId).toEpochSecond() }

    LaunchedEffect(shown, prefsRevision, coreRevision, model?.day, model?.baselines) {
        val evaluated = withContext(Dispatchers.IO) {
            CoreRead.open(context)
            val nowTs = if (isToday) System.currentTimeMillis() / 1000L else dayEndTs
            val cfg = PacingPrefs.config(context)
            val coreHr = CoreRead.heartRate(dayStartTs, nowTs)
            val samples = if (coreHr.isNotEmpty()) {
                coreHr.map { PacingHrSample(it.ts, it.bpm) }
            } else {
                // Fallback to repository HR buckets if SwiftCore is absent in this build.
                runCatching {
                    val app = context.applicationContext as com.noop.NoopApplication
                    app.repository.hrBucketsUnion(app.activeDeviceId, dayStartTs, nowTs, 300L)
                        .map { PacingHrSample(it.bucket, it.avgBpm) }
                }.getOrDefault(emptyList())
            }
            val morningHrv = model?.day?.hrv
            val baselineHrv = model?.baselines?.get(CoreRead.Metric.Hrv)
            val morningRhr = model?.day?.restingHr?.toDouble()
            val baselineRhr = model?.baselines?.get(CoreRead.Metric.RestingHr)
            val overrideBudget = PacingPrefs.manualOverrideForDay(context, dayKey)

            CorePacing.evaluateDay(
                samples = samples,
                config = cfg,
                dayStartTs = dayStartTs,
                nowTs = nowTs,
                morningHrv = morningHrv,
                baselineHrv = baselineHrv,
                morningRhr = morningRhr,
                baselineRhr = baselineRhr,
                manualBudgetOverride = overrideBudget,
            )
        }
        summary = evaluated
        withContext(Dispatchers.IO) {
            com.noop.data.PemSymptomStore.snapshotPacingMetrics(
                context = context,
                dayKey = dayKey,
                pointsUsed = evaluated.pointsUsed,
                exertionMinutes = evaluated.exertionMinutes,
                dailyBudget = evaluated.dailyBudget,
                stabilityScore = evaluated.stability.score,
            )
        }
        if (isToday) {
            PacingLiveBus.update { prev ->
                prev.copy(pointsUsed = evaluated.pointsUsed, dailyBudget = evaluated.dailyBudget)
            }
            com.noop.widget.PacingGlanceWidget.refreshAll(context)
        }
    }

    val colors = Forge.colors
    val green = ForgeTokens.Color.systemGreen.resolve()
    val amber = ForgeTokens.Color.systemOrange.resolve()
    val red = ForgeTokens.Color.systemRed.resolve()
    val teal = ForgeTokens.Color.systemTeal.resolve()

    val s = summary
    val remaining = s?.pointsRemaining ?: PacingPrefs.baseDailyBudget(context)
    val budget = s?.dailyBudget ?: PacingPrefs.baseDailyBudget(context)
    val used = s?.pointsUsed ?: 0.0
    val idealNow = s?.idealPaceNow ?: 0.0
    val progress = if (budget > 0.0) (used / budget).toFloat().coerceIn(0f, 1f) else 0f

    val paceAccent = when {
        remaining <= 0.0 -> red
        isToday && used > idealNow + (budget * 0.12) -> amber
        else -> green
    }
    val paceStatusLabel = when {
        remaining <= 0.0 -> stringResource(R.string.pacing_status_over_budget)
        isToday && used > idealNow + (budget * 0.12) -> stringResource(R.string.pacing_status_pace_ahead)
        else -> stringResource(R.string.pacing_status_on_pace)
    }

    ForgeCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeMetrics.space3)) {
            // Header row: title + status pill + settings gear
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.pacing_card_title),
                        style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textSecondary,
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (remaining >= 0.0) "%.1f".format(remaining) else "0.0",
                            style = Forge.type.title1.copy(fontWeight = FontWeight.Bold),
                            color = paceAccent,
                        )
                        Text(
                            stringResource(R.string.pacing_pts_remaining_of, budget),
                            style = Forge.type.subhead,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(paceAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(paceStatusLabel, style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold), color = paceAccent)
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.pacing_settings_title), tint = colors.textSecondary)
                }
            }

            // Budget utilization bar
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                color = paceAccent,
                trackColor = colors.inset,
            )

            // Live HR + Zone + 90s breach countdown / active vibration indicator (Today only)
            if (isToday) {
                LivePacingGuardStrip(
                    livePacing = livePacing,
                    connected = liveBle.connected,
                    green = green,
                    amber = amber,
                    red = red,
                    teal = teal,
                    onOpenSettings = onOpenSettings,
                )
            }

            // Visible-style cumulative PacePoints curve vs ideal pace guide
            if (s != null) {
                PaceCurveChart(
                    summary = s,
                    dayStartTs = dayStartTs,
                    wakeHour = PacingPrefs.wakeHour(context),
                    bedHour = PacingPrefs.bedHour(context),
                    lineColor = paceAccent,
                    guideColor = colors.textTertiary,
                    capColor = red.copy(alpha = 0.65f),
                    gridColor = colors.divider,
                )

                // 3-zone minutes breakdown
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ZoneStatPill(stringResource(R.string.pacing_zone_rest), formatMinutes(s.restMinutes), teal)
                    ZoneStatPill(stringResource(R.string.pacing_zone_activity), formatMinutes(s.activityMinutes), amber)
                    ZoneStatPill(stringResource(R.string.pacing_zone_exertion), formatMinutes(s.exertionMinutes), red)
                }

                // Morning Stability & Auto-Budget row (with optional flare-day manual override)
                MorningStabilityRow(
                    summary = s,
                    editingOverride = editingOverride,
                    onToggleEdit = { editingOverride = !editingOverride },
                    onStepOverride = { delta ->
                        val next = (s.dailyBudget + delta).coerceIn(3.0, 60.0)
                        PacingPrefs.setManualOverrideForDay(context, dayKey, next)
                    },
                    onResetAuto = {
                        PacingPrefs.setManualOverrideForDay(context, dayKey, null)
                        editingOverride = false
                    },
                )
            }
        }
    }
}

@Composable
private fun LivePacingGuardStrip(
    livePacing: LivePacingStatus,
    connected: Boolean,
    green: Color,
    amber: Color,
    red: Color,
    teal: Color,
    onOpenSettings: () -> Unit,
) {
    val colors = Forge.colors
    val bpm = livePacing.liveBpm
    val zoneColor = when (livePacing.zone) {
        PacingZone.REST -> teal
        PacingZone.ACTIVITY -> amber
        PacingZone.EXERTION -> red
        null -> colors.textTertiary
    }
    val zoneLabel = when (livePacing.zone) {
        PacingZone.REST -> stringResource(R.string.pacing_zone_rest)
        PacingZone.ACTIVITY -> stringResource(R.string.pacing_zone_activity)
        PacingZone.EXERTION -> stringResource(R.string.pacing_zone_exertion)
        null -> if (connected) stringResource(R.string.pacing_guard_waiting_hr) else stringResource(R.string.pacing_guard_disconnected)
    }

    val bannerBg = when {
        livePacing.episodeActive -> red.copy(alpha = 0.14f)
        livePacing.breachElapsedSec > 0 -> amber.copy(alpha = 0.14f)
        else -> colors.inset
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bannerBg)
            .clickable(onClick = onOpenSettings)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(zoneColor, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                if (bpm != null) stringResource(R.string.pacing_live_bpm_zone, bpm, zoneLabel) else zoneLabel,
                style = Forge.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = colors.text,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = if (livePacing.alertEnabled) (if (livePacing.episodeActive) red else green) else colors.textTertiary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                if (livePacing.alertEnabled) stringResource(R.string.pacing_guard_limit_chip, livePacing.exertionThresholdBpm)
                else stringResource(R.string.pacing_guard_off),
                style = Forge.type.caption,
                color = colors.textSecondary,
            )
        }
        if (livePacing.alertEnabled && livePacing.episodeActive) {
            Text(
                stringResource(R.string.pacing_guard_vibrating_now, livePacing.exertionThresholdBpm),
                style = Forge.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = red,
            )
        } else if (livePacing.alertEnabled && livePacing.breachElapsedSec > 0) {
            val dwell = livePacing.breachDwellSec.coerceAtLeast(1)
            val elapsed = livePacing.breachElapsedSec.coerceAtMost(dwell)
            Text(
                stringResource(R.string.pacing_guard_breach_countdown, elapsed, dwell),
                style = Forge.type.footnote,
                color = amber,
            )
            LinearProgressIndicator(
                progress = { (elapsed.toFloat() / dwell.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                color = amber,
                trackColor = colors.surface,
            )
        }
    }
}

@Composable
private fun PaceCurveChart(
    summary: PacingDaySummary,
    dayStartTs: Long,
    wakeHour: Int,
    bedHour: Int,
    lineColor: Color,
    guideColor: Color,
    capColor: Color,
    gridColor: Color,
) {
    val startTs = dayStartTs + wakeHour * 3600L
    val endTs = dayStartTs + bedHour * 3600L
    val spanSec = max(3600L, endTs - startTs).toFloat()
    val yMax = max(summary.dailyBudget * 1.15, max(summary.pointsUsed * 1.1, 2.0)).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
            val w = size.width
            val h = size.height
            fun yFor(pts: Double): Float = h - ((pts.toFloat() / yMax).coerceIn(0f, 1f) * h)
            fun xFor(ts: Long): Float = (((ts - startTs).toFloat() / spanSec).coerceIn(0f, 1f) * w)

            // Baseline axis
            drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = 1.dp.toPx())

            // Daily budget horizontal cap line
            val capY = yFor(summary.dailyBudget)
            drawLine(
                color = capColor,
                start = Offset(0f, capY),
                end = Offset(w, capY),
                strokeWidth = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )

            // Ideal time-of-day pace diagonal guide line (wake -> bedtime)
            drawLine(
                color = guideColor.copy(alpha = 0.55f),
                start = Offset(0f, h),
                end = Offset(w, capY),
                strokeWidth = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)),
            )

            // Cumulative PacePoints curve
            val pts = summary.curve
            if (pts.size >= 2) {
                val strokePath = Path()
                val fillPath = Path()
                pts.forEachIndexed { idx, p ->
                    val x = xFor(p.ts)
                    val y = yFor(p.cumulativePoints)
                    if (idx == 0) {
                        strokePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        strokePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                val lastX = xFor(pts.last().ts)
                fillPath.lineTo(lastX, h)
                fillPath.close()
                drawPath(fillPath, color = lineColor.copy(alpha = 0.14f))
                drawPath(strokePath, color = lineColor, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(lineColor, radius = 3.5.dp.toPx(), center = Offset(lastX, yFor(pts.last().cumulativePoints)))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.pacing_chart_wake, wakeHour), style = Forge.type.caption, color = Forge.colors.textTertiary)
            Text(stringResource(R.string.pacing_chart_ideal_now, summary.idealPaceNow), style = Forge.type.caption, color = Forge.colors.textTertiary)
            Text(stringResource(R.string.pacing_chart_bed, bedHour), style = Forge.type.caption, color = Forge.colors.textTertiary)
        }
    }
}

@Composable
private fun ZoneStatPill(label: String, duration: String, dotColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).background(dotColor, CircleShape))
        Text(label, style = Forge.type.caption, color = Forge.colors.textSecondary)
        Text(duration, style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold), color = Forge.colors.text)
    }
}

@Composable
private fun MorningStabilityRow(
    summary: PacingDaySummary,
    editingOverride: Boolean,
    onToggleEdit: () -> Unit,
    onStepOverride: (Double) -> Unit,
    onResetAuto: () -> Unit,
) {
    val st = summary.stability
    val stabilityLabel = when (st.score) {
        5 -> stringResource(R.string.pacing_stability_5)
        4 -> stringResource(R.string.pacing_stability_4)
        3 -> stringResource(R.string.pacing_stability_3)
        2 -> stringResource(R.string.pacing_stability_2)
        else -> stringResource(R.string.pacing_stability_1)
    }
    val pctMultiplier = (st.multiplier * 100.0).roundToInt()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Forge.colors.inset)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (st.hasBiometrics) stringResource(R.string.pacing_stability_headline, st.score, stabilityLabel)
                    else stringResource(R.string.pacing_stability_pending),
                    style = Forge.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = Forge.colors.text,
                )
                Text(
                    if (summary.budgetIsManualOverride) {
                        stringResource(R.string.pacing_budget_manual_note, summary.dailyBudget)
                    } else if (st.hasBiometrics) {
                        stringResource(R.string.pacing_budget_auto_note, pctMultiplier, summary.dailyBudget)
                    } else {
                        stringResource(R.string.pacing_budget_base_note, summary.dailyBudget)
                    },
                    style = Forge.type.caption,
                    color = Forge.colors.textSecondary,
                )
            }
            TextButton(onClick = onToggleEdit) {
                Text(
                    if (editingOverride) stringResource(R.string.pacing_done) else stringResource(R.string.pacing_adjust_today),
                    style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = Forge.colors.accent,
                )
            }
        }
        if (editingOverride) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onStepOverride(-1.0) }) { Text(stringResource(R.string.pacing_step_minus_one), color = Forge.colors.accent) }
                Text(stringResource(R.string.pacing_pts_value, summary.dailyBudget), style = Forge.type.subhead.copy(fontWeight = FontWeight.SemiBold), color = Forge.colors.text)
                TextButton(onClick = { onStepOverride(1.0) }) { Text(stringResource(R.string.pacing_step_plus_one), color = Forge.colors.accent) }
                Spacer(Modifier.weight(1f))
                if (summary.budgetIsManualOverride) {
                    TextButton(onClick = onResetAuto) {
                        Text(stringResource(R.string.pacing_use_auto), style = Forge.type.caption, color = Forge.colors.textSecondary)
                    }
                }
            }
        }
    }
}

private fun formatMinutes(minutes: Double): String {
    val total = minutes.roundToInt().coerceAtLeast(0)
    val h = total / 60
    val m = total % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
