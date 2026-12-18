package com.noop.ingest

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.noop.data.BloodPressureReading
import com.noop.data.BloodPressureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Live status of automatic Health Connect blood pressure sync (OMRON connect → Health Connect → Noop-Pacing). */
data class BpSyncState(
    val hcAvailable: Boolean = false,
    val permissionGranted: Boolean = false,
    val syncing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val lastAddedCount: Int = 0,
    val lastError: String? = null,
)

/**
 * Automatic on-device Blood Pressure reader for Android Health Connect.
 *
 * Modeled after `FoodHealthConnect`: requests only `READ_BLOOD_PRESSURE` (plus optional history)
 * so it never alters the existing `HealthConnectImporter.ImportType` selection or tests.
 */
object HealthConnectBpSync {
    val READ_PERMISSION: String = HealthPermission.getReadPermission(BloodPressureRecord::class)
    val REQUEST_PERMISSIONS: Set<String> = setOf(
        READ_PERMISSION,
        HealthConnectImporter.HISTORY_PERMISSION,
    )

    private const val AUTO_SYNC_THROTTLE_MS = 2 * 60 * 1000L
    private const val INITIAL_LOOKBACK_DAYS = 90L
    private const val INCREMENTAL_LOOKBACK_DAYS = 14L

    private val _state = MutableStateFlow(BpSyncState())
    val state: StateFlow<BpSyncState> = _state.asStateFlow()

    fun isAvailable(context: Context): Boolean = runCatching {
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }.getOrDefault(false)

    suspend fun refreshStatus(context: Context): Boolean = withContext(Dispatchers.IO) {
        BloodPressureStore.ensureLoaded(context)
        val available = isAvailable(context)
        if (!available) {
            _state.value = _state.value.copy(hcAvailable = false, permissionGranted = false)
            return@withContext false
        }
        val granted = runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            READ_PERMISSION in client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
        _state.value = _state.value.copy(hcAvailable = true, permissionGranted = granted)
        granted
    }

    /**
     * Pulls new [BloodPressureRecord] entries from Health Connect into [BloodPressureStore].
     * When [force] is false, skips if synced within the last 2 minutes.
     */
    suspend fun syncIfPermitted(context: Context, force: Boolean = false): Int = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val cur = _state.value
        if (!force && cur.lastSyncedAtMs > 0L && nowMs - cur.lastSyncedAtMs < AUTO_SYNC_THROTTLE_MS) {
            return@withContext 0
        }
        if (cur.syncing) return@withContext 0

        val granted = refreshStatus(context)
        if (!granted) return@withContext 0

        _state.value = _state.value.copy(syncing = true, lastError = null)
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val existing = BloodPressureStore.ensureLoaded(context)
            val lookbackDays = if (existing.isEmpty() || force) INITIAL_LOOKBACK_DAYS else INCREMENTAL_LOOKBACK_DAYS
            val end = Instant.now()
            val start = end.minus(lookbackDays, ChronoUnit.DAYS)

            val collected = mutableListOf<BloodPressureReading>()
            var pageToken: String? = null
            var pages = 0
            do {
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = BloodPressureRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start, end),
                        pageToken = pageToken,
                    ),
                )
                for (rec in response.records) {
                    val sys = rec.systolic.inMillimetersOfMercury.roundToInt()
                    val dia = rec.diastolic.inMillimetersOfMercury.roundToInt()
                    if (sys in 40..300 && dia in 20..220) {
                        collected += BloodPressureReading(
                            tsEpochSec = rec.time.epochSecond,
                            systolicMmHg = sys,
                            diastolicMmHg = dia,
                            bodyPosition = bodyPositionLabel(rec.bodyPosition),
                            sourcePackage = rec.metadata.dataOrigin.packageName,
                            hcRecordId = rec.metadata.id,
                        )
                    }
                }
                pageToken = response.pageToken
                pages++
            } while (pageToken != null && pages < 20)

            val added = BloodPressureStore.upsertAll(context, collected)
            _state.value = _state.value.copy(
                syncing = false,
                lastSyncedAtMs = System.currentTimeMillis(),
                lastAddedCount = added,
                lastError = null,
            )
            added
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                syncing = false,
                lastError = t.message ?: t.javaClass.simpleName,
            )
            0
        }
    }

    private fun bodyPositionLabel(pos: Int): String? = when (pos) {
        BloodPressureRecord.BODY_POSITION_SITTING_DOWN -> "Sitting"
        BloodPressureRecord.BODY_POSITION_STANDING_UP -> "Standing"
        BloodPressureRecord.BODY_POSITION_LYING_DOWN -> "Lying"
        BloodPressureRecord.BODY_POSITION_RECLINING -> "Reclining"
        else -> null
    }
}
