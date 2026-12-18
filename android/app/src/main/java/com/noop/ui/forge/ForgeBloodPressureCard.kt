package com.noop.ui.forge

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.noop.R
import com.noop.analytics.BloodPressureCategory
import com.noop.analytics.BloodPressureClassifier
import com.noop.data.BloodPressureReading
import com.noop.data.BloodPressureStore
import com.noop.ingest.HealthConnectBpSync
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Restful Blood Pressure card for the Today screen.
 *
 * Automatically syncs readings written to Android Health Connect by OMRON connect (e.g., Evolv BP7000)
 * on app launch and resume, displays the latest SYS/DIA reading, ACC/AHA + ME/CFS Low BP / Pulse Pressure
 * status, and opens [ForgeBloodPressureSheet] on tap.
 */
@Composable
internal fun ForgeBloodPressureCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val readings by BloodPressureStore.readings.collectAsState()
    val syncState by HealthConnectBpSync.state.collectAsState()
    var sheetOpen by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
    ) { _ ->
        scope.launch { HealthConnectBpSync.syncIfPermitted(context, force = true) }
    }

    LaunchedEffect(Unit) {
        BloodPressureStore.ensureLoaded(context)
        HealthConnectBpSync.syncIfPermitted(context, force = false)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { HealthConnectBpSync.syncIfPermitted(context, force = false) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latest = readings.firstOrNull()
    val colors = Forge.colors

    ForgeCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { sheetOpen = true },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeMetrics.space2)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = colors.heart,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.bp_card_title),
                    style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (syncState.permissionGranted) {
                    IconButton(
                        onClick = { scope.launch { HealthConnectBpSync.syncIfPermitted(context, force = true) } },
                        enabled = !syncState.syncing,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.bp_sync_now),
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (latest != null) {
                val assessment = remember(latest) {
                    BloodPressureClassifier.assess(latest.systolicMmHg, latest.diastolicMmHg)
                }
                val badgeColor = bpCategoryColor(assessment.category)
                val badgeLabel = bpCategoryLabel(assessment.category)
                val stamp = remember(latest.tsEpochSec) { formatBpStamp(latest.tsEpochSec) }
                val source = remember(latest.sourcePackage) {
                    BloodPressureClassifier.friendlySourceName(latest.sourcePackage)
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.bp_reading_pair, latest.systolicMmHg, latest.diastolicMmHg),
                                style = Forge.type.title1.copy(fontWeight = FontWeight.Bold),
                                color = colors.text,
                            )
                            Text(
                                stringResource(R.string.bp_unit_mmhg),
                                style = Forge.type.caption,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                        Text(
                            if (source != null) stringResource(R.string.bp_stamp_with_source, stamp, source) else stamp,
                            style = Forge.type.caption,
                            color = colors.textSecondary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                badgeLabel,
                                style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = badgeColor,
                            )
                        }
                        Text(
                            if (assessment.narrowPulsePressure) {
                                stringResource(R.string.bp_pulse_pressure_narrow, assessment.pulsePressureMmHg)
                            } else {
                                stringResource(R.string.bp_pulse_pressure, assessment.pulsePressureMmHg)
                            },
                            style = Forge.type.caption,
                            color = if (assessment.narrowPulsePressure) ForgeTokens.Color.systemOrange.resolve() else colors.textTertiary,
                        )
                    }
                }

                // Compact 7-reading sparkline when multiple readings exist
                val recent = remember(readings) { readings.take(10).reversed() }
                if (recent.size >= 2) {
                    BpMiniSparkline(
                        readings = recent,
                        sysColor = colors.heart,
                        diaColor = ForgeTokens.Color.systemTeal.resolve(),
                    )
                }
            } else {
                Text(
                    if (syncState.permissionGranted) stringResource(R.string.bp_empty_waiting_omron)
                    else stringResource(R.string.bp_connect_blurb),
                    style = Forge.type.subhead,
                    color = colors.textSecondary,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (!syncState.permissionGranted && syncState.hcAvailable) {
                        TextButton(onClick = { permissionLauncher.launch(HealthConnectBpSync.REQUEST_PERMISSIONS) }) {
                            Text(stringResource(R.string.bp_connect_action), color = colors.accent)
                        }
                    } else if (syncState.permissionGranted) {
                        TextButton(onClick = { scope.launch { HealthConnectBpSync.syncIfPermitted(context, force = true) } }) {
                            Text(stringResource(R.string.bp_sync_now), color = colors.accent)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { sheetOpen = true }) {
                        Text(stringResource(R.string.bp_open_history), color = colors.textSecondary)
                    }
                }
            }
        }
    }

    if (sheetOpen) {
        ForgeOverlayPage(onDismiss = { sheetOpen = false }) {
            ForgeBloodPressureSheet(
                readings = readings,
                syncState = syncState,
                onRequestPermission = { permissionLauncher.launch(HealthConnectBpSync.REQUEST_PERMISSIONS) },
                onSyncNow = { scope.launch { HealthConnectBpSync.syncIfPermitted(context, force = true) } },
                onBack = { sheetOpen = false },
            )
        }
    }
}

@Composable
private fun BpMiniSparkline(
    readings: List<BloodPressureReading>,
    sysColor: Color,
    diaColor: Color,
) {
    Canvas(modifier = Modifier.fillMaxWidth().height(34.dp)) {
        val w = size.width
        val h = size.height
        val minVal = (readings.minOf { it.diastolicMmHg } - 8).coerceAtLeast(40).toFloat()
        val maxVal = (readings.maxOf { it.systolicMmHg } + 8).toFloat().coerceAtLeast(minVal + 20f)
        val span = maxVal - minVal
        val stepX = if (readings.size > 1) w / (readings.size - 1).toFloat() else w

        fun yFor(v: Int): Float = h - (((v.toFloat() - minVal) / span).coerceIn(0f, 1f) * h)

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
        drawPath(sysPath, color = sysColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawPath(diaPath, color = diaColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        val last = readings.last()
        drawCircle(sysColor, radius = 2.8.dp.toPx(), center = Offset(w, yFor(last.systolicMmHg)))
        drawCircle(diaColor, radius = 2.8.dp.toPx(), center = Offset(w, yFor(last.diastolicMmHg)))
    }
}

@Composable
internal fun bpCategoryColor(category: BloodPressureCategory): Color = when (category) {
    BloodPressureCategory.LOW -> ForgeTokens.Color.systemBlue.resolve()
    BloodPressureCategory.NORMAL -> ForgeTokens.Color.systemGreen.resolve()
    BloodPressureCategory.ELEVATED -> ForgeTokens.Color.systemOrange.resolve()
    BloodPressureCategory.STAGE_1 -> ForgeTokens.Color.systemOrange.resolve()
    BloodPressureCategory.STAGE_2 -> ForgeTokens.Color.systemRed.resolve()
}

@Composable
internal fun bpCategoryLabel(category: BloodPressureCategory): String = when (category) {
    BloodPressureCategory.LOW -> stringResource(R.string.bp_cat_low)
    BloodPressureCategory.NORMAL -> stringResource(R.string.bp_cat_normal)
    BloodPressureCategory.ELEVATED -> stringResource(R.string.bp_cat_elevated)
    BloodPressureCategory.STAGE_1 -> stringResource(R.string.bp_cat_stage1)
    BloodPressureCategory.STAGE_2 -> stringResource(R.string.bp_cat_stage2)
}

internal fun formatBpStamp(tsEpochSec: Long): String {
    val fmt = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
    return fmt.format(Date(tsEpochSec * 1000L))
}
