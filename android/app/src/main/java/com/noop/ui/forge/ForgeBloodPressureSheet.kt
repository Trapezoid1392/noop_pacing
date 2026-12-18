package com.noop.ui.forge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.noop.analytics.BloodPressureClassifier
import com.noop.data.BloodPressureReading
import com.noop.data.BloodPressureStore
import com.noop.ingest.BpSyncState

/**
 * Full Blood Pressure history, 14/30-day trend chart, OMRON Health Connect sync controls,
 * and optional manual reading entry.
 */
@Composable
internal fun ForgeBloodPressureSheet(
    readings: List<BloodPressureReading>,
    syncState: BpSyncState,
    onRequestPermission: () -> Unit,
    onSyncNow: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var windowDays by remember { mutableIntStateOf(14) }
    var addingManual by remember { mutableStateOf(false) }
    var manualSys by remember { mutableIntStateOf(118) }
    var manualDia by remember { mutableIntStateOf(76) }

    BackHandler(onBack = onBack)

    val cutoffSec = remember(windowDays) { System.currentTimeMillis() / 1000L - windowDays * 86_400L }
    val chartReadings = remember(readings, cutoffSec) {
        readings.filter { it.tsEpochSec >= cutoffSec }.sortedBy { it.tsEpochSec }
    }

    SettingsColumn {
        PageTitle(stringResource(R.string.bp_sheet_title), onBack)

        // 1. OMRON connect / Health Connect Sync Card
        SettingsCard(
            stringResource(R.string.bp_sync_section_title),
            stringResource(R.string.bp_omron_setup_guide),
            active = syncState.permissionGranted,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ForgeMetrics.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!syncState.permissionGranted) {
                    Button(
                        onClick = onRequestPermission,
                        enabled = syncState.hcAvailable,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Forge.colors.accent,
                            contentColor = Forge.colors.onAccent,
                        ),
                    ) {
                        Text(stringResource(R.string.bp_connect_action), style = Forge.type.footnote)
                    }
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = !syncState.syncing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Forge.colors.accent,
                            contentColor = Forge.colors.onAccent,
                        ),
                    ) {
                        Text(
                            stringResource(if (syncState.syncing) R.string.bp_syncing else R.string.bp_sync_now),
                            style = Forge.type.footnote,
                        )
                    }
                }
                OutlinedButton(onClick = { addingManual = !addingManual }) {
                    Text(
                        stringResource(if (addingManual) R.string.bp_cancel else R.string.bp_add_manual),
                        style = Forge.type.footnote,
                        color = Forge.colors.text,
                    )
                }
            }
            if (!syncState.hcAvailable) {
                Text(
                    stringResource(R.string.bp_hc_unavailable),
                    style = Forge.type.caption,
                    color = ForgeTokens.Color.systemOrange.resolve(),
                )
            } else if (syncState.lastSyncedAtMs > 0L) {
                Text(
                    stringResource(R.string.bp_last_synced, formatBpStamp(syncState.lastSyncedAtMs / 1000L)),
                    style = Forge.type.caption,
                    color = Forge.colors.textSecondary,
                )
            }
            if (addingManual) {
                RowDivider()
                SettingRow(stringResource(R.string.bp_systolic_label)) {
                    Stepper(
                        stringResource(R.string.bp_single_mmhg, manualSys),
                        onMinus = { manualSys = (manualSys - 1).coerceAtLeast(60) },
                        onPlus = { manualSys = (manualSys + 1).coerceAtMost(240) },
                    )
                }
                RowDivider()
                SettingRow(stringResource(R.string.bp_diastolic_label)) {
                    Stepper(
                        stringResource(R.string.bp_single_mmhg, manualDia),
                        onMinus = { manualDia = (manualDia - 1).coerceAtLeast(35) },
                        onPlus = { manualDia = (manualDia + 1).coerceAtMost(160) },
                    )
                }
                RowDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = {
                            BloodPressureStore.upsertAll(
                                context,
                                listOf(
                                    BloodPressureReading(
                                        tsEpochSec = System.currentTimeMillis() / 1000L,
                                        systolicMmHg = manualSys,
                                        diastolicMmHg = manualDia,
                                        sourcePackage = "manual",
                                    ),
                                ),
                            )
                            addingManual = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Forge.colors.accent,
                            contentColor = Forge.colors.onAccent,
                        ),
                    ) {
                        Text(stringResource(R.string.bp_save_reading), style = Forge.type.footnote)
                    }
                }
            }
        }

        // 2. Trend Chart Card (14d / 30d)
        SettingsCard(stringResource(R.string.bp_trend_title), null) {
            Segmented(
                options = listOf(14, 30),
                selected = windowDays,
                label = { d -> stringResource(R.string.bp_window_days, d) },
                onSelect = { windowDays = it },
            )
            if (chartReadings.size >= 2) {
                BpTrendCanvas(
                    readings = chartReadings,
                    sysColor = Forge.colors.heart,
                    diaColor = ForgeTokens.Color.systemTeal.resolve(),
                    refColor = ForgeTokens.Color.systemGreen.resolve().copy(alpha = 0.45f),
                    gridColor = Forge.colors.divider,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.bp_legend_sys), style = Forge.type.caption, color = Forge.colors.heart)
                    Text(stringResource(R.string.bp_legend_ref), style = Forge.type.caption, color = Forge.colors.textTertiary)
                    Text(stringResource(R.string.bp_legend_dia), style = Forge.type.caption, color = ForgeTokens.Color.systemTeal.resolve())
                }
            } else {
                Text(
                    stringResource(R.string.bp_trend_empty),
                    style = Forge.type.footnote,
                    color = Forge.colors.textSecondary,
                )
            }
        }

        // 3. History List Card
        SettingsCard(stringResource(R.string.bp_history_title), null) {
            if (readings.isEmpty()) {
                Text(
                    stringResource(R.string.bp_history_empty),
                    style = Forge.type.footnote,
                    color = Forge.colors.textSecondary,
                )
            } else {
                readings.take(40).forEachIndexed { idx, r ->
                    if (idx > 0) RowDivider()
                    val assessment = BloodPressureClassifier.assess(r.systolicMmHg, r.diastolicMmHg)
                    val color = bpCategoryColor(assessment.category)
                    val src = BloodPressureClassifier.friendlySourceName(r.sourcePackage)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    stringResource(R.string.bp_reading_pair_mmhg, r.systolicMmHg, r.diastolicMmHg),
                                    style = Forge.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = Forge.colors.text,
                                )
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(color.copy(alpha = 0.14f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        bpCategoryLabel(assessment.category),
                                        style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                        color = color,
                                    )
                                }
                            }
                            Text(
                                if (src != null) stringResource(R.string.bp_history_meta_src, formatBpStamp(r.tsEpochSec), assessment.pulsePressureMmHg, src)
                                else stringResource(R.string.bp_history_meta, formatBpStamp(r.tsEpochSec), assessment.pulsePressureMmHg),
                                style = Forge.type.caption,
                                color = Forge.colors.textSecondary,
                            )
                        }
                        if (r.sourcePackage == "manual") {
                            IconButton(
                                onClick = { BloodPressureStore.deleteByKey(context, r.dedupKey) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.bp_delete),
                                    tint = Forge.colors.textTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BpTrendCanvas(
    readings: List<BloodPressureReading>,
    sysColor: Color,
    diaColor: Color,
    refColor: Color,
    gridColor: Color,
) {
    Canvas(modifier = Modifier.fillMaxWidth().height(128.dp).padding(vertical = 6.dp)) {
        val w = size.width
        val h = size.height
        val minVal = minOf(50, readings.minOf { it.diastolicMmHg } - 10).toFloat()
        val maxVal = maxOf(150, readings.maxOf { it.systolicMmHg } + 10).toFloat()
        val span = (maxVal - minVal).coerceAtLeast(30f)
        val stepX = if (readings.size > 1) w / (readings.size - 1).toFloat() else w

        fun yFor(v: Int): Float = h - (((v.toFloat() - minVal) / span).coerceIn(0f, 1f) * h)

        drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = 1.dp.toPx())

        // Normal 120 & 80 mmHg dashed reference lines
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
        drawLine(refColor, Offset(0f, yFor(120)), Offset(w, yFor(120)), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        drawLine(refColor, Offset(0f, yFor(80)), Offset(w, yFor(80)), strokeWidth = 1.dp.toPx(), pathEffect = dash)

        val sysPath = Path()
        val diaPath = Path()
        readings.forEachIndexed { idx, r ->
            val x = idx * stepX
            val sy = yFor(r.systolicMmHg)
            val dy = yFor(r.diastolicMmHg)
            if (idx == 0) {
                sysPath.moveTo(x, sy)
                diaPath.moveTo(x, dy)
            } else {
                sysPath.lineTo(x, sy)
                diaPath.lineTo(x, dy)
            }
        }
        drawPath(sysPath, color = sysColor, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
        drawPath(diaPath, color = diaColor, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
        readings.forEachIndexed { idx, r ->
            val x = idx * stepX
            drawCircle(sysColor, radius = 3.dp.toPx(), center = Offset(x, yFor(r.systolicMmHg)))
            drawCircle(diaColor, radius = 3.dp.toPx(), center = Offset(x, yFor(r.diastolicMmHg)))
        }
    }
}
