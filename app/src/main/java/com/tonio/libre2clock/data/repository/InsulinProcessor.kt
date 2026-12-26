package com.tonio.libre2clock.data.repository

import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.InsulinType
import com.tonio.libre2clock.util.TimestampParser
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object InsulinProcessor {

    /**
     * Calculates IOB for a single dose.
     */
    fun calculateIOB(dose: InsulinDose, atInstant: Instant = Instant.now()): Double {
        if (dose.isDeleted) return 0.0
        val doseInstant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: return 0.0
        return calculateIOBFromInstant(dose, doseInstant, atInstant)
    }

    /**
     * Internal optimized IOB calculator that reuses an already-parsed Instant.
     * Crucial for avoiding redundant parsing in loops (e.g., predictGlucosePath).
     */
    private fun calculateIOBFromInstant(dose: InsulinDose, doseInstant: Instant, atInstant: Instant): Double {
        if (dose.isDeleted) return 0.0
        val minutesPassed = Duration.between(doseInstant, atInstant).toMinutes().toInt()
        
        if (minutesPassed <= 0) return dose.units
        if (dose.durationMinutes <= 0 || minutesPassed >= dose.durationMinutes) return 0.0
        
        return if (dose.type == InsulinType.RAPID) {
            // Escalado proporcional de las 4 fases respecto a la curva base de 240 min
            val scaledMinutes = minutesPassed.toDouble() * (240.0 / dose.durationMinutes.toDouble())
            val factorRestante: Double = when {
                scaledMinutes < 60.0 -> 1.0 - (0.0033 * scaledMinutes)
                scaledMinutes < 180.0 -> {
                    val progreso = (scaledMinutes - 60.0) / 120.0
                    0.802 - (0.53885 * progreso)
                }
                scaledMinutes < 184.0 -> {
                    val minDesde3Horas = scaledMinutes - 180.0
                    0.26315 - (0.013155 * minDesde3Horas)
                }
                else -> {
                    val progresoFinal = (scaledMinutes - 184.0) / (240.0 - 184.0)
                    (0.21053 * (1.0 - progresoFinal)).coerceAtLeast(0.0)
                }
            }
            max(0.0, dose.units * factorRestante)
        } else {
            val timeFraction = minutesPassed.toDouble() / dose.durationMinutes.toDouble()
            max(0.0, dose.units * (1.0 - timeFraction))
        }
    }

    fun calculateTotalIOB(doses: List<InsulinDose>, atInstant: Instant = Instant.now()): Double {
        if (doses.isEmpty()) return 0.0
        var total = 0.0
        for (dose in doses) {
            if (dose.isDeleted) continue
            total += calculateIOB(dose, atInstant)
        }
        return total
    }

    /**
     * OPTIMIZACIÓN: Usa comparaciones de Instant en lugar de convertir a LocalDate en cada iteración.
     * Es órdenes de magnitud más rápido.
     */
    fun calculateDailyTotal(doses: List<InsulinDose>, date: LocalDate, type: InsulinType? = null): Double {
        if (doses.isEmpty()) return 0.0
        val zone = ZoneId.systemDefault()
        val startOfDay = date.atStartOfDay(zone).toInstant()
        val endOfDay = date.plusDays(1).atStartOfDay(zone).toInstant()

        var sum = 0.0
        for (dose in doses) {
            if (dose.isDeleted) continue
            if (type != null && dose.type != type) continue
            
            val instant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: continue
            if (!instant.isBefore(startOfDay) && instant.isBefore(endOfDay)) {
                sum += dose.units
            }
        }
        return sum
    }

    fun calculateAverageDaily(doses: List<InsulinDose>, days: Int): Double {
        if (doses.isEmpty() || days <= 0) return 0.0
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now(zone)
        val cutoffInstant = now.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant()
        val endInstant = now.plusDays(1).atStartOfDay(zone).toInstant()

        var total = 0.0
        var earliestDoseDate: LocalDate? = null

        for (dose in doses) {
            if (dose.isDeleted) continue
            val instant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: continue
            if (!instant.isBefore(cutoffInstant) && instant.isBefore(endInstant)) {
                total += dose.units
                val doseDate = instant.atZone(zone).toLocalDate()
                if (earliestDoseDate == null || doseDate.isBefore(earliestDoseDate)) {
                    earliestDoseDate = doseDate
                }
            }
        }
        if (total <= 0.0 || earliestDoseDate == null) return 0.0

        val actualDays = (ChronoUnit.DAYS.between(earliestDoseDate, now) + 1).toInt().coerceIn(1, days)
        return total / actualDays
    }

    data class SplitTotal(val rapid: Double, val slow: Double) {
        val total: Double get() = rapid + slow
    }

    /**
     * OPTIMIZACIÓN CRÍTICA: Pasada única (Single-Pass). 
     * El código original llamaba a calculateDailyTotal dos veces, parseando timestamps el doble de veces.
     */
    fun calculateDailyTotalSplit(doses: List<InsulinDose>, date: LocalDate): SplitTotal {
        if (doses.isEmpty()) return SplitTotal(0.0, 0.0)
        val zone = ZoneId.systemDefault()
        val startOfDay = date.atStartOfDay(zone).toInstant()
        val endOfDay = date.plusDays(1).atStartOfDay(zone).toInstant()

        var rapidSum = 0.0
        var slowSum = 0.0

        for (dose in doses) {
            if (dose.isDeleted) continue
            val instant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: continue
            if (!instant.isBefore(startOfDay) && instant.isBefore(endOfDay)) {
                if (dose.type == InsulinType.RAPID) {
                    rapidSum += dose.units
                } else if (dose.type == InsulinType.SLOW) {
                    slowSum += dose.units
                }
            }
        }
        return SplitTotal(rapidSum, slowSum)
    }

    /**
     * OPTIMIZACIÓN: Pasada única con comparación de Instants (evita toLocalDate() en el bucle).
     */
    fun calculateAverageDailySplit(doses: List<InsulinDose>, days: Int): SplitTotal {
        if (doses.isEmpty() || days <= 0) return SplitTotal(0.0, 0.0)
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now(zone)
        val cutoffInstant = now.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant()
        val endInstant = now.plusDays(1).atStartOfDay(zone).toInstant()

        var rapidSum = 0.0
        var slowSum = 0.0
        var earliestDoseDate: LocalDate? = null

        for (dose in doses) {
            if (dose.isDeleted) continue
            val instant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: continue
            if (!instant.isBefore(cutoffInstant) && instant.isBefore(endInstant)) {
                if (dose.type == InsulinType.RAPID) {
                    rapidSum += dose.units
                } else if (dose.type == InsulinType.SLOW) {
                    slowSum += dose.units
                }
                val doseDate = instant.atZone(zone).toLocalDate()
                if (earliestDoseDate == null || doseDate.isBefore(earliestDoseDate)) {
                    earliestDoseDate = doseDate
                }
            }
        }
        if (earliestDoseDate == null) return SplitTotal(0.0, 0.0)

        val actualDays = (ChronoUnit.DAYS.between(earliestDoseDate, now) + 1).toInt().coerceIn(1, days)
        return SplitTotal(rapidSum / actualDays, slowSum / actualDays)
    }

    fun calculateISF(tdi: Double, isfConstant: Int, manualIsf: Double?): Double {
        if (manualIsf != null && manualIsf > 0.0) return manualIsf
        if (tdi <= 0.0) return 0.0
        val effectiveTdi = maxOf(tdi, 30.0)
        val calculated = isfConstant.toDouble() / effectiveTdi
        return calculated.coerceIn(10.0, 150.0)
    }

    data class ResolvedBolusParams(
        val icRatio: Double,
        val isf: Double,
        val targetGlucose: Int,
        val activeProfileName: String? = null
    )

    fun isTimeInRange(time: LocalTime, startStr: String, endStr: String): Boolean {
        return try {
            val start = LocalTime.parse(startStr)
            val end = LocalTime.parse(endStr)
            if (start == end) return true
            if (start.isBefore(end)) {
                !time.isBefore(start) && time.isBefore(end)
            } else {
                !time.isBefore(start) || time.isBefore(end)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveBolusParams(
        time: LocalTime = LocalTime.now(),
        tdi: Double,
        icConstant: Int,
        isfConstant: Int,
        manualIsf: Double?,
        defaultTargetGlucose: Int,
        profiles: List<BolusTimeProfile>
    ): ResolvedBolusParams {
        val activeProfile = profiles.firstOrNull { it.isEnabled && isTimeInRange(time, it.startTime, it.endTime) }
        val baseIcRatio = if (tdi > 0) icConstant.toDouble() / tdi else 0.0
        val baseIsf = calculateISF(tdi, isfConstant, manualIsf)

        val resolvedIc = activeProfile?.icRatioOverride?.takeIf { it > 0.0 } ?: baseIcRatio
        val resolvedIsf = activeProfile?.isfOverride?.takeIf { it > 0.0 } ?: baseIsf
        val resolvedTarget = activeProfile?.targetGlucoseOverride?.takeIf { it > 0 } ?: defaultTargetGlucose

        return ResolvedBolusParams(
            icRatio = resolvedIc,
            isf = resolvedIsf,
            targetGlucose = resolvedTarget,
            activeProfileName = activeProfile?.name?.takeIf { it.isNotBlank() }
        )
    }

    data class BolusBreakdown(
        val carbDose: Double,
        val correctionDose: Double,
        val appliedIob: Double = 0.0,
        val total: Double,
        val hasValidParams: Boolean = true
    )

    fun getSuggestedBolusDetailed(
        carbs: Double,
        currentGlucose: Int,
        targetGlucose: Int,
        tdi: Double,
        icConstant: Int,
        isf: Double,
        isBasalExpiringSoon: Boolean,
        iob: Double = 0.0,
        deductIob: Boolean = false,
        icRatioOverride: Double? = null
    ): BolusBreakdown {
        val effectiveIcRatio = icRatioOverride?.takeIf { it > 0.0 } ?: if (tdi > 0) icConstant / tdi else 0.0
        val hasValidIc = effectiveIcRatio > 0.0
        val hasValidIsf = isf > 0.0
        val hasValidParams = (hasValidIc || hasValidIsf) &&
            (carbs <= 0.0 || hasValidIc) &&
            (currentGlucose <= 0 || currentGlucose == targetGlucose || hasValidIsf)
        if (!hasValidParams) {
            return BolusBreakdown(0.0, 0.0, 0.0, 0.0, hasValidParams = false)
        }

        val carbDose = if (hasValidIc) maxOf(0.0, carbs) / effectiveIcRatio else 0.0
        // La corrección negativa (glucosa bajo objetivo) se resta del bolo de comida
        val correctionDose = if (hasValidIsf && currentGlucose > 0) {
            (currentGlucose - targetGlucose).toDouble() / isf
        } else 0.0

        var subtotal = maxOf(0.0, carbDose + correctionDose)
        if (isBasalExpiringSoon) {
            subtotal *= 1.20
        }

        val appliedIob = if (deductIob) minOf(subtotal, maxOf(0.0, iob)) else 0.0
        val total = maxOf(0.0, subtotal - appliedIob)

        return BolusBreakdown(
            carbDose = carbDose,
            correctionDose = correctionDose,
            appliedIob = appliedIob,
            total = total,
            hasValidParams = true
        )
    }

    fun getSuggestedBolus(
        carbs: Double,
        currentGlucose: Int,
        targetGlucose: Int,
        tdi: Double,
        icConstant: Int,
        isf: Double,
        isBasalExpiringSoon: Boolean,
        iob: Double = 0.0,
        deductIob: Boolean = false,
        icRatioOverride: Double? = null
    ): Double {
        return getSuggestedBolusDetailed(carbs, currentGlucose, targetGlucose, tdi, icConstant, isf, isBasalExpiringSoon, iob, deductIob, icRatioOverride).total
    }

    /**
     * OPTIMIZACIÓN: Añadido Locale.US para evitar que en países con coma decimal (ej. España) 
     * se genere "1,50(2,00)" en lugar de "1.50(2.00)", lo cual podría romper parsers o UIs.
     */
    fun formatDualValue(real: Double, calibrated: Double): String {
        return String.format(Locale.US, "%.2f(%.2f)", real, calibrated)
    }

    /**
     * OPTIMIZACIÓN: Pasada única (Single-Pass) para encontrar la dosis lenta más reciente.
     * Evita filter() + maxByOrNull() que crean listas intermedias y parsean 2 veces.
     */
    fun isBasalExpiringSoon(doses: List<InsulinDose>, now: Instant = Instant.now(), warningWindowMinutes: Int = 120): Boolean {
        var latestSlowDose: InsulinDose? = null
        var maxInstant = Instant.MIN

        for (dose in doses) {
            if (dose.isDeleted) continue
            if (dose.type == InsulinType.SLOW) {
                val instant = TimestampParser.parseFlexibleInstant(dose.timestamp) ?: continue
                if (instant > maxInstant) {
                    maxInstant = instant
                    latestSlowDose = dose
                }
            }
        }

        val dose = latestSlowDose ?: return false
        if (dose.durationMinutes <= 0) return false
        val expiryInstant = maxInstant.plus(Duration.ofMinutes(dose.durationMinutes.toLong()))
        val minutesRemaining = Duration.between(now, expiryInstant).toMinutes()
        
        return minutesRemaining in 1..warningWindowMinutes.toLong()
    }

    /**
     * OPTIMIZACIÓN CRÍTICA: Pre-parsea los timestamps UNA SOLA VEZ.
     * El código original llamaba a calculateTotalIOB en cada paso del bucle, 
     * lo que provocaba parsear todos los timestamps 12 veces (una por paso).
     */
    fun predictGlucosePath(
        currentGlucose: Int,
        doses: List<InsulinDose>,
        isf: Double,
        steps: Int = 12,
        intervalMinutes: Long = 15
    ): List<Pair<Instant, Int>> {
        if (doses.isEmpty() || isf <= 0.0) return emptyList()
        
        // Pre-parseo: solo dosis rápidas activas (la basal no debe convertirse en caída con ISF rápido)
        val parsedDoses = doses.mapNotNull { dose ->
            if (dose.isDeleted || dose.type != InsulinType.RAPID) return@mapNotNull null
            TimestampParser.parseFlexibleInstant(dose.timestamp)?.let { it to dose }
        }
        if (parsedDoses.isEmpty()) return emptyList()

        val result = mutableListOf<Pair<Instant, Int>>()
        val now = Instant.now()
        
        // Calcular IOB inicial usando los datos ya parseados
        var lastIOB = 0.0
        for ((instant, dose) in parsedDoses) {
            lastIOB += calculateIOBFromInstant(dose, instant, now)
        }
        
        var predictedG = currentGlucose.toDouble()

        for (i in 1..steps) {
            val futureTime = now.plus(Duration.ofMinutes(i * intervalMinutes))
            var futureIOB = 0.0
            
            // Cálculo inline usando los datos pre-parseados (evita llamadas a función y re-parseo)
            for ((instant, dose) in parsedDoses) {
                futureIOB += calculateIOBFromInstant(dose, instant, futureTime)
            }
            
            val absorbedInInterval = lastIOB - futureIOB
            val drop = absorbedInInterval * isf
            
            predictedG -= drop
            result.add(futureTime to predictedG.roundToInt().coerceAtLeast(40))
            
            lastIOB = futureIOB
            if (futureIOB <= 0.0) break // Optimización: si no queda insulina, no tiene sentido seguir prediciendo
        }
        
        return result
    }

    // Escala Abbott LibreLinkUp (1=↓, 2=↘, 3=→, 4=↗, 5=↑)
    fun getTrendRateOfChangePerMin(trendArrow: Int): Double {
        return when (trendArrow) {
            1 -> -2.5  // Falling fast (↓)
            2 -> -1.5  // Falling slowly (↘)
            3 -> 0.0   // Flat (→)
            4 -> 1.5   // Rising slowly (↗)
            5 -> 2.5   // Rising fast (↑)
            else -> 0.0
        }
    }

    fun calculatePredictiveHypoRisk(
        currentGlucose: Int,
        trendArrow: Int,
        doses: List<InsulinDose>,
        isf: Double,
        hypoThreshold: Int = 70
    ): PredictiveHypoRisk {
        if (currentGlucose <= 0) return PredictiveHypoRisk(false)

        val trendRoc = getTrendRateOfChangePerMin(trendArrow)
        val now = Instant.now()
        // Solo insulina rápida activa: la basal no se traduce a caída con ISF rápido
        val parsedDoses = if (isf > 0.0 && doses.isNotEmpty()) {
            doses.mapNotNull { dose ->
                if (dose.isDeleted || dose.type != InsulinType.RAPID) return@mapNotNull null
                TimestampParser.parseFlexibleInstant(dose.timestamp)?.let { it to dose }
            }
        } else emptyList()

        var initialIob = 0.0
        for ((instant, dose) in parsedDoses) {
            initialIob += calculateIOBFromInstant(dose, instant, now)
        }

        var lastIob = initialIob
        var currentG = currentGlucose.toDouble()

        for (minute in 5..45 step 5) {
            val futureTime = now.plus(Duration.ofMinutes(minute.toLong()))
            var futureIob = 0.0
            for ((instant, dose) in parsedDoses) {
                futureIob += calculateIOBFromInstant(dose, instant, futureTime)
            }

            val iobDrop = (lastIob - futureIob) * isf
            currentG = currentG + (trendRoc * 5.0) - iobDrop
            lastIob = futureIob

            val projectedInt = currentG.roundToInt()
            if (projectedInt < hypoThreshold) {
                return PredictiveHypoRisk(
                    isRisk = true,
                    minutesUntilHypo = minute,
                    projectedValue = projectedInt.coerceAtLeast(40)
                )
            }
        }

        return PredictiveHypoRisk(false)
    }
}

data class PredictiveHypoRisk(
    val isRisk: Boolean = false,
    val minutesUntilHypo: Int = 0,
    val projectedValue: Int = 0
)