package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BloodPressureStoreTest {

    @Test
    fun `merges idempotently without duplicating by hcRecordId or minute tuple`() {
        val r1 = BloodPressureReading(1_700_000_000L, 118, 76, "Sitting", "jp.co.omron.connect", "hc-1")
        val r2 = BloodPressureReading(1_700_003_600L, 124, 80, "Sitting", "jp.co.omron.connect", "hc-2")

        val (first, added1) = BloodPressureStore.merge(emptyList(), listOf(r1, r2))
        assertEquals(2, added1)
        assertEquals(listOf(r2, r1), first) // newest first

        // Repeat with same hcRecordId and same minute/SYS/DIA -> 0 added
        val dupByMinute = BloodPressureReading(1_700_000_015L, 118, 76, "Sitting", "manual", null)
        val (second, added2) = BloodPressureStore.merge(first, listOf(r1, dupByMinute))
        assertEquals(0, added2)
        assertEquals(2, second.size)
    }

    @Test
    fun `serializes and deserializes round-trip`() {
        val list = listOf(
            BloodPressureReading(1_700_003_600L, 122, 78, "Sitting", "jp.co.omron.connect", "hc-2"),
            BloodPressureReading(1_700_000_000L, 114, 72, null, "manual", null),
        )
        val raw = BloodPressureStore.serialize(list)
        val decoded = BloodPressureStore.deserialize(raw)
        assertEquals(list, decoded)
    }
}
