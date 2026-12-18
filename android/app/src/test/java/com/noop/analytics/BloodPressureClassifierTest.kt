package com.noop.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodPressureClassifierTest {

    @Test
    fun `classifies ACC AHA 2017 categories accurately`() {
        assertEquals(BloodPressureCategory.NORMAL, BloodPressureClassifier.assess(119, 79).category)
        assertEquals(BloodPressureCategory.ELEVATED, BloodPressureClassifier.assess(120, 79).category)
        assertEquals(BloodPressureCategory.ELEVATED, BloodPressureClassifier.assess(129, 79).category)
        assertEquals(BloodPressureCategory.STAGE_1, BloodPressureClassifier.assess(130, 79).category)
        assertEquals(BloodPressureCategory.STAGE_1, BloodPressureClassifier.assess(118, 80).category)
        assertEquals(BloodPressureCategory.STAGE_2, BloodPressureClassifier.assess(140, 82).category)
        assertEquals(BloodPressureCategory.STAGE_2, BloodPressureClassifier.assess(122, 90).category)
    }

    @Test
    fun `flags ME CFS low blood pressure and narrow pulse pressure`() {
        val lowSys = BloodPressureClassifier.assess(88, 62)
        assertEquals(BloodPressureCategory.LOW, lowSys.category)
        assertEquals(26, lowSys.pulsePressureMmHg)
        assertFalse(lowSys.narrowPulsePressure)

        val narrowPp = BloodPressureClassifier.assess(96, 74)
        assertEquals(BloodPressureCategory.NORMAL, narrowPp.category)
        assertEquals(22, narrowPp.pulsePressureMmHg)
        assertTrue(narrowPp.narrowPulsePressure)

        val lowDia = BloodPressureClassifier.assess(102, 56)
        assertEquals(BloodPressureCategory.LOW, lowDia.category)
    }

    @Test
    fun `maps OMRON connect package name cleanly`() {
        assertEquals("OMRON connect", BloodPressureClassifier.friendlySourceName("jp.co.omron.healthcare.omron_connect"))
        assertEquals("Manual", BloodPressureClassifier.friendlySourceName("manual"))
    }
}
