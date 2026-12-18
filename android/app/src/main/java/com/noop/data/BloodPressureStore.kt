package com.noop.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One blood pressure measurement stored on-device (synced via Android Health Connect from
 * OMRON connect / Evolv BP7000, or entered manually).
 */
data class BloodPressureReading(
    val tsEpochSec: Long,
    val systolicMmHg: Int,
    val diastolicMmHg: Int,
    val bodyPosition: String? = null,
    val sourcePackage: String? = null,
    val hcRecordId: String? = null,
) {
    /** Stable deduplication key: Health Connect record ID when available, else minute + SYS/DIA. */
    val dedupKey: String
        get() = hcRecordId?.takeIf { it.isNotBlank() }
            ?: "${tsEpochSec / 60L}:$systolicMmHg:$diastolicMmHg"

    fun toJson(): JSONObject = JSONObject()
        .put("ts", tsEpochSec)
        .put("sys", systolicMmHg)
        .put("dia", diastolicMmHg)
        .apply {
            if (!bodyPosition.isNullOrBlank()) put("pos", bodyPosition)
            if (!sourcePackage.isNullOrBlank()) put("src", sourcePackage)
            if (!hcRecordId.isNullOrBlank()) put("hcId", hcRecordId)
        }

    companion object {
        fun fromJson(o: JSONObject): BloodPressureReading? {
            val ts = o.optLong("ts", -1L)
            val sys = o.optInt("sys", -1)
            val dia = o.optInt("dia", -1)
            if (ts <= 0L || sys !in 40..300 || dia !in 20..220) return null
            return BloodPressureReading(
                tsEpochSec = ts,
                systolicMmHg = sys,
                diastolicMmHg = dia,
                bodyPosition = o.optString("pos").takeIf { it.isNotBlank() },
                sourcePackage = o.optString("src").takeIf { it.isNotBlank() },
                hcRecordId = o.optString("hcId").takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * Lightweight, idempotent on-device JSON store for Blood Pressure readings.
 *
 * Keeps blood pressure completely outside Room/GRDB migrations (`Analysis migration required: no`)
 * while providing reactive [StateFlow] updates to the Today card and history sheet.
 */
object BloodPressureStore {
    private const val FILE_NAME = "noop_blood_pressure.json"
    private const val MAX_STORED = 2_000

    private val lock = Any()
    @Volatile private var loaded = false
    private val _readings = MutableStateFlow<List<BloodPressureReading>>(emptyList())
    val readings: StateFlow<List<BloodPressureReading>> = _readings.asStateFlow()

    private fun storeFile(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun ensureLoaded(context: Context): List<BloodPressureReading> {
        if (loaded) return _readings.value
        synchronized(lock) {
            if (loaded) return _readings.value
            val parsed = readFromFile(storeFile(context))
            _readings.value = parsed
            loaded = true
            return parsed
        }
    }

    /** Idempotent merge of incoming readings; returns the count of newly added readings. */
    fun upsertAll(context: Context, incoming: List<BloodPressureReading>): Int {
        if (incoming.isEmpty()) return 0
        synchronized(lock) {
            val current = if (loaded) _readings.value else readFromFile(storeFile(context))
            val (merged, added) = merge(current, incoming)
            if (added > 0 || !loaded) {
                writeToFile(storeFile(context), merged)
                _readings.value = merged
                loaded = true
            }
            return added
        }
    }

    fun deleteByKey(context: Context, dedupKey: String) {
        synchronized(lock) {
            val current = if (loaded) _readings.value else readFromFile(storeFile(context))
            val next = current.filterNot { it.dedupKey == dedupKey }
            writeToFile(storeFile(context), next)
            _readings.value = next
            loaded = true
        }
    }

    /** Pure merge & deduplication helper (directly unit-testable without Android Context). */
    internal fun merge(
        existing: List<BloodPressureReading>,
        incoming: List<BloodPressureReading>,
    ): Pair<List<BloodPressureReading>, Int> {
        val byKey = LinkedHashMap<String, BloodPressureReading>(existing.size + incoming.size)
        val byMinuteTuple = HashSet<String>(existing.size)
        for (r in existing) {
            byKey[r.dedupKey] = r
            byMinuteTuple += "${r.tsEpochSec / 60L}:${r.systolicMmHg}:${r.diastolicMmHg}"
        }
        var added = 0
        for (r in incoming) {
            if (r.systolicMmHg !in 40..300 || r.diastolicMmHg !in 20..220 || r.tsEpochSec <= 0L) continue
            val minuteTuple = "${r.tsEpochSec / 60L}:${r.systolicMmHg}:${r.diastolicMmHg}"
            if (r.dedupKey in byKey || minuteTuple in byMinuteTuple) continue
            byKey[r.dedupKey] = r
            byMinuteTuple += minuteTuple
            added++
        }
        val sorted = byKey.values
            .sortedByDescending { it.tsEpochSec }
            .take(MAX_STORED)
        return sorted to added
    }

    internal fun serialize(list: List<BloodPressureReading>): String {
        val arr = JSONArray()
        for (r in list) arr.put(r.toJson())
        return arr.toString()
    }

    internal fun deserialize(raw: String): List<BloodPressureReading> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<BloodPressureReading>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(BloodPressureReading::fromJson)?.let { out += it }
        }
        return out.sortedByDescending { it.tsEpochSec }
    }

    private fun readFromFile(file: File): List<BloodPressureReading> {
        if (!file.exists()) return emptyList()
        return runCatching { deserialize(file.readText()) }.getOrDefault(emptyList())
    }

    private fun writeToFile(file: File, list: List<BloodPressureReading>) {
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
