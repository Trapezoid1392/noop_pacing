package com.noop.analytics

/**
 * Blood pressure classification aligned with the ACC/AHA 2017 guidelines (OMRON Evolv BP7000
 * manual p. 11) plus ME/CFS & orthostatic intolerance watch flags (hypotension and narrow pulse pressure).
 */
enum class BloodPressureCategory {
    LOW,
    NORMAL,
    ELEVATED,
    STAGE_1,
    STAGE_2,
}

data class BloodPressureAssessment(
    val category: BloodPressureCategory,
    val pulsePressureMmHg: Int,
    /** Narrow pulse pressure (< 25 mmHg) is a common indicator of orthostatic stress in ME/CFS & POTS. */
    val narrowPulsePressure: Boolean,
)

object BloodPressureClassifier {
    const val LOW_SYSTOLIC_THRESHOLD = 90
    const val LOW_DIASTOLIC_THRESHOLD = 60
    const val NARROW_PULSE_PRESSURE_THRESHOLD = 25

    fun assess(systolicMmHg: Int, diastolicMmHg: Int): BloodPressureAssessment {
        val category = when {
            systolicMmHg >= 140 || diastolicMmHg >= 90 -> BloodPressureCategory.STAGE_2
            systolicMmHg >= 130 || diastolicMmHg >= 80 -> BloodPressureCategory.STAGE_1
            systolicMmHg >= 120 && diastolicMmHg < 80 -> BloodPressureCategory.ELEVATED
            systolicMmHg < LOW_SYSTOLIC_THRESHOLD || diastolicMmHg < LOW_DIASTOLIC_THRESHOLD -> BloodPressureCategory.LOW
            else -> BloodPressureCategory.NORMAL
        }
        val pp = (systolicMmHg - diastolicMmHg).coerceAtLeast(0)
        return BloodPressureAssessment(
            category = category,
            pulsePressureMmHg = pp,
            narrowPulsePressure = pp in 1 until NARROW_PULSE_PRESSURE_THRESHOLD,
        )
    }

    /** Friendly source display name derived from a Health Connect `dataOrigin.packageName`. */
    fun friendlySourceName(sourcePackage: String?): String? {
        val pkg = sourcePackage?.trim()?.lowercase() ?: return null
        if (pkg.isEmpty()) return null
        return when {
            "omron" in pkg -> "OMRON connect"
            pkg == "manual" -> "Manual"
            "samsung" in pkg -> "Samsung Health"
            "withings" in pkg -> "Withings"
            "garmin" in pkg -> "Garmin Connect"
            "fitbit" in pkg -> "Fitbit"
            "google" in pkg -> "Google Fit"
            else -> sourcePackage.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
