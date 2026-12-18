package com.noop.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * One day's ME/CFS Post-Exertional Malaise (PEM) & symptom check-in stored on-device.
 *
 * Also snapshots that day's [pacePointsSpent] and [exertionMinutes] whenever Today's pacing
 * summary evaluates, enabling instant 24–72 hour delayed PEM trigger lookback.
 */
data class PemDayEntry(
    val dayKey: String,
    /** 0 = None, 1 = Mild PEM, 2 = Moderate PEM, 3 = Severe Crash. */
    val crashLevel: Int = 0,
    val fatigue: Int = 0,
    val brainFog: Int = 0,
    val orthostatic: Int = 0,
    val unrefreshingSleep: Int = 0,
    val pain: Int = 0,
    val sensorySensitivity: Int = 0,
    val pacePointsSpent: Double? = null,
    val exertionMinutes: Double? = null,
    val dailyBudget: Double? = null,
    val stabilityScore: Int? = null,
) {
    val symptomTotal: Int
        get() = fatigue + brainFog + orthostatic + unrefreshingSleep + pain + sensorySensitivity

    fun toJson(): JSONObject = JSONObject()
        .put("day", dayKey)
        .put("crash", crashLevel)
        .put("fatigue", fatigue)
        .put("fog", brainFog)
        .put("ortho", orthostatic)
        .put("sleep", unrefreshingSleep)
        .put("pain", pain)
        .put("sensory", sensorySensitivity)
        .apply {
            if (pacePointsSpent != null) put("pts", pacePointsSpent)
            if (exertionMinutes != null) put("exMin", exertionMinutes)
            if (dailyBudget != null) put("bud", dailyBudget)
            if (stabilityScore != null) put("stab", stabilityScore)
        }

    companion object {
        fun fromJson(o: JSONObject): PemDayEntry? {
            val day = o.optString("day").takeIf { it.length == 10 } ?: return null
            return PemDayEntry(
                dayKey = day,
                crashLevel = o.optInt("crash", 0).coerceIn(0, 3),
                fatigue = o.optInt("fatigue", 0).coerceIn(0, 3),
                brainFog = o.optInt("fog", 0).coerceIn(0, 3),
                orthostatic = o.optInt("ortho", 0).coerceIn(0, 3),
                unrefreshingSleep = o.optInt("sleep", 0).coerceIn(0, 3),
                pain = o.optInt("pain", 0).coerceIn(0, 3),
                sensorySensitivity = o.optInt("sensory", 0).coerceIn(0, 3),
                pacePointsSpent = if (o.has("pts") && !o.isNull("pts")) o.getDouble("pts") else null,
                exertionMinutes = if (o.has("exMin") && !o.isNull("exMin")) o.getDouble("exMin") else null,
                dailyBudget = if (o.has("bud") && !o.isNull("bud")) o.getDouble("bud") else null,
                stabilityScore = if (o.has("stab") && !o.isNull("stab")) o.getInt("stab") else null,
            )
        }
    }
}

/** One prior day (24h, 48h, or 72h earlier) in a crash day's delayed PEM trigger window. */
data class PemLagDay(
    val lagHours: Int,
    val dayKey: String,
    val pacePointsSpent: Double?,
    val exertionMinutes: Double?,
    val overBudget: Boolean,
)

/** Aggregated 24–72h PEM trigger analysis across logged crash days. */
data class PemTriggerSummary(
    val crashDayCount30d: Int,
    val avgPeakPtsBeforeCrash: Double?,
    val avgPeakExertionMinBeforeCrash: Double?,
    val latestCrashWindow: List<PemLagDay>,
)

object PemTriggerAnalyzer {

    /**
     * Inspects 24h, 48h, and 72h prior to [targetDayKey] to surface delayed PEM triggers,
     * plus averages across all crash days in the last 30 days.
     */
    fun analyze(entries: List<PemDayEntry>, targetDayKey: String): PemTriggerSummary {
        val byDay = entries.associateBy { it.dayKey }
        val targetDate = runCatching { LocalDate.parse(targetDayKey) }.getOrNull() ?: LocalDate.now()
        val cutoff30 = targetDate.minusDays(30)

        fun lagWindowFor(date: LocalDate): List<PemLagDay> = listOf(1L, 2L, 3L).map { offset ->
            val d = date.minusDays(offset)
            val key = d.toString()
            val row = byDay[key]
            val pts = row?.pacePointsSpent
            val bud = row?.dailyBudget
            PemLagDay(
                lagHours = (offset * 24).toInt(),
                dayKey = key,
                pacePointsSpent = pts,
                exertionMinutes = row?.exertionMinutes,
                overBudget = pts != null && bud != null && pts > bud,
            )
        }

        val recentCrashes = entries.filter { entry ->
            entry.crashLevel >= 1 && runCatching { !LocalDate.parse(entry.dayKey).isBefore(cutoff30) }.getOrDefault(false)
        }

        val peakPts = mutableListOf<Double>()
        val peakEx = mutableListOf<Double>()
        for (crash in recentCrashes) {
            val d = runCatching { LocalDate.parse(crash.dayKey) }.getOrNull() ?: continue
            val win = lagWindowFor(d)
            win.mapNotNull { it.pacePointsSpent }.maxOrNull()?.let { peakPts += it }
            win.mapNotNull { it.exertionMinutes }.maxOrNull()?.let { peakEx += it }
        }

        val targetEntry = byDay[targetDayKey]
        val latestWindow = if (targetEntry != null && targetEntry.crashLevel >= 1) {
            lagWindowFor(targetDate)
        } else {
            emptyList()
        }

        return PemTriggerSummary(
            crashDayCount30d = recentCrashes.size,
            avgPeakPtsBeforeCrash = if (peakPts.isNotEmpty()) peakPts.average() else null,
            avgPeakExertionMinBeforeCrash = if (peakEx.isNotEmpty()) peakEx.average() else null,
            latestCrashWindow = latestWindow,
        )
    }
}

/** On-device JSON store for ME/CFS PEM crash & symptom check-ins. */
object PemSymptomStore {
    private const val FILE_NAME = "noop_pem_symptoms.json"
    private const val MAX_DAYS = 730

    private val lock = Any()
    @Volatile private var loaded = false
    private val _entries = MutableStateFlow<List<PemDayEntry>>(emptyList())
    val entries: StateFlow<List<PemDayEntry>> = _entries.asStateFlow()

    private fun storeFile(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun ensureLoaded(context: Context): List<PemDayEntry> {
        if (loaded) return _entries.value
        synchronized(lock) {
            if (loaded) return _entries.value
            val parsed = readFromFile(storeFile(context))
            _entries.value = parsed
            loaded = true
            return parsed
        }
    }

    fun upsert(context: Context, entry: PemDayEntry) {
        synchronized(lock) {
            val current = if (loaded) _entries.value else readFromFile(storeFile(context))
            val byDay = current.associateBy { it.dayKey }.toMutableMap()
            val prev = byDay[entry.dayKey]
            // Preserve snapshotted pacing metrics if the new update didn't supply them.
            val merged = entry.copy(
                pacePointsSpent = entry.pacePointsSpent ?: prev?.pacePointsSpent,
                exertionMinutes = entry.exertionMinutes ?: prev?.exertionMinutes,
                dailyBudget = entry.dailyBudget ?: prev?.dailyBudget,
                stabilityScore = entry.stabilityScore ?: prev?.stabilityScore,
            )
            byDay[entry.dayKey] = merged
            val sorted = byDay.values.sortedByDescending { it.dayKey }.take(MAX_DAYS)
            writeToFile(storeFile(context), sorted)
            _entries.value = sorted
            loaded = true
        }
    }

    /** Records a day's pacing metrics without touching any logged symptoms or crash level. */
    fun snapshotPacingMetrics(
        context: Context,
        dayKey: String,
        pointsUsed: Double,
        exertionMinutes: Double,
        dailyBudget: Double,
        stabilityScore: Int,
    ) {
        synchronized(lock) {
            val current = if (loaded) _entries.value else readFromFile(storeFile(context))
            val byDay = current.associateBy { it.dayKey }.toMutableMap()
            val prev = byDay[dayKey] ?: PemDayEntry(dayKey = dayKey)
            val updated = prev.copy(
                pacePointsSpent = pointsUsed,
                exertionMinutes = exertionMinutes,
                dailyBudget = dailyBudget,
                stabilityScore = stabilityScore,
            )
            if (updated == prev && loaded) return
            byDay[dayKey] = updated
            val sorted = byDay.values.sortedByDescending { it.dayKey }.take(MAX_DAYS)
            writeToFile(storeFile(context), sorted)
            _entries.value = sorted
            loaded = true
        }
    }

    internal fun serialize(list: List<PemDayEntry>): String {
        val arr = JSONArray()
        for (e in list) arr.put(e.toJson())
        return arr.toString()
    }

    internal fun deserialize(raw: String): List<PemDayEntry> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<PemDayEntry>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(PemDayEntry::fromJson)?.let { out += it }
        }
        return out.sortedByDescending { it.dayKey }
    }

    private fun readFromFile(file: File): List<PemDayEntry> {
        if (!file.exists()) return emptyList()
        return runCatching { deserialize(file.readText()) }.getOrDefault(emptyList())
    }

    private fun writeToFile(file: File, list: List<PemDayEntry>) {
        runCatching {
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(serialize(list))
            if (!tmp.renameTo(file)) {
                file.writeText(serialize(list))
                tmp.delete()
            }
        }
    }
}
