package com.tonio.libre2clock.util

import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.InsulinType
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.ui.report.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.sqrt

data class ProcessedGlucose(
    val instant: Instant,
    val rawValue: Double,
    val calibratedValue: Double
)

object ReportCalculator {

    fun calculateCvForPeriod(
        processed: List<ProcessedGlucose>,
        endInstant: Instant,
        days: Long,
        useOffset: Boolean = true
    ): Double {
        val cutoff = endInstant.minus(days, ChronoUnit.DAYS)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0

        for (pg in processed) {
            if (!pg.instant.isBefore(cutoff) && !pg.instant.isAfter(endInstant)) {
                val v = if (useOffset) pg.calibratedValue else pg.rawValue
                sum += v
                sumSq += v * v
                count++
            }
        }

        if (count == 0) return 0.0
        val avg = sum / count
        val variance = (sumSq / count) - (avg * avg)
        val stdDev = if (variance > 0) sqrt(variance) else 0.0
        return if (avg > 0) (stdDev / avg) * 100.0 else 0.0
    }

    fun calculateMetrics(
        processed: List<ProcessedGlucose>,
        doses: List<InsulinDose>,
        daysCount: Int,
        useOffset: Boolean
    ): ReportMetrics {
        if (processed.isEmpty()) {
            return ReportMetrics(
                avgGlucose = 0.0, gmi = 0.0, cv = 0.0, stdDev = 0.0, activeSensorPercent = 0.0,
                tir = 0.0, tarHigh = 0.0, tarVHigh = 0.0, tbrLow = 0.0, tbrVLow = 0.0,
                timeInRangesHours = TimeInRangesHours(), targetsStatus = AgpTargetsStatus(),
                avgTdi = 0.0, basalPercentage = 0.0, bolusPercentage = 0.0, readingsCount = 0
            )
        }

        var sum = 0.0
        var sumSq = 0.0
        var tir = 0; var tarHigh = 0; var tarVHigh = 0; var tbrLow = 0; var tbrVLow = 0

        for (pg in processed) {
            val v = if (useOffset) pg.calibratedValue else pg.rawValue
            sum += v
            sumSq += v * v

            when {
                v < 54.0 -> tbrVLow++
                v < 70.0 -> tbrLow++
                v <= 180.0 -> tir++
                v <= 250.0 -> tarHigh++
                else -> tarVHigh++
            }
        }

        val count = processed.size.toDouble()
        val avg = sum / count
        val variance = (sumSq / count) - (avg * avg)
        val stdDev = if (variance > 0) sqrt(variance) else 0.0

        val cv = if (avg > 0) (stdDev / avg) * 100 else 0.0
        val gmi = if (avg > 0) (avg + 46.7) / 28.7 else 0.0

        val tirPct = (tir / count) * 100
        val tarHighPct = (tarHigh / count) * 100
        val tarVHighPct = (tarVHigh / count) * 100
        val tbrLowPct = (tbrLow / count) * 100
        val tbrVLowPct = (tbrVLow / count) * 100

        val tirHours = (tirPct / 100.0) * 24.0
        val tarHighHours = (tarHighPct / 100.0) * 24.0
        val tarVHighHours = (tarVHighPct / 100.0) * 24.0
        val tbrLowHours = (tbrLowPct / 100.0) * 24.0
        val tbrVLowHours = (tbrVLowPct / 100.0) * 24.0

        val timeInRangesHours = TimeInRangesHours(
            tirHours = tirHours,
            tarHighHours = tarHighHours,
            tarVHighHours = tarVHighHours,
            tbrLowHours = tbrLowHours,
            tbrVLowHours = tbrVLowHours
        )

        val targetsStatus = AgpTargetsStatus(
            isTirMet = tirPct >= 70.0,
            isTbrMet = (tbrLowPct + tbrVLowPct) <= 4.0,
            isTbrVLowMet = tbrVLowPct <= 1.0,
            isTarMet = (tarHighPct + tarVHighPct) <= 25.0,
            isTarVHighMet = tarVHighPct <= 5.0,
            isCvMet = cv <= 36.0
        )

        val safeDays = daysCount.coerceAtLeast(1)
        val maxExpected15Min = safeDays * 96.0
        val maxExpected1Min = safeDays * 1440.0
        val expectedReadings = if (count > maxExpected15Min * 1.2) maxExpected1Min else maxExpected15Min
        val activeSensorPct = ((count / expectedReadings) * 100.0).coerceAtMost(100.0)

        val zone = ZoneId.systemDefault()
        var totalInsulin = 0.0; var basal = 0.0; var bolus = 0.0
        var mealRapidUnits = 0.0; var correctionRapidUnits = 0.0
        var mealDosesCount = 0; var correctionDosesCount = 0
        val dailyCorrectionCounts = mutableMapOf<String, Int>()

        for (d in doses) {
            totalInsulin += d.units
            if (d.type == InsulinType.SLOW) {
                basal += d.units
            } else {
                bolus += d.units
                if ((d.carbs ?: 0.0) > 0.0) {
                    mealRapidUnits += d.units
                    mealDosesCount++
                } else {
                    correctionRapidUnits += d.units
                    correctionDosesCount++
                    val instant = TimestampParser.parseFlexibleInstant(d.timestamp)
                    if (instant != null) {
                        val dStr = instant.atZone(zone).toLocalDate().toString()
                        dailyCorrectionCounts[dStr] = (dailyCorrectionCounts[dStr] ?: 0) + 1
                    }
                }
            }
        }

        val totalRapidUnits = mealRapidUnits + correctionRapidUnits
        val mealRapidPct = if (totalRapidUnits > 0) (mealRapidUnits / totalRapidUnits) * 100.0 else 0.0
        val correctionRapidPct = if (totalRapidUnits > 0) (correctionRapidUnits / totalRapidUnits) * 100.0 else 0.0
        val correctionDosesPerDay = correctionDosesCount.toDouble() / safeDays
        val mealDosesPerDay = mealDosesCount.toDouble() / safeDays

        val dailyGlucoseByDate = processed.groupBy { it.instant.atZone(zone).toLocalDate().toString() }
        val outOfRangeDaysWithCorrections = dailyCorrectionCounts.filter { it.value >= 1 }.map { (dStr, cCount) ->
            val dayVals = dailyGlucoseByDate[dStr].orEmpty().map { if (useOffset) it.calibratedValue else it.rawValue }
            val maxG = dayVals.maxOrNull()?.toInt() ?: 0
            val tirDay = if (dayVals.isNotEmpty()) {
                kotlin.math.round((dayVals.count { it in 70.0..180.0 } * 100.0) / dayVals.size).toInt()
            } else 0
            OutOfRangeDayCorrection(
                dateStr = dStr,
                correctionCount = cCount,
                maxGlucose = maxG,
                tirPct = tirDay
            )
        }

        val clinicalDoseInsight = when {
            totalRapidUnits == 0.0 -> "Sin registros suficientes de insulina rápida en este periodo."
            correctionRapidPct > 25.0 || correctionDosesPerDay >= 1.5 ->
                "⚠️ El ${kotlin.math.round(correctionRapidPct).toInt()}% de la insulina rápida se emplea en correcciones sin comida (${String.format(java.util.Locale.US, "%.1f", correctionDosesPerDay)} re-pinchazos/día). Esto sugiere necesidad de revisar la pauta de Basal o el ISF."
            else ->
                "✅ Buen equilibrio de dosis: el ${kotlin.math.round(mealRapidPct).toInt()}% de la insulina rápida está cubierta por ingesta de hidratos de carbono."
        }

        val insulinAnalysis = InsulinAnalysisSummary(
            mealRapidUnits = mealRapidUnits,
            correctionRapidUnits = correctionRapidUnits,
            mealRapidPct = mealRapidPct,
            correctionRapidPct = correctionRapidPct,
            correctionDosesCount = correctionDosesCount,
            correctionDosesPerDay = correctionDosesPerDay,
            mealDosesCount = mealDosesCount,
            mealDosesPerDay = mealDosesPerDay,
            outOfRangeDaysWithCorrections = outOfRangeDaysWithCorrections,
            clinicalDoseInsight = clinicalDoseInsight
        )

        var nightSum = 0.0; var nightCount = 0; var nightTir = 0; var nightTbr = 0
        for (pg in processed) {
            val hour = pg.instant.atZone(zone).hour
            if (hour in 0..5) {
                val v = if (useOffset) pg.calibratedValue else pg.rawValue
                nightSum += v
                nightCount++
                if (v in 70.0..180.0) nightTir++
                if (v < 70.0) nightTbr++
            }
        }
        val overnightAvg = if (nightCount > 0) nightSum / nightCount else 0.0
        val overnightTir = if (nightCount > 0) (nightTir.toDouble() / nightCount) * 100.0 else 0.0
        val overnightTbr = if (nightCount > 0) (nightTbr.toDouble() / nightCount) * 100.0 else 0.0

        val gri = calculateGri(tbrVLowPct, tbrLowPct, tarVHighPct, tarHighPct)
        val griZone = getGriZone(gri)
        val episodes = calculateGlycemicEpisodes(processed, useOffset, zone)

        return ReportMetrics(
            avgGlucose = avg,
            gmi = gmi,
            cv = cv,
            stdDev = stdDev,
            activeSensorPercent = activeSensorPct,
            tir = tirPct,
            tarHigh = tarHighPct,
            tarVHigh = tarVHighPct,
            tbrLow = tbrLowPct,
            tbrVLow = tbrVLowPct,
            timeInRangesHours = timeInRangesHours,
            targetsStatus = targetsStatus,
            avgTdi = totalInsulin / safeDays,
            basalPercentage = if (totalInsulin > 0) (basal / totalInsulin) * 100 else 0.0,
            bolusPercentage = if (totalInsulin > 0) (bolus / totalInsulin) * 100 else 0.0,
            readingsCount = processed.size,
            overnightAvg = overnightAvg,
            overnightTir = overnightTir,
            overnightTbr = overnightTbr,
            gri = gri,
            griZone = griZone,
            episodes = episodes,
            insulinAnalysis = insulinAnalysis
        )
    }

    /**
     * Glycemia Risk Index (Klonoff et al., 2022):
     * GRI = (3.0 * HypoComponent) + (1.6 * HyperComponent), clamped to [0, 100].
     */
    fun calculateGri(tbrVLowPct: Double, tbrLowPct: Double, tarVHighPct: Double, tarHighPct: Double): Double {
        val hypoComponent = tbrVLowPct + (0.8 * tbrLowPct)
        val hyperComponent = tarVHighPct + (0.5 * tarHighPct)
        return ((3.0 * hypoComponent) + (1.6 * hyperComponent)).coerceIn(0.0, 100.0)
    }

    fun getGriZone(gri: Double): String = when {
        gri <= 20.0 -> "A"
        gri <= 40.0 -> "B"
        gri <= 60.0 -> "C"
        gri <= 80.0 -> "D"
        else -> "E"
    }

    fun calculateGlycemicEpisodes(
        processed: List<ProcessedGlucose>,
        useOffset: Boolean,
        zone: ZoneId = ZoneId.systemDefault()
    ): GlycemicEpisodesSummary {
        if (processed.isEmpty()) return GlycemicEpisodesSummary()
        val sorted = processed.sortedBy { it.instant }

        val hypoL1 = detectEpisodes(sorted, useOffset) { it < 70.0 }
        val hypoL2 = detectEpisodes(sorted, useOffset) { it < 54.0 }
        val hyper = detectEpisodes(sorted, useOffset) { it > 180.0 }
        val hyperSevere = detectEpisodes(sorted, useOffset) { it > 250.0 }

        val mostFrequentHypoHour = hypoL1
            .groupingBy { it.first.atZone(zone).hour }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        return GlycemicEpisodesSummary(
            hypoLevel1Count = hypoL1.size,
            hypoLevel1AvgMinutes = if (hypoL1.isNotEmpty()) hypoL1.map { it.second }.average() else 0.0,
            hypoLevel2Count = hypoL2.size,
            hypoLevel2AvgMinutes = if (hypoL2.isNotEmpty()) hypoL2.map { it.second }.average() else 0.0,
            hyperCount = hyper.size,
            hyperAvgMinutes = if (hyper.isNotEmpty()) hyper.map { it.second }.average() else 0.0,
            hyperSevereCount = hyperSevere.size,
            mostFrequentHypoHour = mostFrequentHypoHour
        )
    }

    private fun detectEpisodes(
        sorted: List<ProcessedGlucose>,
        useOffset: Boolean,
        predicate: (Double) -> Boolean
    ): List<Pair<Instant, Double>> {
        val episodes = mutableListOf<Pair<Instant, Double>>()
        var startInstant: Instant? = null
        var lastInEpisodeInstant: Instant? = null
        var readingsInEpisode = 0

        fun closeIfValid() {
            val start = startInstant
            val end = lastInEpisodeInstant
            if (start != null && end != null) {
                val durationMin = java.time.Duration.between(start, end).toMinutes().toDouble()
                if (durationMin >= 15.0 || readingsInEpisode >= 2) {
                    episodes.add(start to durationMin.coerceAtLeast(15.0))
                }
            }
            startInstant = null
            lastInEpisodeInstant = null
            readingsInEpisode = 0
        }

        for (pg in sorted) {
            val v = if (useOffset) pg.calibratedValue else pg.rawValue
            val matches = predicate(v)
            val prevEnd = lastInEpisodeInstant
            if (matches) {
                if (startInstant == null) {
                    startInstant = pg.instant
                    lastInEpisodeInstant = pg.instant
                    readingsInEpisode = 1
                } else if (prevEnd != null && java.time.Duration.between(prevEnd, pg.instant).toMinutes() > 30L) {
                    closeIfValid()
                    startInstant = pg.instant
                    lastInEpisodeInstant = pg.instant
                    readingsInEpisode = 1
                } else {
                    lastInEpisodeInstant = pg.instant
                    readingsInEpisode++
                }
            } else if (startInstant != null) {
                closeIfValid()
            }
        }
        closeIfValid()
        return episodes
    }

    fun calculateAgp(
        processed: List<ProcessedGlucose>,
        doses: List<InsulinDose> = emptyList(),
        daysCount: Int = 14,
        zone: ZoneId = ZoneId.systemDefault(),
        useOffset: Boolean = true
    ): List<AgpPoint> {
        val hourBuckets = Array(24) { mutableListOf<Double>() }
        val hourlyRapid = DoubleArray(24)
        val hourlyRapidIob = DoubleArray(24)
        val hourlyCarbs = DoubleArray(24)

        for (pg in processed) {
            val hour = pg.instant.atZone(zone).hour
            hourBuckets[hour].add(if (useOffset) pg.calibratedValue else pg.rawValue)
        }

        val activeDays = daysCount.coerceAtLeast(1)
        for (d in doses) {
            val instant = TimestampParser.parseFlexibleInstant(d.timestamp) ?: continue
            val zdt = instant.atZone(zone)
            val hr = zdt.hour
            if (d.type == InsulinType.RAPID) {
                hourlyRapid[hr] += d.units
                if ((d.carbs ?: 0.0) > 0.0) {
                    hourlyCarbs[hr] += (d.carbs ?: 0.0)
                }
                val durMins = d.durationMinutes.takeIf { it > 0 } ?: 240
                val durHours = (durMins + 59) / 60
                for (offset in 0..durHours) {
                    val checkInstant = zdt.plusHours(offset.toLong()).withMinute(30).toInstant()
                    if (checkInstant.isBefore(instant)) continue
                    val iob = InsulinProcessor.calculateIOB(d, checkInstant)
                    if (iob > 0.01) {
                        val targetHr = (hr + offset) % 24
                        hourlyRapidIob[targetHr] += iob
                    }
                }
            }
        }

        val activeDaysForInsulin = if (daysCount == 1) 1 else activeDays

        return (0..23).map { hr ->
            val values = hourBuckets[hr]
            val totRapid = hourlyRapid[hr]
            val avgRapid = totRapid / activeDaysForInsulin
            val avgIob = hourlyRapidIob[hr] / activeDaysForInsulin
            val avgCarbs = hourlyCarbs[hr] / activeDaysForInsulin

            if (values.isEmpty()) {
                AgpPoint(
                    hour = hr, median = 0.0, p25 = 0.0, p75 = 0.0, p10 = 0.0, p90 = 0.0,
                    avgGlucose = 0.0, avgRapidU = avgRapid, totalRapidU = totRapid,
                    avgRapidIob = avgIob, avgCarbsG = avgCarbs
                )
            } else {
                values.sort()
                val avgG = values.average()
                AgpPoint(
                    hour = hr,
                    median = getPercentile(values, 0.5),
                    p25 = getPercentile(values, 0.25),
                    p75 = getPercentile(values, 0.75),
                    p10 = getPercentile(values, 0.05),
                    p90 = getPercentile(values, 0.95),
                    avgGlucose = avgG,
                    avgRapidU = avgRapid,
                    totalRapidU = totRapid,
                    avgRapidIob = avgIob,
                    avgCarbsG = avgCarbs
                )
            }
        }
    }

    fun calculateDailySummaries(
        processed: List<ProcessedGlucose>,
        doses: List<InsulinDose>,
        zone: ZoneId
    ): List<DailySummary> {
        val dailyMap = mutableMapOf<LocalDate, DailySummaryBuilder>()

        for (pg in processed) {
            val date = pg.instant.atZone(zone).toLocalDate()
            dailyMap.getOrPut(date) { DailySummaryBuilder(date) }.addGlucose(pg)
        }

        for (d in doses) {
            val date = TimestampParser.parseFlexibleInstant(d.timestamp)?.atZone(zone)?.toLocalDate() ?: continue
            dailyMap.getOrPut(date) { DailySummaryBuilder(date) }.addDose(d)
        }

        return dailyMap.values
            .map { it.build() }
            .sortedByDescending { it.date }
    }

    fun getPercentile(sortedValues: List<Double>, p: Double): Double {
        if (sortedValues.isEmpty()) return 0.0
        val index = p * (sortedValues.size - 1)
        val lower = index.toInt()
        val upper = lower + 1
        if (upper >= sortedValues.size) return sortedValues[lower]
        val weight = index - lower
        return sortedValues[lower] * (1 - weight) + sortedValues[upper] * weight
    }

    private class DailySummaryBuilder(val date: LocalDate) {
        val glucoseList = mutableListOf<GlucoseMeasurement>()
        var totalInsulin = 0.0; var totalCarbs = 0.0; var basal = 0.0; var bolus = 0.0

        fun addGlucose(pg: ProcessedGlucose) {
            glucoseList.add(
                GlucoseMeasurement(
                    factoryTimestamp = pg.instant.toString(),
                    timestamp = pg.instant.toString(),
                    value = pg.rawValue.toInt(),
                    valueInMgPerDl = pg.rawValue.toInt(),
                    calibratedValue = pg.calibratedValue.toInt(),
                    epochSeconds = pg.instant.epochSecond
                )
            )
        }

        fun addDose(d: InsulinDose) {
            totalInsulin += d.units
            totalCarbs += d.carbs ?: 0.0
            if (d.type == InsulinType.SLOW) basal += d.units else bolus += d.units
        }

        fun build(): DailySummary {
            return DailySummary(
                date = date,
                glucose = glucoseList.sortedBy { it.epochSeconds ?: 0L },
                insulin = totalInsulin,
                carbs = totalCarbs,
                basal = basal,
                bolus = bolus
            )
        }
    }
}
