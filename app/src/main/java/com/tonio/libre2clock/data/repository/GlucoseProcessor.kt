package com.tonio.libre2clock.data.repository

import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.util.TimestampParser
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Utility to process glucose data based on specific adjustment logic.
 * Optimized for zero-allocation statistics and O(log N) lookups.
 */
object GlucoseProcessor {

    fun process(
        measurement: GlucoseMeasurement,
        manualOffset: Int = 0,
        userRanges: List<GlucoseOffsetRange> = emptyList(),
        autoAdjustEnabled: Boolean = false,
        autoRangeOffsetMode: AutoRangeOffsetMode = AutoRangeOffsetMode.OFF,
        capillaryReadings: List<CapillaryMeasurement> = emptyList(),
        context: CalculationContext? = null,
        activeSensorSn: String? = null
    ): GlucoseMeasurement {
        val measurementInstant = TimestampParser.parseMeasurementInstant(measurement)

        val calibratedValue = getCalibratedValue(
            rawValue = measurement.value,
            manualOffset = manualOffset,
            userRanges = userRanges,
            autoAdjustEnabled = autoAdjustEnabled,
            autoRangeOffsetMode = autoRangeOffsetMode,
            capillaryReadings = capillaryReadings,
            measurementInstant = measurementInstant,
            context = context,
            activeSensorSn = activeSensorSn
        )

        // Si el valor no cambia, evitamos crear una nueva instancia (ahorro de memoria)
        return if (calibratedValue == measurement.calibratedValue) {
            measurement
        } else {
            measurement.copy(calibratedValue = calibratedValue)
        }
    }

    data class ParsedSensorWindow(
        val serialNumber: String,
        val startMs: Long,
        val endMs: Long
    )

    data class CalculationContext(
        val globalEstimate: RangeOffsetEstimate?,
        val rangeEstimates: Map<GlucoseOffsetRange, RangeOffsetEstimate>,
        val capillariesByTimestamp: List<Pair<Instant, CapillaryMeasurement>>,
        val sensorLogs: List<SensorLog> = emptyList(),
        val parsedSensors: List<ParsedSensorWindow> = emptyList(),
        val sensorRangeEstimates: Map<String, Map<GlucoseOffsetRange, RangeOffsetEstimate>> = emptyMap(),
        val fallbackRangeEstimates: Map<GlucoseOffsetRange, RangeOffsetEstimate> = emptyMap()
    )

    fun buildContext(
        autoRangeOffsetMode: AutoRangeOffsetMode,
        userRanges: List<GlucoseOffsetRange>,
        capillaryReadings: List<CapillaryMeasurement>,
        sensorLogs: List<SensorLog> = emptyList(),
        activeSensorSn: String? = null
    ): CalculationContext {
        val activeRanges = if (userRanges.isEmpty()) {
            listOf(
                GlucoseOffsetRange(min = 0, max = 70),
                GlucoseOffsetRange(min = 70, max = 180),
                GlucoseOffsetRange(min = 180, max = null)
            )
        } else userRanges

        val globalEstimate = if (autoRangeOffsetMode == AutoRangeOffsetMode.GLOBAL) {
            estimateGlobalOffsets(capillaryReadings)
        } else null

        val parsedSensors = sensorLogs.mapNotNull { log ->
            if (log.isDeleted || log.serialNumber.isBlank()) return@mapNotNull null
            val startMs = TimestampParser.parseFlexibleInstant(log.startDate)?.toEpochMilli() ?: return@mapNotNull null
            val endMs = (log.endDate?.let { TimestampParser.parseFlexibleInstant(it) }
                ?: TimestampParser.parseFlexibleInstant(log.expiryDate))?.toEpochMilli()
                ?: Long.MAX_VALUE
            ParsedSensorWindow(log.serialNumber, startMs, endMs)
        }

        val rangeEstimates = if (autoRangeOffsetMode == AutoRangeOffsetMode.BY_RANGE) {
            activeRanges.mapNotNull { range ->
                estimateOffsetsForRange(range, capillaryReadings, activeSensorSn)?.let { range to it }
            }.toMap()
        } else emptyMap()

        val sensorRangeEstimates = if (autoRangeOffsetMode == AutoRangeOffsetMode.BY_RANGE) {
            val allSensorSns = buildSet {
                if (!activeSensorSn.isNullOrBlank()) add(activeSensorSn)
                parsedSensors.forEach { add(it.serialNumber) }
                capillaryReadings.forEach { cap ->
                    cap.sensorSerialNumber?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            allSensorSns.associateWith { sn ->
                activeRanges.mapNotNull { range ->
                    estimateOffsetsForRange(range, capillaryReadings, sn)?.let { range to it }
                }.toMap()
            }
        } else emptyMap()

        val fallbackRangeEstimates = if (autoRangeOffsetMode == AutoRangeOffsetMode.BY_RANGE) {
            activeRanges.mapNotNull { range ->
                estimateOffsetsForRange(range, capillaryReadings, null)?.let { range to it }
            }.toMap()
        } else emptyMap()

        // Optimización: Evitar mapNotNull intermedio si es posible, pero este es legible y eficiente
        val capsByTime = capillaryReadings
            .mapNotNull { r -> TimestampParser.parseFlexibleInstant(r.timestamp)?.let { it to r } }
            .sortedByDescending { it.first }

        return CalculationContext(
            globalEstimate = globalEstimate,
            rangeEstimates = rangeEstimates,
            capillariesByTimestamp = capsByTime,
            sensorLogs = sensorLogs,
            parsedSensors = parsedSensors,
            sensorRangeEstimates = sensorRangeEstimates,
            fallbackRangeEstimates = fallbackRangeEstimates
        )
    }

    fun getCalibratedValue(
        rawValue: Int,
        manualOffset: Int = 0,
        userRanges: List<GlucoseOffsetRange> = emptyList(),
        autoAdjustEnabled: Boolean = false,
        autoRangeOffsetMode: AutoRangeOffsetMode = AutoRangeOffsetMode.OFF,
        capillaryReadings: List<CapillaryMeasurement> = emptyList(),
        measurementInstant: Instant? = null,
        context: CalculationContext? = null,
        activeSensorSn: String? = null
    ): Int {
        if (rawValue <= 0) return 0

        val activeRanges = if (userRanges.isEmpty()) {
            listOf(
                GlucoseOffsetRange(min = 0, max = 70),
                GlucoseOffsetRange(min = 70, max = 180),
                GlucoseOffsetRange(min = 180, max = null)
            )
        } else userRanges

        val matchingRange = activeRanges.firstOrNull { range ->
            rawValue >= range.min && (range.max == null || rawValue < range.max)
        }

        val selectedEstimate = when (autoRangeOffsetMode) {
            AutoRangeOffsetMode.OFF -> null
            AutoRangeOffsetMode.GLOBAL -> context?.globalEstimate ?: estimateGlobalOffsets(capillaryReadings)
            AutoRangeOffsetMode.BY_RANGE -> {
                if (context != null && matchingRange != null) {
                    if (measurementInstant != null && context.parsedSensors.isNotEmpty()) {
                        val historicalSn = findSensorSnInWindows(measurementInstant, context.parsedSensors)
                        if (historicalSn != null) {
                            context.sensorRangeEstimates[historicalSn]?.get(matchingRange)
                                ?: context.fallbackRangeEstimates[matchingRange]
                        } else {
                            context.fallbackRangeEstimates[matchingRange]
                        }
                    } else {
                        context.rangeEstimates[matchingRange]
                    }
                } else {
                    val resolvedSn = if (measurementInstant != null && context?.parsedSensors?.isNotEmpty() == true) {
                        findSensorSnInWindows(measurementInstant, context.parsedSensors)
                    } else activeSensorSn
                    matchingRange?.let { estimateOffsetsForRange(it, capillaryReadings, resolvedSn) }
                }
            }
        }

        val rangeFixedOffset = selectedEstimate?.offset ?: (matchingRange?.offset ?: 0)
        
        val rangePercentageOffset = if (selectedEstimate != null) {
            (rawValue * (selectedEstimate.percentage / 100.0)).roundToInt()
        } else {
            matchingRange?.let { (rawValue * (it.percentage / 100.0)).roundToInt() } ?: 0
        }

        // Si selectedEstimate está activo (modo auto-rango inteligente), este ya cubre la calibración
        // y no debemos sumar autoAdjustment otra vez para evitar duplicar el offset.
        val autoAdjustment = if (autoAdjustEnabled && selectedEstimate == null) {
            getAutoAdjustment(rawValue, measurementInstant, capillaryReadings, context = context)
        } else {
            0
        }

        return (rawValue + rangeFixedOffset + rangePercentageOffset + manualOffset + autoAdjustment).coerceAtLeast(40)
    }

    fun getAutoAdjustment(
        rawValue: Int,
        measurementInstant: Instant?,
        capillaryReadings: List<CapillaryMeasurement>,
        maxHoursDifference: Long = 6,
        context: CalculationContext? = null
    ): Int {
        if (measurementInstant == null) return 0
        
        val capsToUse = context?.capillariesByTimestamp
        if (capsToUse.isNullOrEmpty() && capillaryReadings.isEmpty()) return 0

        val targetMs = measurementInstant.toEpochMilli()
        val targetSensorSn = context?.let { findSensorSnForTimestamp(measurementInstant, it.sensorLogs) }
        val maxDiffMs = maxHoursDifference * 3_600_000L

        // OPTIMIZACIÓN CRÍTICA: Búsqueda binaria + ventana local en lugar de escaneo lineal O(N)
        if (capsToUse != null && capsToUse.isNotEmpty()) {
            var low = 0
            var high = capsToUse.size - 1
            var insertIndex = capsToUse.size

            // 1. Encontrar el punto de inserción para targetMs en la lista ordenada DESCENDENTE
            while (low <= high) {
                val mid = (low + high) ushr 1 // Unsigned shift para evitar overflow
                if (capsToUse[mid].first.toEpochMilli() >= targetMs) {
                    low = mid + 1
                } else {
                    insertIndex = mid
                    high = mid - 1
                }
            }

            // 2. Buscar el mejor candidato en una ventana pequeña alrededor del punto de inserción
            // Esto maneja el caso donde la lectura más cercana en tiempo es de un sensor diferente
            val windowStart = (insertIndex - 5).coerceAtLeast(0)
            val windowEnd = (insertIndex + 5).coerceAtMost(capsToUse.size - 1)

            var bestAdjustment = 0
            var minDiffMs = Long.MAX_VALUE

            for (i in windowStart..windowEnd) {
                val (instant, reading) = capsToUse[i]
                val currentMs = instant.toEpochMilli()
                val diffMs = abs(targetMs - currentMs)
                
                if (diffMs > maxDiffMs) continue

                val isSameSensor = targetSensorSn == null || reading.sensorSerialNumber == targetSensorSn
                if (!isSameSensor) continue

                if (diffMs < minDiffMs) {
                    val adjustment = reading.delta ?: reading.sensorValue?.let { reading.value - it } ?: continue
                    minDiffMs = diffMs
                    bestAdjustment = adjustment
                }
            }
            return if (minDiffMs <= maxDiffMs) bestAdjustment else 0
        } else {
            // Fallback lineal solo si no hay contexto pre-calculado (raro en producción)
            var bestAdjustment = 0
            var minDiffMs = Long.MAX_VALUE

            for (reading in capillaryReadings) {
                val adjustment = reading.delta ?: reading.sensorValue?.let { reading.value - it } ?: continue
                val readingInstant = TimestampParser.parseFlexibleInstant(reading.timestamp) ?: continue
                val diffMs = abs(targetMs - readingInstant.toEpochMilli())
                
                if (diffMs <= maxDiffMs && diffMs < minDiffMs) {
                    minDiffMs = diffMs
                    bestAdjustment = adjustment
                }
            }
            return if (minDiffMs <= maxDiffMs) bestAdjustment else 0
        }
    }

    private fun findSensorSnInWindows(timestamp: Instant, parsedSensors: List<ParsedSensorWindow>): String? {
        if (parsedSensors.isEmpty()) return null
        val tsMs = timestamp.toEpochMilli()
        return parsedSensors.firstOrNull { tsMs >= it.startMs && tsMs < it.endMs }?.serialNumber
    }

    private fun findSensorSnForTimestamp(timestamp: Instant, logs: List<SensorLog>): String? {
        if (logs.isEmpty()) return null
        
        // Optimización: firstOrNull es más limpio y se detiene en la primera coincidencia
        return logs.firstOrNull { log ->
            val start = TimestampParser.parseFlexibleInstant(log.startDate) ?: return@firstOrNull false
            val end = log.endDate?.let { TimestampParser.parseFlexibleInstant(it) } 
                ?: TimestampParser.parseFlexibleInstant(log.expiryDate)
                ?: Instant.MAX
            
            !timestamp.isBefore(start) && timestamp.isBefore(end)
        }?.serialNumber
    }

    data class RangeOffsetEstimate(
        val offset: Int,
        val percentage: Double,
        val sampleCount: Int,
        val isSensorSpecific: Boolean = false
    )

    fun estimateOffsetsForRange(
        range: GlucoseOffsetRange,
        capillaryReadings: List<CapillaryMeasurement>,
        activeSensorSn: String? = null,
        minSensorSamples: Int = 5
    ): RangeOffsetEstimate? {
        val fallbackEstimate = estimateOffsetsInternal(capillaryReadings) { sensor ->
            sensor >= range.min && (range.max == null || sensor < range.max)
        }

        if (!activeSensorSn.isNullOrBlank()) {
            val sensorSpecificReadings = capillaryReadings.filter { it.sensorSerialNumber == activeSensorSn }
            val sensorEstimate = estimateOffsetsInternal(sensorSpecificReadings) { sensor ->
                sensor >= range.min && (range.max == null || sensor < range.max)
            }

            if (sensorEstimate != null && sensorEstimate.sampleCount > 0) {
                val n = sensorEstimate.sampleCount
                val threshold = minSensorSamples.coerceAtLeast(1)

                // Si no hay promedio histórico o si ya alcanzamos el umbral configurado (ej. >= 5), usar 100% el sensor actual
                if (fallbackEstimate == null || n >= threshold) {
                    return sensorEstimate.copy(isSensorSpecific = true)
                }

                // Transición progresiva hasta alcanzar minSensorSamples (ej. con min=5: 1=20%, 2=40%, 3=60%, 4=80%, 5+=100%)
                val weightSensor = (n.toDouble() / threshold.toDouble()).coerceIn(0.0, 1.0)
                val weightFallback = 1.0 - weightSensor

                val blendedOffset = (sensorEstimate.offset * weightSensor + fallbackEstimate.offset * weightFallback).roundToInt()
                val blendedPct = sensorEstimate.percentage * weightSensor + fallbackEstimate.percentage * weightFallback

                return RangeOffsetEstimate(
                    offset = blendedOffset,
                    percentage = blendedPct,
                    sampleCount = n,
                    isSensorSpecific = true
                )
            }
        }

        return fallbackEstimate?.copy(isSensorSpecific = false)
    }

    fun estimateGlobalOffsets(
        capillaryReadings: List<CapillaryMeasurement>
    ): RangeOffsetEstimate? {
        return estimateOffsetsInternal(capillaryReadings) { true }
    }

    private fun estimateOffsetsInternal(
        capillaryReadings: List<CapillaryMeasurement>,
        sensorFilter: (Int) -> Boolean
    ): RangeOffsetEstimate? {
        var sumPct = 0.0
        var count = 0

        for (reading in capillaryReadings) {
            val sensor = reading.sensorValue ?: continue
            if (sensor <= 0 || !sensorFilter(sensor)) continue

            val relativeErrorPct = ((reading.value - sensor).toDouble() / sensor.toDouble()) * 100.0
            sumPct += relativeErrorPct
            count++
        }

        if (count == 0) return null

        val avgPercentage = sumPct / count

        return RangeOffsetEstimate(
            offset = 0,
            percentage = avgPercentage,
            sampleCount = count
        )
    }

    /**
     * Formats the glucose display as original(calibrated).
     * If calibrated is equal to raw or invalid, displays single value.
     */
    fun formatDualValue(rawValue: Int, calibratedValue: Int): String {
        if (rawValue <= 0) return "---"
        return if (rawValue == calibratedValue || calibratedValue <= 0) {
            "$rawValue"
        } else {
            "$rawValue($calibratedValue)"
        }
    }

    /**
     * Formats predicted or calculated glucose values.
     * Unlike formatDualValue for real sensor measurements, predicted values can be 0 or low
     * and will not return "---" when a valid base glucose is available.
     */
    fun formatPredictedDualValue(predRaw: Int, predCal: Int): String {
        val safeRaw = predRaw.coerceAtLeast(0)
        val safeCal = predCal.coerceAtLeast(0)
        return if (safeRaw == safeCal || safeCal <= 0) {
            "$safeRaw"
        } else {
            "$safeRaw($safeCal)"
        }
    }

    /**
     * Checks whether a glucose reading is older than maxAgeMinutes (default 15 min) or has no valid timestamp.
     */
    fun isMeasurementStale(
        measurement: GlucoseMeasurement?,
        maxAgeMinutes: Long = 15L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (measurement == null) return true
        val instant = TimestampParser.parseMeasurementInstant(measurement) ?: return true
        val ageMs = nowMs - instant.toEpochMilli()
        return ageMs > maxAgeMinutes * 60_000L
    }

    /**
     * Maps the trend arrow integer to a string description or icon reference.
     */
    fun getTrendArrowSymbol(trend: Int?): String {
        return when (trend) {
            1 -> "↓"
            2 -> "↘"
            3 -> "→"
            4 -> "↗"
            5 -> "↑"
            else -> "→"
        }
    }
}