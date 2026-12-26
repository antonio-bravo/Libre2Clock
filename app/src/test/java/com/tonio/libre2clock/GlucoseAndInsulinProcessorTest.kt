package com.tonio.libre2clock

import com.tonio.libre2clock.data.api.DexcomService
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.InsulinType
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.data.sync.GlucoseBinaryCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GlucoseAndInsulinProcessorTest {

    @Test
    fun dexcomTrendMapsToConsistentDisplayArrows() {
        assertEquals("↑", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("DoubleUp")))
        assertEquals("↑", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("SingleUp")))
        assertEquals("↗", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("FortyFiveUp")))
        assertEquals("→", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("Flat")))
        assertEquals("↘", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("FortyFiveDown")))
        assertEquals("↓", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("SingleDown")))
        assertEquals("↓", GlucoseProcessor.getTrendArrowSymbol(DexcomService.mapTrendToTrendArrow("DoubleDown")))
    }

    @Test
    fun glucoseProcessorAppliesManualAndRangeOffsets() {
        val measurement = GlucoseMeasurement(
            factoryTimestamp = "2025-01-01T12:00:00Z",
            timestamp = "2025-01-01T12:00:00Z",
            value = 150
        )
        val ranges = listOf(
            GlucoseOffsetRange(min = 0, max = 70, offset = 5, percentage = 0),
            GlucoseOffsetRange(min = 70, max = 180, offset = -10, percentage = 10),
            GlucoseOffsetRange(min = 180, max = null, offset = 0, percentage = 0)
        )

        val processed = GlucoseProcessor.process(
            measurement = measurement,
            manualOffset = 5,
            userRanges = ranges
        )

        // 150 + (-10 range offset) + (150 * 10% = 15) + 5 manual = 160
        assertEquals(160, processed.calibratedValue)
        assertEquals("150(160)", GlucoseProcessor.formatDualValue(processed.value, processed.calibratedValue))
    }

    @Test
    fun insulinProcessorRapidIobHandlesShortDurationWithoutNaN() {
        val doseTime = Instant.parse("2025-01-01T10:00:00Z")
        val dose = InsulinDose(
            units = 5.0,
            timestamp = doseTime.toString(),
            type = InsulinType.RAPID,
            durationMinutes = 185
        )

        val iobAtStart = InsulinProcessor.calculateIOB(dose, doseTime)
        val iobAt185 = InsulinProcessor.calculateIOB(dose, doseTime.plusSeconds(185 * 60L))
        val iobAt184 = InsulinProcessor.calculateIOB(
            dose.copy(durationMinutes = 184),
            doseTime.plusSeconds(184 * 60L)
        )

        assertEquals(5.0, iobAtStart, 0.001)
        assertEquals(0.0, iobAt185, 0.001)
        assertEquals(0.0, iobAt184, 0.001)
        assertFalse(iobAt184.isNaN())
        assertTrue(InsulinProcessor.calculateIOB(dose, doseTime.plusSeconds(60 * 60L)) > 0.0)
    }

    @Test
    fun insulinProcessorIgnoresDeletedDosesInTotalIob() {
        val now = Instant.parse("2025-01-01T12:00:00Z")
        val doses = listOf(
            InsulinDose(units = 4.0, timestamp = now.minusSeconds(30 * 60L).toString(), type = InsulinType.RAPID, durationMinutes = 240, isDeleted = false),
            InsulinDose(units = 10.0, timestamp = now.minusSeconds(30 * 60L).toString(), type = InsulinType.RAPID, durationMinutes = 240, isDeleted = true)
        )

        val totalIob = InsulinProcessor.calculateTotalIOB(doses, now)
        assertTrue(totalIob in 3.0..4.0)
    }

    @Test
    fun resolveBolusParamsAppliesDaytimeAndOvernightProfiles() {
        val profiles = listOf(
            BolusTimeProfile(
                name = "Mañana",
                startTime = "06:00",
                endTime = "12:00",
                isEnabled = true,
                icRatioOverride = 8.0,
                isfOverride = 35.0,
                targetGlucoseOverride = 95
            ),
            BolusTimeProfile(
                name = "Noche",
                startTime = "22:00",
                endTime = "06:00",
                isEnabled = true,
                icRatioOverride = null,
                isfOverride = 60.0,
                targetGlucoseOverride = 120
            ),
            BolusTimeProfile(
                name = "Desactivada",
                startTime = "12:00",
                endTime = "18:00",
                isEnabled = false,
                icRatioOverride = 5.0
            )
        )

        val morning = InsulinProcessor.resolveBolusParams(
            time = java.time.LocalTime.of(8, 30),
            tdi = 45.0,
            icConstant = 450,
            isfConstant = 1800,
            manualIsf = null,
            defaultTargetGlucose = 100,
            profiles = profiles
        )
        assertEquals(8.0, morning.icRatio, 0.001)
        assertEquals(35.0, morning.isf, 0.001)
        assertEquals(95, morning.targetGlucose)
        assertEquals("Mañana", morning.activeProfileName)

        // Overnight wrap-around at 01:00
        val night = InsulinProcessor.resolveBolusParams(
            time = java.time.LocalTime.of(1, 0),
            tdi = 45.0,
            icConstant = 450,
            isfConstant = 1800,
            manualIsf = null,
            defaultTargetGlucose = 100,
            profiles = profiles
        )
        assertEquals(10.0, night.icRatio, 0.001) // Falls back to 450 / 45 = 10.0
        assertEquals(60.0, night.isf, 0.001)
        assertEquals(120, night.targetGlucose)
        assertEquals("Noche", night.activeProfileName)

        // Disabled profile falls back to global rules
        val afternoon = InsulinProcessor.resolveBolusParams(
            time = java.time.LocalTime.of(14, 0),
            tdi = 45.0,
            icConstant = 450,
            isfConstant = 1800,
            manualIsf = null,
            defaultTargetGlucose = 100,
            profiles = profiles
        )
        assertEquals(10.0, afternoon.icRatio, 0.001)
        assertEquals(40.0, afternoon.isf, 0.001)
        assertEquals(100, afternoon.targetGlucose)
        assertEquals(null, afternoon.activeProfileName)
    }

    @Test
    fun suggestedBolusUsesIcRatioOverrideWhenProvided() {
        val breakdown = InsulinProcessor.getSuggestedBolusDetailed(
            carbs = 40.0,
            currentGlucose = 170,
            targetGlucose = 100,
            tdi = 45.0,
            icConstant = 450, // Would be 10.0 g/U -> 4.0 U
            isf = 35.0,
            isBasalExpiringSoon = false,
            icRatioOverride = 8.0 // 40 / 8 = 5.0 U + (170 - 100)/35 = 2.0 U => 7.0 U
        )
        assertEquals(5.0, breakdown.carbDose, 0.001)
        assertEquals(2.0, breakdown.correctionDose, 0.001)
        assertEquals(7.0, breakdown.total, 0.001)
    }

    @Test
    fun byRangeHistoricalCalibrationUsesPerSensorOffsetsAndFallsBackToGlobalAverage() {
        val ranges = listOf(GlucoseOffsetRange(min = 70, max = 180, offset = 5, percentage = 0))
        val sensorLogs = listOf(
            SensorLog(serialNumber = "SN_OLD", startDate = "2026-11-01T00:00:00Z", endDate = "2026-11-15T00:00:00Z"),
            SensorLog(serialNumber = "SN_NEW", startDate = "2026-11-15T00:00:00Z", expiryDate = "2026-11-29T00:00:00Z"),
            SensorLog(serialNumber = "SN_EMPTY", startDate = "2026-10-15T00:00:00Z", endDate = "2026-11-01T00:00:00Z")
        )
        // 5 capillary readings for SN_OLD (+20%: 100 -> 120) and 5 for SN_NEW (-10%: 100 -> 90).
        // Global average across all 10 readings = (+20% + -10%) / 2 = +5%.
        val capillaries = (1..5).map { i ->
            CapillaryMeasurement(value = 120, sensorValue = 100, timestamp = "2026-11-0${i}T12:00:00Z", sensorSerialNumber = "SN_OLD")
        } + (1..5).map { i ->
            CapillaryMeasurement(value = 90, sensorValue = 100, timestamp = "2026-11-1${i + 5}T12:00:00Z", sensorSerialNumber = "SN_NEW")
        }

        val ctx = GlucoseProcessor.buildContext(
            autoRangeOffsetMode = AutoRangeOffsetMode.BY_RANGE,
            userRanges = ranges,
            capillaryReadings = capillaries,
            sensorLogs = sensorLogs,
            activeSensorSn = "SN_NEW"
        )

        val oldReading = GlucoseProcessor.process(
            measurement = GlucoseMeasurement(value = 100, timestamp = "2026-11-10T10:00:00Z", factoryTimestamp = "2026-11-10T10:00:00Z"),
            userRanges = ranges,
            autoRangeOffsetMode = AutoRangeOffsetMode.BY_RANGE,
            capillaryReadings = capillaries,
            context = ctx,
            activeSensorSn = "SN_NEW"
        )
        val newReading = GlucoseProcessor.process(
            measurement = GlucoseMeasurement(value = 100, timestamp = "2026-11-20T10:00:00Z", factoryTimestamp = "2026-11-20T10:00:00Z"),
            userRanges = ranges,
            autoRangeOffsetMode = AutoRangeOffsetMode.BY_RANGE,
            capillaryReadings = capillaries,
            context = ctx,
            activeSensorSn = "SN_NEW"
        )
        val emptySensorReading = GlucoseProcessor.process(
            measurement = GlucoseMeasurement(value = 100, timestamp = "2026-10-20T10:00:00Z", factoryTimestamp = "2026-10-20T10:00:00Z"),
            userRanges = ranges,
            autoRangeOffsetMode = AutoRangeOffsetMode.BY_RANGE,
            capillaryReadings = capillaries,
            context = ctx,
            activeSensorSn = "SN_NEW"
        )

        assertEquals(120, oldReading.calibratedValue)
        assertEquals(90, newReading.calibratedValue)
        assertEquals(105, emptySensorReading.calibratedValue)

        // When smart range calibration is OFF, user-defined range offset (+5) applies uniformly to all sensors
        val offReading = GlucoseProcessor.process(
            measurement = GlucoseMeasurement(value = 100, timestamp = "2026-11-10T10:00:00Z", factoryTimestamp = "2026-11-10T10:00:00Z"),
            userRanges = ranges,
            autoRangeOffsetMode = AutoRangeOffsetMode.OFF,
            capillaryReadings = capillaries,
            context = ctx,
            activeSensorSn = "SN_NEW"
        )
        assertEquals(105, offReading.calibratedValue)
    }

    @Test
    fun binaryCodecRoundTripsReadingsCompactly() {
        val baseSec = 1797600000L
        val readings = (0 until 120).map { i ->
            GlucoseMeasurement(
                value = 100 + (i % 15) - 7,
                valueInMgPerDl = 100 + (i % 15) - 7,
                trendArrow = (i % 5) + 1,
                epochSeconds = baseSec + i * 60L
            )
        }
        val encoded = GlucoseBinaryCodec.encode(readings)
        assertTrue("Expected compressed payload < 500 bytes, got ${encoded.size}", encoded.size < 500)

        val decoded = GlucoseBinaryCodec.decode(encoded)
        assertEquals(readings.size, decoded.size)
        for (i in readings.indices) {
            assertEquals(readings[i].epochSeconds, decoded[i].epochSeconds)
            assertEquals(readings[i].value, decoded[i].value)
            assertEquals(readings[i].trendArrow, decoded[i].trendArrow)
        }
    }

    @Test
    fun phase2ClinicalSafetyMath() {
        val now = Instant.parse("2026-12-26T12:00:00Z")

        // 1. Trend scale follows Abbott 1-5 (1 = falling fast, 5 = rising fast)
        assertEquals(-2.5, InsulinProcessor.getTrendRateOfChangePerMin(1), 0.001)
        assertEquals(-1.5, InsulinProcessor.getTrendRateOfChangePerMin(2), 0.001)
        assertEquals(0.0, InsulinProcessor.getTrendRateOfChangePerMin(3), 0.001)
        assertEquals(1.5, InsulinProcessor.getTrendRateOfChangePerMin(4), 0.001)
        assertEquals(2.5, InsulinProcessor.getTrendRateOfChangePerMin(5), 0.001)

        // 2. Predictive hypo risk ignores basal (SLOW) and deleted doses
        val slowAndDeleted = listOf(
            InsulinDose(units = 20.0, timestamp = now.minusSeconds(60 * 60).toString(), type = InsulinType.SLOW, durationMinutes = 1440),
            InsulinDose(units = 15.0, timestamp = now.minusSeconds(30 * 60).toString(), type = InsulinType.RAPID, durationMinutes = 240, isDeleted = true)
        )
        assertTrue(InsulinProcessor.predictGlucosePath(100, slowAndDeleted, 45.0).isEmpty())
        assertFalse(InsulinProcessor.calculatePredictiveHypoRisk(100, 3, slowAndDeleted, 45.0, 70).isRisk)

        // 3. Deleted slow dose does not trigger basal expiry warning; 0 remaining mins is expired
        val deletedSlow = listOf(
            InsulinDose(units = 20.0, timestamp = now.minusSeconds(23 * 3600).toString(), type = InsulinType.SLOW, durationMinutes = 1440, isDeleted = true)
        )
        assertFalse(InsulinProcessor.isBasalExpiringSoon(deletedSlow, now))
        val expiredNow = listOf(
            InsulinDose(units = 20.0, timestamp = now.minusSeconds(24 * 3600).toString(), type = InsulinType.SLOW, durationMinutes = 1440)
        )
        assertFalse(InsulinProcessor.isBasalExpiringSoon(expiredNow, now))
        val expiringSoon = listOf(
            InsulinDose(units = 20.0, timestamp = now.minusSeconds(23 * 3600).toString(), type = InsulinType.SLOW, durationMinutes = 1440)
        )
        assertTrue(InsulinProcessor.isBasalExpiringSoon(expiringSoon, now))

        // 4. Zero TDI without manual ISF returns 0.0 and marks bolus invalid
        assertEquals(0.0, InsulinProcessor.calculateISF(0.0, 1800, null), 0.001)
        val noTdiBolus = InsulinProcessor.getSuggestedBolusDetailed(
            carbs = 40.0, currentGlucose = 150, targetGlucose = 80, tdi = 0.0,
            icConstant = 450, isf = 0.0, isBasalExpiringSoon = false
        )
        assertFalse(noTdiBolus.hasValidParams)
        assertEquals(0.0, noTdiBolus.total, 0.001)

        // 5. Negative correction is subtracted from meal bolus (never below 0)
        // TDI=45 -> IC=10, ISF=40. Carbs=50 -> 5.0 U. Glucose=60 vs target=80 -> -0.5 U => 4.5 U
        val negCorr = InsulinProcessor.getSuggestedBolusDetailed(
            carbs = 50.0, currentGlucose = 60, targetGlucose = 80, tdi = 45.0,
            icConstant = 450, isf = 40.0, isBasalExpiringSoon = false
        )
        assertTrue(negCorr.hasValidParams)
        assertEquals(5.0, negCorr.carbDose, 0.001)
        assertEquals(-0.5, negCorr.correctionDose, 0.001)
        assertEquals(4.5, negCorr.total, 0.001)

        // 6. All 4 rapid IOB phases scale proportionally with duration (300m at 75m == 240m at 60m)
        val d240 = InsulinDose(units = 10.0, timestamp = now.toString(), type = InsulinType.RAPID, durationMinutes = 240)
        val d300 = InsulinDose(units = 10.0, timestamp = now.toString(), type = InsulinType.RAPID, durationMinutes = 300)
        assertEquals(
            InsulinProcessor.calculateIOB(d240, now.plusSeconds(60 * 60)),
            InsulinProcessor.calculateIOB(d300, now.plusSeconds(75 * 60)),
            0.001
        )

        // 7. Calibration floor at 40 mg/dL for positive raw readings
        assertEquals(40, GlucoseProcessor.getCalibratedValue(rawValue = 50, manualOffset = -30))

        // 8. Auto-adjustment ignores capillary readings missing both delta and sensorValue
        val m = GlucoseMeasurement(value = 100, timestamp = now.toString(), factoryTimestamp = now.toString())
        val capMissingRef = listOf(CapillaryMeasurement(value = 160, timestamp = now.toString(), sensorValue = null, delta = null))
        assertEquals(100, GlucoseProcessor.process(m, autoAdjustEnabled = true, capillaryReadings = capMissingRef).calibratedValue)

        // 9. Stale reading detection (> 15 min)
        val staleM = GlucoseMeasurement(value = 120, timestamp = now.minusSeconds(16 * 60).toString(), factoryTimestamp = now.minusSeconds(16 * 60).toString())
        val freshM = GlucoseMeasurement(value = 120, timestamp = now.minusSeconds(10 * 60).toString(), factoryTimestamp = now.minusSeconds(10 * 60).toString())
        assertTrue(GlucoseProcessor.isMeasurementStale(staleM, 15, now.toEpochMilli()))
        assertFalse(GlucoseProcessor.isMeasurementStale(freshM, 15, now.toEpochMilli()))
    }
}
