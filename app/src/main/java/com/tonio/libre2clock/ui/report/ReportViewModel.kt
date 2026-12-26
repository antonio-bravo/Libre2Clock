package com.tonio.libre2clock.ui.report

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tonio.libre2clock.data.model.*
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.data.repository.GlucoseRepository
import com.tonio.libre2clock.util.TimestampParser
import com.tonio.libre2clock.util.LocalDateSerializer
import com.tonio.libre2clock.util.ReportCalculator
import com.tonio.libre2clock.util.ProcessedGlucose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class ReportRange(val days: Int) {
    ONE_DAY(1), SEVEN_DAYS(7), FIFTEEN_DAYS(15), THIRTY_DAYS(30), NINETY_DAYS(90)
}

enum class ReportLayout { SNAPSHOT, DAILY_LOG, FULL, AGP_COMPLETE }

@Serializable
data class TimeInRangesHours(
    val tirHours: Double = 0.0,
    val tarHighHours: Double = 0.0,
    val tarVHighHours: Double = 0.0,
    val tbrLowHours: Double = 0.0,
    val tbrVLowHours: Double = 0.0
)

@Serializable
data class AgpTargetsStatus(
    val isTirMet: Boolean = false,
    val isTbrMet: Boolean = false,
    val isTbrVLowMet: Boolean = false,
    val isTarMet: Boolean = false,
    val isTarVHighMet: Boolean = false,
    val isCvMet: Boolean = false
)

@Serializable
data class GlycemicEpisodesSummary(
    val hypoLevel1Count: Int = 0,
    val hypoLevel1AvgMinutes: Double = 0.0,
    val hypoLevel2Count: Int = 0,
    val hypoLevel2AvgMinutes: Double = 0.0,
    val hyperCount: Int = 0,
    val hyperAvgMinutes: Double = 0.0,
    val hyperSevereCount: Int = 0,
    val mostFrequentHypoHour: Int? = null
)

@Serializable
data class OutOfRangeDayCorrection(
    val dateStr: String,
    val correctionCount: Int,
    val maxGlucose: Int,
    val tirPct: Int
)

@Serializable
data class InsulinAnalysisSummary(
    val mealRapidUnits: Double = 0.0,
    val correctionRapidUnits: Double = 0.0,
    val mealRapidPct: Double = 0.0,
    val correctionRapidPct: Double = 0.0,
    val correctionDosesCount: Int = 0,
    val correctionDosesPerDay: Double = 0.0,
    val mealDosesCount: Int = 0,
    val mealDosesPerDay: Double = 0.0,
    val outOfRangeDaysWithCorrections: List<OutOfRangeDayCorrection> = emptyList(),
    val clinicalDoseInsight: String = ""
)

@Serializable
data class ReportMetrics(
    val avgGlucose: Double,
    val gmi: Double,
    val cv: Double,
    val stdDev: Double = 0.0,
    val activeSensorPercent: Double = 0.0,
    val tir: Double,
    val tarHigh: Double,
    val tarVHigh: Double,
    val tbrLow: Double,
    val tbrVLow: Double,
    val timeInRangesHours: TimeInRangesHours = TimeInRangesHours(),
    val targetsStatus: AgpTargetsStatus = AgpTargetsStatus(),
    val avgTdi: Double,
    val basalPercentage: Double,
    val bolusPercentage: Double,
    val readingsCount: Int,
    val overnightAvg: Double = 0.0,
    val overnightTir: Double = 0.0,
    val overnightTbr: Double = 0.0,
    val gri: Double = 0.0,
    val griZone: String = "A",
    val episodes: GlycemicEpisodesSummary = GlycemicEpisodesSummary(),
    val insulinAnalysis: InsulinAnalysisSummary = InsulinAnalysisSummary()
)

@Serializable
data class AgpPoint(
    val hour: Int, val median: Double, val p25: Double, val p75: Double,
    val p10: Double, val p90: Double,
    val avgGlucose: Double = 0.0,
    val avgRapidU: Double = 0.0,
    val totalRapidU: Double = 0.0,
    val avgRapidIob: Double = 0.0,
    val avgCarbsG: Double = 0.0
)

@Serializable
data class DailySummary(
    @Serializable(with = LocalDateSerializer::class)
    val date: LocalDate, val glucose: List<GlucoseMeasurement>,
    val insulin: Double, val carbs: Double, val basal: Double, val bolus: Double
)

data class DailyHourlyPoint(
    val hour: Int,
    val avgGlucose: Double?,
    val rapidInjectedU: Double,
    val iobActiveU: Double
)

data class DailyDetailData(
    val date: LocalDate,
    val avgGlucose: Double,
    val tirPercent: Int,
    val rapidTotalU: Double,
    val basalTotalU: Double,
    val correctionCount: Int,
    val hourlyPoints: List<DailyHourlyPoint>
)

@Serializable
data class MultiPeriodCv(
    val cv7d: Double = 0.0,
    val cv14d: Double = 0.0,
    val cv30d: Double = 0.0,
    val cv90d: Double = 0.0,
    val rawCv7d: Double = 0.0,
    val rawCv14d: Double = 0.0,
    val rawCv30d: Double = 0.0,
    val rawCv90d: Double = 0.0
)

@Serializable
data class FullReportData(
    val metrics: ReportMetrics,
    val rawMetrics: ReportMetrics? = null,
    val agp: List<AgpPoint>,
    val rawAgp: List<AgpPoint>? = null,
    val dailySummaries: List<DailySummary>,
    val multiPeriodCv: MultiPeriodCv = MultiPeriodCv()
)

class ReportViewModel(
    private val repository: GlucoseRepository,
    private val preferenceManager: PreferenceManager,
    androidContext: Context
) : ViewModel() {

    private val reportCache = ReportSectionCacheRepository(androidContext)

    val glucoseUnit: StateFlow<com.tonio.libre2clock.data.model.GlucoseUnit> = preferenceManager.glucoseUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL)

    private val _startDate = MutableStateFlow(LocalDate.now().minusDays(30))
    val startDate: StateFlow<LocalDate> = _startDate.asStateFlow()

    private val _endDate = MutableStateFlow(LocalDate.now())
    val endDate: StateFlow<LocalDate> = _endDate.asStateFlow()

    private val _useOffsetValues = MutableStateFlow(true)
    val useOffsetValues: StateFlow<Boolean> = _useOffsetValues.asStateFlow()

    private val _selectedLayout = MutableStateFlow(ReportLayout.FULL)
    val selectedLayout: StateFlow<ReportLayout> = _selectedLayout.asStateFlow()

    private val _compareRawAndCalibrated = MutableStateFlow(true)
    val compareRawAndCalibrated: StateFlow<Boolean> = _compareRawAndCalibrated.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _previewFile = MutableStateFlow<File?>(null)
    val previewFile: StateFlow<File?> = _previewFile.asStateFlow()

    private val _showPdfViewer = MutableStateFlow(false)
    val showPdfViewer: StateFlow<Boolean> = _showPdfViewer.asStateFlow()

    // Ventana de datos optimizada (al menos 90 días para CV%)
    private val windowedData: Flow<Pair<List<GlucoseMeasurement>, List<InsulinDose>>> = combine(
        _startDate, _endDate, preferenceManager.insulinDoses, repository.historicalGlucose
    ) { start, end, doses, _ ->
        val zone = ZoneId.systemDefault()
        val effectiveStart = if (ChronoUnit.DAYS.between(start, end) < 90) end.minusDays(90) else start
        val startInstant = effectiveStart.atStartOfDay(zone).toInstant()
        val endInstant = end.plusDays(1).atStartOfDay(zone).toInstant()

        val filteredG = repository.getHistoricalGlucoseWindow(
            startEpochMs = startInstant.toEpochMilli(),
            endEpochMs = endInstant.toEpochMilli(),
            maxItems = 20000
        )

        val filteredD = doses.filter {
            !it.isDeleted && run {
                val instant = TimestampParser.parseFlexibleInstant(it.timestamp)
                instant != null && !instant.isBefore(startInstant) && !instant.isAfter(endInstant)
            }
        }
        filteredG to filteredD
    }.flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    // Flujo UNIFICADO: Calcula y cachea todo el reporte de una sola vez mediante ReportCalculator
    val reportData: StateFlow<FullReportData?> = combine(
        combine(
            windowedData,
            preferenceManager.glucoseOffset, preferenceManager.glucoseOffsetRanges,
            preferenceManager.autoAdjustEnabled, preferenceManager.capillaryReadings
        ) { data, offset, ranges, auto, caps ->
            ReportInput(data.first, data.second, offset, ranges, auto, caps)
        },
        combine(
            preferenceManager.autoRangeOffsetMode, preferenceManager.historyRetentionDays,
            _startDate, _endDate, preferenceManager.activeSensorSerialNumber,
            preferenceManager.sensorLogs
        ) { args: Array<Any?> ->
            @Suppress("UNCHECKED_CAST")
            ReportParams(
                autoRangeMode = args[0] as AutoRangeOffsetMode,
                retentionDays = args[1] as Int,
                start = args[2] as LocalDate,
                end = args[3] as LocalDate,
                activeSensorSn = args[4] as String?,
                sensorLogs = (args[5] as List<SensorLog>).filter { !it.isDeleted }
            )
        }
    ) { input: ReportInput, params: ReportParams ->
        val signature = ReportSectionCacheRepository.buildSignature(
            glucose = input.glucose, doses = input.doses, offset = input.offset,
            ranges = input.ranges, autoAdjustEnabled = input.autoAdjust,
            capillaries = input.capillaries, autoRangeMode = params.autoRangeMode.name,
            extraTag = "full_report_gri_v3:${params.start}:${params.end}:${params.activeSensorSn}:${params.sensorLogs.hashCode()}"
        )

        reportCache.getOrComputeFullReport(
            signature = signature,
            retentionDays = params.retentionDays
        ) {
            val zone = ZoneId.systemDefault()
            val calcContext = GlucoseProcessor.buildContext(
                autoRangeOffsetMode = params.autoRangeMode,
                userRanges = input.ranges,
                capillaryReadings = input.capillaries,
                sensorLogs = params.sensorLogs,
                activeSensorSn = params.activeSensorSn
            )

            val processedGlucose = input.glucose.mapNotNull { m ->
                val instant = TimestampParser.parseMeasurementInstant(m) ?: return@mapNotNull null

                val processed = GlucoseProcessor.process(
                    measurement = m, manualOffset = input.offset, userRanges = input.ranges,
                    autoAdjustEnabled = input.autoAdjust, autoRangeOffsetMode = params.autoRangeMode,
                    capillaryReadings = input.capillaries, context = calcContext,
                    activeSensorSn = params.activeSensorSn
                )
                ProcessedGlucose(instant, processed.value.toDouble(), processed.calibratedValue.toDouble())
            }

            val startInstant = params.start.atStartOfDay(zone).toInstant()
            val endInstant = params.end.plusDays(1).atStartOfDay(zone).toInstant()

            val selectedRangeGlucose = processedGlucose.filter {
                !it.instant.isBefore(startInstant) && !it.instant.isAfter(endInstant)
            }
            val selectedRangeDoses = input.doses.filter { d ->
                if (d.isDeleted) return@filter false
                val instant = TimestampParser.parseFlexibleInstant(d.timestamp) ?: return@filter false
                !instant.isBefore(startInstant) && !instant.isAfter(endInstant)
            }

            val daysCount = (ChronoUnit.DAYS.between(params.start, params.end) + 1).toInt()

            val multiPeriodCv = MultiPeriodCv(
                cv7d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 7),
                cv14d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 14),
                cv30d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 30),
                cv90d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 90),
                rawCv7d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 7, useOffset = false),
                rawCv14d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 14, useOffset = false),
                rawCv30d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 30, useOffset = false),
                rawCv90d = ReportCalculator.calculateCvForPeriod(processedGlucose, endInstant, 90, useOffset = false)
            )

            FullReportData(
                metrics = ReportCalculator.calculateMetrics(selectedRangeGlucose, selectedRangeDoses, daysCount, useOffset = true),
                rawMetrics = ReportCalculator.calculateMetrics(selectedRangeGlucose, selectedRangeDoses, daysCount, useOffset = false),
                agp = ReportCalculator.calculateAgp(selectedRangeGlucose, selectedRangeDoses, daysCount, zone, useOffset = true),
                rawAgp = ReportCalculator.calculateAgp(selectedRangeGlucose, selectedRangeDoses, daysCount, zone, useOffset = false),
                dailySummaries = ReportCalculator.calculateDailySummaries(selectedRangeGlucose, selectedRangeDoses, zone),
                multiPeriodCv = multiPeriodCv
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val reportMetrics: StateFlow<ReportMetrics?> = reportData.map { it?.metrics }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val rawReportMetrics: StateFlow<ReportMetrics?> = reportData.map { it?.rawMetrics }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val agpData: StateFlow<List<AgpPoint>> = reportData.map { it?.agp ?: emptyList() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val rawAgpData: StateFlow<List<AgpPoint>> = reportData.map { it?.rawAgp ?: emptyList() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val dailySummaries: StateFlow<List<DailySummary>> = reportData.map { it?.dailySummaries ?: emptyList() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val multiPeriodCv: StateFlow<MultiPeriodCv> = reportData.map { it?.multiPeriodCv ?: MultiPeriodCv() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MultiPeriodCv())

    fun setRange(range: ReportRange) {
        val today = LocalDate.now()
        _endDate.value = today
        _startDate.value = today.minusDays((range.days - 1).coerceAtLeast(0).toLong())
    }

    fun setCustomRange(start: LocalDate, end: LocalDate) {
        _startDate.value = start
        _endDate.value = end
    }

    fun setUseOffsetValues(useOffset: Boolean) {
        _useOffsetValues.value = useOffset
    }

    fun setLayout(layout: ReportLayout) {
        _selectedLayout.value = layout
    }

    fun setCompareRawAndCalibrated(compare: Boolean) {
        _compareRawAndCalibrated.value = compare
    }

    fun setGenerating(generating: Boolean) {
        _isGenerating.value = generating
    }

    fun setPreviewFile(file: File?) {
        _previewFile.value = file
    }

    fun setShowPdfViewer(show: Boolean) {
        _showPdfViewer.value = show
    }

    suspend fun getDailyDetailData(summary: DailySummary, useOffset: Boolean): DailyDetailData =
        kotlinx.coroutines.withContext(Dispatchers.Default) {
            val zone = ZoneId.systemDefault()
            val doses = preferenceManager.insulinDoses.first()
            val dayStart = summary.date.atStartOfDay(zone).toInstant()
            val dayEnd = summary.date.plusDays(1).atStartOfDay(zone).toInstant()
            // Include doses from 6 hours prior so IOB carried over from the night before is accurate
            val iobLookbackStart = dayStart.minusSeconds(6 * 3600)

            val hourBuckets = Array(24) { mutableListOf<Double>() }
            val allValues = mutableListOf<Double>()
            for (g in summary.glucose) {
                val instant = TimestampParser.parseMeasurementInstant(g) ?: continue
                val valMg = if (useOffset) g.calibratedValue.toDouble() else g.valueInMgPerDl.toDouble()
                val hr = instant.atZone(zone).hour
                hourBuckets[hr].add(valMg)
                allValues.add(valMg)
            }

            val avgGlucose = if (allValues.isNotEmpty()) allValues.average() else 0.0
            val inRangeCount = allValues.count { it in 70.0..180.0 }
            val tirPercent = if (allValues.isNotEmpty()) ((inRangeCount * 100.0) / allValues.size).toInt() else 0

            val hourlyRapid = DoubleArray(24)
            var correctionCount = 0
            val relevantDoses = doses.filter { d ->
                !d.isDeleted && d.type == InsulinType.RAPID && run {
                    val inst = TimestampParser.parseFlexibleInstant(d.timestamp)
                    inst != null && !inst.isBefore(iobLookbackStart) && inst.isBefore(dayEnd)
                }
            }

            for (d in relevantDoses) {
                val inst = TimestampParser.parseFlexibleInstant(d.timestamp) ?: continue
                if (!inst.isBefore(dayStart) && inst.isBefore(dayEnd)) {
                    val hr = inst.atZone(zone).hour
                    hourlyRapid[hr] += d.units
                    if ((d.carbs ?: 0.0) <= 0.0) {
                        correctionCount++
                    }
                }
            }

            val hourlyPoints = (0..23).map { hr ->
                val checkInstant = summary.date.atTime(hr, 30).atZone(zone).toInstant()
                var iobSum = 0.0
                for (d in relevantDoses) {
                    val inst = TimestampParser.parseFlexibleInstant(d.timestamp) ?: continue
                    if (!checkInstant.isBefore(inst)) {
                        iobSum += InsulinProcessor.calculateIOB(d, checkInstant)
                    }
                }
                DailyHourlyPoint(
                    hour = hr,
                    avgGlucose = if (hourBuckets[hr].isNotEmpty()) hourBuckets[hr].average() else null,
                    rapidInjectedU = hourlyRapid[hr],
                    iobActiveU = iobSum
                )
            }

            DailyDetailData(
                date = summary.date,
                avgGlucose = avgGlucose,
                tirPercent = tirPercent,
                rapidTotalU = summary.bolus,
                basalTotalU = summary.basal,
                correctionCount = correctionCount,
                hourlyPoints = hourlyPoints
            )
        }

    suspend fun exportClinicalFile(context: Context, isJson: Boolean): File? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val (allGlucose, allDoses) = windowedData.first()
        val zone = ZoneId.systemDefault()
        val startInstant = _startDate.value.atStartOfDay(zone).toInstant()
        val endInstant = _endDate.value.plusDays(1).atStartOfDay(zone).toInstant()
        val glucose = allGlucose.filter { m ->
            val inst = TimestampParser.parseMeasurementInstant(m)
            inst != null && !inst.isBefore(startInstant) && !inst.isAfter(endInstant)
        }
        val doses = allDoses.filter { d ->
            !d.isDeleted && run {
                val inst = TimestampParser.parseFlexibleInstant(d.timestamp)
                inst != null && !inst.isBefore(startInstant) && !inst.isAfter(endInstant)
            }
        }
        val capillaries = preferenceManager.capillaryReadings.first()
        val sensorLogs = preferenceManager.sensorLogs.first()
        val currentMetrics = reportData.value?.metrics
        val content = if (isJson) {
            com.tonio.libre2clock.util.ClinicalExporter.generateClinicalJson(
                glucose = glucose,
                doses = doses,
                capillaries = capillaries,
                sensorLogs = sensorLogs,
                metrics = currentMetrics
            )
        } else {
            com.tonio.libre2clock.util.ClinicalExporter.generateCsv(
                glucose = glucose,
                doses = doses,
                capillaries = capillaries
            )
        }
        val ext = if (isJson) "json" else "csv"
        val fileName = "libre2clock_${_startDate.value}_${_endDate.value}.$ext"
        com.tonio.libre2clock.util.ClinicalExporter.writeReportFile(context, fileName, content)
    }

    private data class ReportInput(
        val glucose: List<GlucoseMeasurement>, val doses: List<InsulinDose>,
        val offset: Int, val ranges: List<GlucoseOffsetRange>,
        val autoAdjust: Boolean, val capillaries: List<CapillaryMeasurement>
    )

    private data class ReportParams(
        val autoRangeMode: AutoRangeOffsetMode, val retentionDays: Int,
        val start: LocalDate, val end: LocalDate, val activeSensorSn: String? = null,
        val sensorLogs: List<SensorLog> = emptyList()
    )
}
