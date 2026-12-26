package com.tonio.libre2clock

import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.util.buildSensorErrorSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun autoAdjustUsesStoredCapillaryReadings() {
        val measurement = GlucoseMeasurement(
            factoryTimestamp = "",
            timestamp = "2024-01-01T13:00:00",
            type = 0,
            valueInMgPerDl = 90,
            trendArrow = 3,
            measurementColor = null,
            value = 90
        )
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 100, sensorValue = 90, timestamp = "2024-01-01T12:00:00"),
            CapillaryMeasurement(value = 110, sensorValue = 90, timestamp = "2024-01-01T13:00:00")
        )

        val calibrated = GlucoseProcessor.process(
            measurement = measurement,
            manualOffset = 0,
            userRanges = emptyList(),
            autoAdjustEnabled = true,
            capillaryReadings = capillaryReadings
        )

        assertEquals(110, calibrated.calibratedValue)
    }

    @Test
    fun calibratedValueAppliesFixedAndPercentageOffsets() {
        val calibrated = GlucoseProcessor.getCalibratedValue(
            rawValue = 100,
            manualOffset = 0,
            userRanges = listOf(
                GlucoseOffsetRange(min = 80, max = 130, offset = 10, percentage = 5)
            ),
            autoAdjustEnabled = false
        )

        assertEquals(115, calibrated)
    }

    @Test
    fun calibratedValueSupportsNegativeFixedAndPercentageOffsets() {
        val calibrated = GlucoseProcessor.getCalibratedValue(
            rawValue = 100,
            manualOffset = 0,
            userRanges = listOf(
                GlucoseOffsetRange(min = 80, max = 130, offset = -8, percentage = -12)
            ),
            autoAdjustEnabled = false
        )

        assertEquals(80, calibrated)
    }

    @Test
    fun sensorErrorSummaryAveragesPerSensor() {
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 120, timestamp = "2024-01-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-001"),
            CapillaryMeasurement(value = 130, timestamp = "2024-01-01T11:00", sensorValue = 100, sensorSerialNumber = "SN-001"),
            CapillaryMeasurement(value = 150, timestamp = "2024-01-01T12:00", sensorValue = 120, sensorSerialNumber = "SN-002")
        )

        val summary = buildSensorErrorSummary(emptyList(), capillaryReadings)

        assertEquals(2, summary.size)
        val first = summary.first { it.serialNumber == "SN-001" }
        assertEquals(2, first.samples)
        assertEquals(25.0, first.avgAbsoluteDeviationPct, 0.1)
        assertEquals(25.0, first.avgSignedDeviationPct, 0.1)
    }

    @Test
    fun rangeEstimateForSpecificRangeIsCorrect() {
        val range = GlucoseOffsetRange(min = 80, max = 130)
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-001"),
            CapillaryMeasurement(value = 120, timestamp = "2024-01-01T11:00", sensorValue = 100, sensorSerialNumber = "SN-002")
        )

        val estimate = GlucoseProcessor.estimateOffsetsForRange(range, capillaryReadings)
        assertEquals(2, estimate?.sampleCount)
        assertEquals(false, estimate?.isSensorSpecific)
    }

    @Test
    fun rangeEstimatePrioritizesActiveSensorWhenAvailable() {
        val range = GlucoseOffsetRange(min = 80, max = 130)
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-001"), // +10%
            CapillaryMeasurement(value = 130, timestamp = "2024-01-01T11:00", sensorValue = 100, sensorSerialNumber = "SN-002")  // +30%
        )

        val estimateActive = GlucoseProcessor.estimateOffsetsForRange(range, capillaryReadings, activeSensorSn = "SN-002")
        assertEquals(1, estimateActive?.sampleCount)
        assertEquals(true, estimateActive?.isSensorSpecific)
        // Con umbral de 5 muestras y 1 muestra obtenida (20% SN-002 [+30%] + 80% promedio histórico [+20%]): 0.20*30 + 0.80*20 = 22.0%
        assertEquals(22.0, estimateActive?.percentage ?: 0.0, 0.1)
    }

    @Test
    fun rangeEstimateFallsBackToRangeAverageWhenActiveSensorHasNoData() {
        val range = GlucoseOffsetRange(min = 80, max = 130)
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-001"), // +10%
            CapillaryMeasurement(value = 130, timestamp = "2024-01-01T11:00", sensorValue = 100, sensorSerialNumber = "SN-002")  // +30%
        )

        val estimateFallback = GlucoseProcessor.estimateOffsetsForRange(range, capillaryReadings, activeSensorSn = "SN-003")
        assertEquals(2, estimateFallback?.sampleCount)
        assertEquals(false, estimateFallback?.isSensorSpecific)
        assertEquals(20.0, estimateFallback?.percentage ?: 0.0, 0.1)
    }

    @Test
    fun smartCalibrationPreventsDoubleCountingAndOutlierDistortion() {
        val range = GlucoseOffsetRange(min = 70, max = 180)
        val capillaryReadings = listOf(
            CapillaryMeasurement(value = 160, timestamp = "2024-01-01T12:00:00", sensorValue = 138, sensorSerialNumber = "SN-NEW"),
            CapillaryMeasurement(value = 120, timestamp = "2024-01-01T10:00:00", sensorValue = 100, sensorSerialNumber = "SN-OLD")
        )

        val measurement = GlucoseMeasurement(
            factoryTimestamp = "",
            timestamp = "2024-01-01T12:05:00",
            type = 0,
            valueInMgPerDl = 138,
            trendArrow = 3,
            value = 138
        )

        val calibrated = GlucoseProcessor.process(
            measurement = measurement,
            manualOffset = 0,
            userRanges = listOf(range),
            autoAdjustEnabled = true,
            autoRangeOffsetMode = com.tonio.libre2clock.data.model.AutoRangeOffsetMode.BY_RANGE,
            capillaryReadings = capillaryReadings,
            activeSensorSn = "SN-NEW"
        )

        // Verifica ajuste proporcional porcentual de precisión continua (~162 mg/dL)
        assertEquals(162, calibrated.calibratedValue)
    }

    @Test
    fun whenActiveSensorReachesMinSamplesThresholdItUses100PercentActiveSensorData() {
        val range = GlucoseOffsetRange(min = 70, max = 180)
        val capillaryReadings = listOf(
            // 5 pruebas para el sensor activo SN-NEW (desviación +10%)
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-NEW"),
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T11:00", sensorValue = 100, sensorSerialNumber = "SN-NEW"),
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T12:00", sensorValue = 100, sensorSerialNumber = "SN-NEW"),
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T13:00", sensorValue = 100, sensorSerialNumber = "SN-NEW"),
            CapillaryMeasurement(value = 110, timestamp = "2024-01-01T14:00", sensorValue = 100, sensorSerialNumber = "SN-NEW"),
            // Histórico viejo con desviación muy diferente (+50%)
            CapillaryMeasurement(value = 150, timestamp = "2023-12-01T10:00", sensorValue = 100, sensorSerialNumber = "SN-OLD")
        )

        // Al alcanzar las 5 muestras necesarias, debe usar 100% los datos del sensor activo (+10.0%) e ignorar totalmente el histórico
        val estimate = GlucoseProcessor.estimateOffsetsForRange(
            range = range,
            capillaryReadings = capillaryReadings,
            activeSensorSn = "SN-NEW",
            minSensorSamples = 5
        )

        assertEquals(5, estimate?.sampleCount)
        assertEquals(true, estimate?.isSensorSpecific)
        assertEquals(10.0, estimate?.percentage ?: 0.0, 0.01)
    }

    @Test
    fun predictiveHypoRiskDetectsImpendingLow() {
        // Escala Abbott LibreLinkUp: 1 = ↓ (-2.5 mg/dL/min)
        // 90 -> 77.5 (5m) -> 65.0 (10m) < 70
        val risk = InsulinProcessor.calculatePredictiveHypoRisk(
            currentGlucose = 90,
            trendArrow = 1,
            doses = emptyList(),
            isf = 45.0,
            hypoThreshold = 70
        )

        assertEquals(true, risk.isRisk)
        assertEquals(10, risk.minutesUntilHypo)
        assertEquals(65, risk.projectedValue)
    }

    @Test
    fun insulinDoseCopyPreservesIdWhenEditing() {
        val original = com.tonio.libre2clock.data.model.InsulinDose(
            units = 4.0,
            timestamp = "2024-01-01 12:00",
            type = com.tonio.libre2clock.data.model.InsulinType.RAPID
        )

        val edited = original.copy(
            units = 6.0,
            timestamp = "2024-01-01 12:05",
            updatedAtMs = System.currentTimeMillis()
        )

        assertEquals(original.id, edited.id)
        assertEquals(6.0, edited.units, 0.01)
        assertEquals("2024-01-01 12:05", edited.timestamp)
    }

    @Test
    fun deletedInsulinDosesAreExcludedFromIOBAndTDI() {
        val now = java.time.Instant.now()
        val nowStr = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneId.systemDefault())
            .format(now)

        val activeDose = com.tonio.libre2clock.data.model.InsulinDose(
            units = 3.5,
            timestamp = nowStr,
            type = com.tonio.libre2clock.data.model.InsulinType.RAPID,
            isDeleted = false
        )
        val deletedDose = com.tonio.libre2clock.data.model.InsulinDose(
            units = 10.0,
            timestamp = nowStr,
            type = com.tonio.libre2clock.data.model.InsulinType.RAPID,
            isDeleted = true
        )

        val list = listOf(activeDose, deletedDose)
        val totalIob = InsulinProcessor.calculateTotalIOB(list, now)
        assertEquals(3.5, totalIob, 0.01)

        val dailyTotal = InsulinProcessor.calculateDailyTotal(list, java.time.LocalDate.now())
        assertEquals(3.5, dailyTotal, 0.01)

        val avgDaily = InsulinProcessor.calculateAverageDaily(list, 30)
        assertEquals(3.5, avgDaily, 0.01)
    }

    @Test
    fun formatPredictedDualValueDoesNotReturnDashesForLowOrZeroValues() {
        // Normal value
        assertEquals("80(75)", GlucoseProcessor.formatPredictedDualValue(80, 75))
        // Equal values
        assertEquals("80", GlucoseProcessor.formatPredictedDualValue(80, 80))
        // Zero or negative values (high IOB drop) - should coerce to 0 instead of returning "---"
        assertEquals("0", GlucoseProcessor.formatPredictedDualValue(0, 0))
        assertEquals("0", GlucoseProcessor.formatPredictedDualValue(-20, -15))
    }

    @Test
    fun calculateAverageDailySupportsCustomDays() {
        val now = java.time.Instant.now()
        val nowStr = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneId.systemDefault())
            .format(now)

        val dose = com.tonio.libre2clock.data.model.InsulinDose(
            units = 20.0,
            timestamp = nowStr,
            type = com.tonio.libre2clock.data.model.InsulinType.RAPID
        )

        val list = listOf(dose)
        assertEquals(20.0, InsulinProcessor.calculateAverageDaily(list, 1), 0.01)
        assertEquals(20.0, InsulinProcessor.calculateAverageDaily(list, 7), 0.01)
        assertEquals(20.0, InsulinProcessor.calculateAverageDaily(list, 14), 0.01)
    }
}
