package com.noop.ui.forge

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.noop.analytics.BloodPressureCategory
import com.noop.analytics.BloodPressureClassifier
import com.noop.data.BloodPressureReading
import com.noop.data.BloodPressureStore
import com.noop.data.PemDayEntry
import com.noop.data.PemSymptomStore
import com.noop.data.PemTriggerAnalyzer
import com.noop.ui.PacingPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Generates an on-device 30-day ME/CFS & Autonomic Clinician Summary PDF using Android's native
 * [PdfDocument] (zero cloud upload) and shares it via the system share sheet.
 */
object ClinicianSummaryPdf {
    private const val PAGE_W = 612
    private const val PAGE_H = 792
    private const val MARGIN = 40f

    suspend fun exportAndShare(context: Context): Boolean = withContext(Dispatchers.IO) {
        val entries = PemSymptomStore.ensureLoaded(context)
        val bpReadings = BloodPressureStore.ensureLoaded(context)
        val today = LocalDate.now()
        val file = renderPdf(context, entries, bpReadings, today) ?: return@withContext false

        withContext(Dispatchers.Main) {
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Noop-Pacing 30-Day ME/CFS Summary ($today)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(share, null))
            }.isSuccess
        }
    }

    internal fun renderPdf(
        context: Context,
        allEntries: List<PemDayEntry>,
        allBp: List<BloodPressureReading>,
        today: LocalDate,
    ): File? = runCatching {
        val cutoff30 = today.minusDays(30)
        val cutoff30Sec = cutoff30.atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond()
        val entries30 = allEntries.filter {
            runCatching { !LocalDate.parse(it.dayKey).isBefore(cutoff30) }.getOrDefault(false)
        }.sortedByDescending { it.dayKey }
        val bp30 = allBp.filter { it.tsEpochSec >= cutoff30Sec }.sortedByDescending { it.tsEpochSec }
        val trigger = PemTriggerAnalyzer.analyze(allEntries, today.toString())

        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, 1).create())
        val c = page.canvas

        val sage = Color.rgb(53, 94, 90)
        val darkInk = Color.rgb(25, 49, 56)
        val mutedInk = Color.rgb(92, 112, 110)
        val ruleColor = Color.rgb(210, 224, 219)

        val headerBg = Paint().apply { color = sage; style = Paint.Style.FILL }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(205, 236, 225); textSize = 10.5f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sage; textSize = 12.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = darkInk; textSize = 10f }
        val boldBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = darkInk; textSize = 10f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 9f }
        val rulePaint = Paint().apply { color = ruleColor; strokeWidth = 1f }

        // Header banner
        c.drawRect(0f, 0f, PAGE_W.toFloat(), 74f, headerBg)
        c.drawText("Noop-Pacing — 30-Day ME/CFS & Autonomic Summary", MARGIN, 34f, titlePaint)
        c.drawText(
            "Period: $cutoff30 to $today   ·   HR Ceiling: ${PacingPrefs.exertionBpm(context)} BPM (${PacingPrefs.breachDwellSec(context)}s / ${PacingPrefs.repeatIntervalSec(context)}s)   ·   Base Budget: ${"%.1f".format(PacingPrefs.baseDailyBudget(context))} pts",
            MARGIN,
            54f,
            subtitlePaint,
        )

        var y = 100f

        // Section 1: Pacing & PEM Overview
        c.drawText("1. Pacing & Post-Exertional Malaise (PEM) Overview", MARGIN, y, sectionPaint)
        y += 16f
        val ptsValues = entries30.mapNotNull { it.pacePointsSpent }
        val stabValues = entries30.mapNotNull { it.stabilityScore }
        val avgPts = if (ptsValues.isNotEmpty()) "%.1f pts/day".format(ptsValues.average()) else "No data yet"
        val avgStab = if (stabValues.isNotEmpty()) "%.1f / 5".format(stabValues.average()) else "No data yet"
        val crashSummary = "${trigger.crashDayCount30d} day(s) logged in last 30 days"
        c.drawText("Average Daily Energy Expended: $avgPts   ·   Avg Morning Stability: $avgStab", MARGIN, y, bodyPaint)
        y += 15f
        c.drawText("PEM / Crash Days: $crashSummary", MARGIN, y, bodyPaint)
        y += 15f
        trigger.avgPeakPtsBeforeCrash?.let { peakPts ->
            val peakEx = (trigger.avgPeakExertionMinBeforeCrash ?: 0.0).roundToInt()
            c.drawText(
                "24–72h Pre-Crash Pattern: Avg peak ${"%.1f".format(peakPts)} PacePoints (${peakEx} min over HR ceiling) before crash days.",
                MARGIN,
                y,
                boldBody,
            )
            y += 15f
        }
        y += 8f
        c.drawLine(MARGIN, y, PAGE_W - MARGIN, y, rulePaint)
        y += 18f

        // Section 2: Blood Pressure (OMRON connect via Health Connect)
        c.drawText("2. Blood Pressure Summary (OMRON connect / Health Connect)", MARGIN, y, sectionPaint)
        y += 16f
        if (bp30.isEmpty()) {
            c.drawText("No blood pressure readings recorded in the last 30 days.", MARGIN, y, mutedPaint)
            y += 16f
        } else {
            val avgSys = bp30.map { it.systolicMmHg }.average().roundToInt()
            val avgDia = bp30.map { it.diastolicMmHg }.average().roundToInt()
            val avgPp = bp30.map { (it.systolicMmHg - it.diastolicMmHg).coerceAtLeast(0) }.average().roundToInt()
            val lowCount = bp30.count { BloodPressureClassifier.assess(it.systolicMmHg, it.diastolicMmHg).category == BloodPressureCategory.LOW }
            val narrowCount = bp30.count { BloodPressureClassifier.assess(it.systolicMmHg, it.diastolicMmHg).narrowPulsePressure }
            c.drawText(
                "30-Day Mean (${bp30.size} readings): $avgSys / $avgDia mmHg   ·   Avg Pulse Pressure: $avgPp mmHg",
                MARGIN,
                y,
                boldBody,
            )
            y += 14f
            c.drawText(
                "Low BP (<90/60): $lowCount reading(s)   ·   Narrow Pulse Pressure (<25 mmHg): $narrowCount reading(s)",
                MARGIN,
                y,
                bodyPaint,
            )
            y += 16f
            val stampFmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
            bp30.take(6).forEach { r ->
                val a = BloodPressureClassifier.assess(r.systolicMmHg, r.diastolicMmHg)
                val stamp = stampFmt.format(Date(r.tsEpochSec * 1000L))
                val src = BloodPressureClassifier.friendlySourceName(r.sourcePackage) ?: "Recorded"
                c.drawText(
                    "• $stamp:  ${r.systolicMmHg}/${r.diastolicMmHg} mmHg  (PP ${a.pulsePressureMmHg}, ${a.category.name})  — $src",
                    MARGIN + 6f,
                    y,
                    mutedPaint,
                )
                y += 13f
            }
        }
        y += 8f
        c.drawLine(MARGIN, y, PAGE_W - MARGIN, y, rulePaint)
        y += 18f

        // Section 3: Recent 14-Day Pacing & Symptom Log Table
        c.drawText("3. Recent Daily Pacing & Symptom Log (Last 14 Days)", MARGIN, y, sectionPaint)
        y += 16f
        c.drawText("Date", MARGIN, y, boldBody)
        c.drawText("PacePoints", MARGIN + 85f, y, boldBody)
        c.drawText("Over Limit", MARGIN + 175f, y, boldBody)
        c.drawText("Stability", MARGIN + 255f, y, boldBody)
        c.drawText("PEM Level", MARGIN + 330f, y, boldBody)
        c.drawText("Symptoms (0–18)", MARGIN + 420f, y, boldBody)
        y += 6f
        c.drawLine(MARGIN, y, PAGE_W - MARGIN, y, rulePaint)
        y += 13f

        entries30.take(14).forEach { e ->
            if (y > PAGE_H - 60f) return@forEach
            val ptsStr = if (e.pacePointsSpent != null && e.dailyBudget != null) {
                "${"%.1f".format(e.pacePointsSpent)} / ${"%.1f".format(e.dailyBudget)}"
            } else if (e.pacePointsSpent != null) {
                "%.1f pts".format(e.pacePointsSpent)
            } else {
                "—"
            }
            val exStr = e.exertionMinutes?.let { "${it.roundToInt()} min" } ?: "—"
            val stStr = e.stabilityScore?.let { "$it / 5" } ?: "—"
            val pemStr = when (e.crashLevel) {
                1 -> "Mild PEM"
                2 -> "Moderate PEM"
                3 -> "Severe Crash"
                else -> "None"
            }
            c.drawText(e.dayKey, MARGIN, y, bodyPaint)
            c.drawText(ptsStr, MARGIN + 85f, y, bodyPaint)
            c.drawText(exStr, MARGIN + 175f, y, bodyPaint)
            c.drawText(stStr, MARGIN + 255f, y, bodyPaint)
            c.drawText(pemStr, MARGIN + 330f, y, bodyPaint)
            c.drawText("${e.symptomTotal} / 18", MARGIN + 420f, y, bodyPaint)
            y += 14f
        }

        // Footer
        c.drawLine(MARGIN, PAGE_H - 42f, PAGE_W - MARGIN, PAGE_H - 42f, rulePaint)
        c.drawText(
            "Generated on-device by Noop-Pacing (offline; no cloud data). For clinician discussion only — not a medical diagnosis.",
            MARGIN,
            PAGE_H - 26f,
            mutedPaint,
        )

        doc.finishPage(page)
        val outDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val outFile = File(outDir, "Noop-Pacing-Clinician-Summary-$today.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        outFile
    }.getOrNull()
}
