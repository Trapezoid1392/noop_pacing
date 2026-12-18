package com.noop.ui.forge

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.data.PemDayEntry
import com.noop.data.PemSymptomStore
import com.noop.data.PemTriggerAnalyzer
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Low-cognitive-load ME/CFS PEM Crash & Daily Symptom Tracker card for the Today screen.
 *
 * - 1-tap Crash/PEM severity selector (None / Mild / Moderate / Severe)
 * - Optional expandable 6-symptom severity taps (0–3)
 * - Automatic 24–72 hour delayed PEM trigger lookback (PacePoints & Over-Exertion minutes 1–3 days prior)
 * - Direct button to export the 30-day Clinician / ME/CFS Summary PDF
 */
@Composable
internal fun ForgePemCard(
    shown: LocalDate,
    onExportClinicianPdf: () -> Unit,
) {
    val context = LocalContext.current
    val dayKey = shown.toString()
    val allEntries by PemSymptomStore.entries.collectAsState()
    var expanded by remember(dayKey) { mutableStateOf(false) }

    LaunchedEffect(Unit) { PemSymptomStore.ensureLoaded(context) }

    val entry = remember(allEntries, dayKey) {
        allEntries.firstOrNull { it.dayKey == dayKey } ?: PemDayEntry(dayKey = dayKey)
    }
    val triggerSummary = remember(allEntries, dayKey) {
        PemTriggerAnalyzer.analyze(allEntries, dayKey)
    }

    val colors = Forge.colors
    val green = ForgeTokens.Color.systemGreen.resolve()
    val amber = ForgeTokens.Color.systemOrange.resolve()
    val red = ForgeTokens.Color.systemRed.resolve()

    fun save(updated: PemDayEntry) {
        PemSymptomStore.upsert(context, updated)
    }

    ForgeCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeMetrics.space2)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.pem_card_title),
                    style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        stringResource(if (expanded) R.string.pem_hide_symptoms else R.string.pem_log_symptoms),
                        style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                    )
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // 1-tap Crash / PEM severity selector
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val levels = listOf(
                    0 to (stringResource(R.string.pem_level_0) to green),
                    1 to (stringResource(R.string.pem_level_1) to amber),
                    2 to (stringResource(R.string.pem_level_2) to amber),
                    3 to (stringResource(R.string.pem_level_3) to red),
                )
                levels.forEach { (lvl, pair) ->
                    val (label, tint) = pair
                    val selected = entry.crashLevel == lvl
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) tint.copy(alpha = 0.20f) else colors.inset)
                            .clickable { save(entry.copy(crashLevel = lvl)) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = Forge.type.caption.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) tint else colors.textSecondary,
                        )
                    }
                }
            }

            // 24–72 hour delayed PEM trigger lookback banner when a crash is logged
            if (entry.crashLevel >= 1 && triggerSummary.latestCrashWindow.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.inset)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.pem_lookback_title),
                        style = Forge.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.text,
                    )
                    triggerSummary.latestCrashWindow.forEach { lag ->
                        val line = if (lag.pacePointsSpent != null) {
                            stringResource(
                                R.string.pem_lookback_row,
                                lag.lagHours,
                                lag.pacePointsSpent,
                                (lag.exertionMinutes ?: 0.0).roundToInt(),
                            )
                        } else {
                            stringResource(R.string.pem_lookback_no_data, lag.lagHours)
                        }
                        Text(
                            line,
                            style = Forge.type.caption,
                            color = if (lag.overBudget) red else colors.textSecondary,
                        )
                    }
                    triggerSummary.avgPeakPtsBeforeCrash?.let { avgPts ->
                        Text(
                            stringResource(R.string.pem_lookback_pattern, triggerSummary.crashDayCount30d, avgPts),
                            style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accent,
                        )
                    }
                }
            }

            // Expandable 6 ME/CFS symptom rows (0–3 tap dots)
            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SymptomTapRow(stringResource(R.string.pem_sym_fatigue), entry.fatigue) { save(entry.copy(fatigue = it)) }
                    SymptomTapRow(stringResource(R.string.pem_sym_brain_fog), entry.brainFog) { save(entry.copy(brainFog = it)) }
                    SymptomTapRow(stringResource(R.string.pem_sym_orthostatic), entry.orthostatic) { save(entry.copy(orthostatic = it)) }
                    SymptomTapRow(stringResource(R.string.pem_sym_unrefreshing), entry.unrefreshingSleep) { save(entry.copy(unrefreshingSleep = it)) }
                    SymptomTapRow(stringResource(R.string.pem_sym_pain), entry.pain) { save(entry.copy(pain = it)) }
                    SymptomTapRow(stringResource(R.string.pem_sym_sensory), entry.sensorySensitivity) { save(entry.copy(sensorySensitivity = it)) }
                }
            }

            // Footer: 30-day Clinician PDF export shortcut
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (triggerSummary.crashDayCount30d > 0) {
                    Text(
                        stringResource(R.string.pem_30d_count, triggerSummary.crashDayCount30d),
                        style = Forge.type.caption,
                        color = colors.textSecondary,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onExportClinicianPdf) {
                    Icon(
                        Icons.Rounded.Description,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        stringResource(R.string.clinician_pdf_button),
                        style = Forge.type.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SymptomTapRow(label: String, value: Int, onChange: (Int) -> Unit) {
    val colors = Forge.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Forge.type.footnote, color = colors.text, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (lvl in 0..3) {
                val active = value == lvl
                val dotColor = when {
                    !active -> colors.inset
                    lvl == 0 -> ForgeTokens.Color.systemGreen.resolve().copy(alpha = 0.25f)
                    lvl == 1 -> ForgeTokens.Color.systemOrange.resolve().copy(alpha = 0.25f)
                    lvl == 2 -> ForgeTokens.Color.systemOrange.resolve().copy(alpha = 0.45f)
                    else -> ForgeTokens.Color.systemRed.resolve().copy(alpha = 0.30f)
                }
                val txtColor = when {
                    !active -> colors.textTertiary
                    lvl == 0 -> ForgeTokens.Color.systemGreen.resolve()
                    lvl == 3 -> ForgeTokens.Color.systemRed.resolve()
                    else -> ForgeTokens.Color.systemOrange.resolve()
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .clickable { onChange(lvl) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        lvl.toString(),
                        style = Forge.type.caption.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                        color = txtColor,
                    )
                }
            }
        }
    }
}
