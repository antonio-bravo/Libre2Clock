package com.tonio.libre2clock.ui.report

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import com.tonio.libre2clock.ui.icons.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.ui.dashboard.InteractiveTrendGraph
import com.tonio.libre2clock.util.GlucoseUnitConverter
import com.tonio.libre2clock.util.PdfReportGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// OPTIMIZACIÓN: Colores como constantes para evitar asignaciones en cada recomposición/animación
private val ColorTir = Color(0xFF4CAF50)
private val ColorTbrLow = Color.Red
private val ColorTbrVLow = Color(0xFF8B0000)
private val ColorTarHigh = Color(0xFFFFA500)
private val ColorTarVHigh = Color(0xFFFF4500)
private val ColorBgBar = Color.LightGray.copy(alpha = 0.2f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    val startDate by viewModel.startDate.collectAsStateWithLifecycle()
    val endDate by viewModel.endDate.collectAsStateWithLifecycle()
    val useOffset by viewModel.useOffsetValues.collectAsStateWithLifecycle()
    val metrics by viewModel.reportMetrics.collectAsStateWithLifecycle()
    val rawMetrics by viewModel.rawReportMetrics.collectAsStateWithLifecycle()
    val agpData by viewModel.agpData.collectAsStateWithLifecycle()
    val rawAgpData by viewModel.rawAgpData.collectAsStateWithLifecycle()
    val dailySummaries by viewModel.dailySummaries.collectAsStateWithLifecycle()
    val multiPeriodCv by viewModel.multiPeriodCv.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val previewFile by viewModel.previewFile.collectAsStateWithLifecycle()
    val showPdfViewer by viewModel.showPdfViewer.collectAsStateWithLifecycle()
    val selectedLayout by viewModel.selectedLayout.collectAsStateWithLifecycle()
    val compareRawAndCalibrated by viewModel.compareRawAndCalibrated.collectAsStateWithLifecycle()
    val glucoseUnit by viewModel.glucoseUnit.collectAsStateWithLifecycle()
    
    var showDatePicker by remember { mutableStateOf<DatePickerType?>(null) }
    var activeMetricHelp by remember { mutableStateOf<ReportMetricHelp?>(null) }
    var showFullLegend by remember { mutableStateOf(false) }
    var showAdvancedDailyLog by remember { mutableStateOf(false) }
    var selectedDayDetail by remember { mutableStateOf<DailyDetailData?>(null) }

    val reportFailedMsg = stringResource(R.string.report_failed_generate)
    val shareReportTitle = stringResource(R.string.report_share_chooser)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.report_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !isGenerating && metrics != null,
                        onClick = {
                            scope.launch {
                                viewModel.setGenerating(true)
                                val m = metrics ?: return@launch
                                
                                val file = withContext(Dispatchers.IO) {
                                    PdfReportGenerator.generateFullReport(
                                        context = context,
                                        metrics = m,
                                        rawMetrics = rawMetrics,
                                        agpData = agpData,
                                        rawAgpData = rawAgpData,
                                        dailySummaries = dailySummaries,
                                        startDate = startDate,
                                        endDate = endDate,
                                        useOffset = useOffset,
                                        layout = selectedLayout,
                                        compareRawAndCalibrated = compareRawAndCalibrated
                                    )
                                }
                                
                                viewModel.setGenerating(false)
                                if (file != null) {
                                    viewModel.setPreviewFile(file)
                                    viewModel.setShowPdfViewer(true)
                                } else {
                                    Toast.makeText(context, reportFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.report_view_pdf))
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                PresetsSelector(onSelect = viewModel::setRange)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DateDisplay(
                            label = stringResource(R.string.report_start_date),
                            date = startDate,
                            onClick = { showDatePicker = DatePickerType.START },
                            modifier = Modifier.weight(1f)
                        )
                        DateDisplay(
                            label = stringResource(R.string.report_end_date),
                            date = endDate,
                            onClick = { showDatePicker = DatePickerType.END },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = if (useOffset) stringResource(R.string.report_using_calibrated) else stringResource(R.string.report_using_raw))
                    Switch(checked = useOffset, onCheckedChange = viewModel::setUseOffsetValues)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = stringResource(R.string.report_compare_raw_calibrated),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.report_compare_raw_calibrated_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = compareRawAndCalibrated,
                        onCheckedChange = viewModel::setCompareRawAndCalibrated
                    )
                }

                LayoutSelector(selected = selectedLayout, onSelect = viewModel::setLayout)

                val exportChooserTitle = stringResource(R.string.report_export_chooser)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !isGenerating && metrics != null,
                        onClick = {
                            scope.launch {
                                viewModel.setGenerating(true)
                                val file = viewModel.exportClinicalFile(context, isJson = false)
                                viewModel.setGenerating(false)
                                if (file != null) {
                                    shareClinicalFile(context, file, "text/csv", exportChooserTitle)
                                } else {
                                    Toast.makeText(context, reportFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.report_export_csv))
                    }
                    OutlinedButton(
                        enabled = !isGenerating && metrics != null,
                        onClick = {
                            scope.launch {
                                viewModel.setGenerating(true)
                                val file = viewModel.exportClinicalFile(context, isJson = true)
                                viewModel.setGenerating(false)
                                if (file != null) {
                                    shareClinicalFile(context, file, "application/json", exportChooserTitle)
                                } else {
                                    Toast.makeText(context, reportFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.report_export_json))
                    }
                }

                val activeMetrics = if (useOffset) metrics else (rawMetrics ?: metrics)
                val compareMetrics = if (useOffset) rawMetrics else metrics
                val activeAgp = if (useOffset) agpData else rawAgpData
                val compareAgp = if (useOffset) rawAgpData else agpData

                activeMetrics?.let { m ->
                    GlucoseStatsSection(
                        metrics = m,
                        compareMetrics = compareMetrics,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        useOffset = useOffset,
                        glucoseUnit = glucoseUnit,
                        onMetricHelpClick = { activeMetricHelp = it },
                        onOpenLegendClick = { showFullLegend = true }
                    )
                    CvVariabilityCard(
                        multiPeriodCv = multiPeriodCv,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        useOffset = useOffset,
                        onInfoClick = { activeMetricHelp = ReportMetricHelp.CV }
                    )
                    InsulinStatsSection(
                        metrics = m,
                        onInfoClick = { activeMetricHelp = ReportMetricHelp.INSULIN }
                    )
                }

                if (activeAgp.isNotEmpty()) {
                    AgpChartComponent(
                        agpData = activeAgp,
                        rawAgpData = compareAgp,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        glucoseUnit = glucoseUnit
                    )
                    HourlyBlocksSummary(agpPoints = activeAgp, glucoseUnit = glucoseUnit)
                }

                FilledTonalButton(
                    onClick = { showAdvancedDailyLog = !showAdvancedDailyLog },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.DateRange,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.report_advanced_daily_button, dailySummaries.size),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = if (showAdvancedDailyLog) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null
                    )
                }

                if (showAdvancedDailyLog) {
                    DetailedDailyLogSection(
                        dailySummaries = dailySummaries,
                        useOffset = useOffset,
                        glucoseUnit = glucoseUnit,
                        onDayClick = { summary ->
                            scope.launch {
                                selectedDayDetail = viewModel.getDailyDetailData(summary, useOffset)
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
            
            if (isGenerating) {
                GenerationLoadingDialog()
            }

            if (showPdfViewer && previewFile != null) {
                PdfViewerDialog(
                    pdfFile = previewFile!!,
                    onDismiss = { viewModel.setShowPdfViewer(false) }
                )
            }

            // OPTIMIZACIÓN: Diálogo de fecha unificado y limpio
            showDatePicker?.let { type ->
                val initialDate = if (type == DatePickerType.START) startDate else endDate
                val datePickerState = rememberDatePickerState(
                    initialSelectedDateMillis = initialDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                )
                
                DatePickerDialog(
                    onDismissRequest = { showDatePicker = null },
                    confirmButton = {
                        TextButton(onClick = {
                            datePickerState.selectedDateMillis?.let { millis ->
                                val selectedDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                                if (type == DatePickerType.START) {
                                    viewModel.setCustomRange(selectedDate, endDate)
                                } else {
                                    viewModel.setCustomRange(startDate, selectedDate)
                                }
                            }
                            showDatePicker = null
                        }) { Text(stringResource(android.R.string.ok)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDatePicker = null }) { 
                            Text(stringResource(android.R.string.cancel)) 
                        }
                    }
                ) {
                    DatePicker(state = datePickerState)
                }
            }

            activeMetricHelp?.let { help ->
                MetricHelpDialog(
                    help = help,
                    onDismiss = { activeMetricHelp = null }
                )
            }

            if (showFullLegend) {
                FullMetricsLegendDialog(
                    onDismiss = { showFullLegend = false },
                    onSelectMetric = {
                        showFullLegend = false
                        activeMetricHelp = it
                    }
                )
            }

            selectedDayDetail?.let { detail ->
                DayDetailAnalysisDialog(
                    detail = detail,
                    glucoseUnit = glucoseUnit,
                    onDismiss = { selectedDayDetail = null }
                )
            }
        }
    }
}

// Enum auxiliar para manejar qué fecha se está editando
private enum class DatePickerType { START, END }

@Composable
private fun GenerationLoadingDialog() {
    Dialog(onDismissRequest = {}) {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(16.dp))
                Text(stringResource(R.string.report_generating), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.report_generating_wait), 
                    style = MaterialTheme.typography.labelSmall, 
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
private fun PresetsSelector(onSelect: (ReportRange) -> Unit) {
    Column {
        Text(text = stringResource(R.string.report_presets_label), style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ReportRange.entries.forEach { range ->
                val labelRes = when (range) {
                    ReportRange.ONE_DAY -> R.string.report_range_1d
                    ReportRange.SEVEN_DAYS -> R.string.report_range_7d
                    ReportRange.FIFTEEN_DAYS -> R.string.report_range_15d
                    ReportRange.THIRTY_DAYS -> R.string.report_range_30d
                    ReportRange.NINETY_DAYS -> R.string.report_range_90d
                }
                OutlinedButton(
                    onClick = { onSelect(range) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
                ) {
                    Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun DateDisplay(label: String, date: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clickable { onClick() }) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            text = date.toString(),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun LayoutSelector(selected: ReportLayout, onSelect: (ReportLayout) -> Unit) {
    Column {
        Text(text = stringResource(R.string.report_type_label), style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LayoutButton(ReportLayout.SNAPSHOT, stringResource(R.string.report_layout_snapshot), selected == ReportLayout.SNAPSHOT, onSelect, Modifier.weight(1f))
            LayoutButton(ReportLayout.DAILY_LOG, stringResource(R.string.report_layout_daily), selected == ReportLayout.DAILY_LOG, onSelect, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LayoutButton(ReportLayout.FULL, stringResource(R.string.report_layout_full), selected == ReportLayout.FULL, onSelect, Modifier.weight(1f))
            LayoutButton(ReportLayout.AGP_COMPLETE, stringResource(R.string.report_layout_agp_complete), selected == ReportLayout.AGP_COMPLETE, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LayoutButton(layout: ReportLayout, label: String, isSelected: Boolean, onSelect: (ReportLayout) -> Unit, modifier: Modifier) {
    FilterChip(
        selected = isSelected,
        onClick = { onSelect(layout) },
        label = { Text(label, maxLines = 1) },
        modifier = modifier
    )
}

@Composable
private fun GlucoseStatsSection(
    metrics: ReportMetrics,
    compareMetrics: ReportMetrics? = null,
    compareRawAndCalibrated: Boolean = false,
    useOffset: Boolean = true,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onMetricHelpClick: (ReportMetricHelp) -> Unit,
    onOpenLegendClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.report_glucose_summary),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                FilledTonalButton(
                    onClick = onOpenLegendClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.report_legend_button),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            Text(
                text = stringResource(R.string.report_legend_tap_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            val comp = if (compareRawAndCalibrated) compareMetrics else null
            val rawTag = if (useOffset) "raw" else "cal"
            val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)

            MetricRow(
                label = stringResource(R.string.report_avg_glucose),
                value = if (comp != null) {
                    "${GlucoseUnitConverter.formatDouble(metrics.avgGlucose, glucoseUnit, 1, 0)} $uLabel (${GlucoseUnitConverter.formatDouble(comp.avgGlucose, glucoseUnit, 1, 0)} $rawTag)"
                } else {
                    "${GlucoseUnitConverter.formatDouble(metrics.avgGlucose, glucoseUnit, 1, 0)} $uLabel"
                },
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.AVG_GLUCOSE) }
            )
            MetricRow(
                label = stringResource(R.string.report_gmi),
                value = if (comp != null) "%.1f %% (%.1f %%)".format(metrics.gmi, comp.gmi)
                else "%.1f %%".format(metrics.gmi),
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.GMI) }
            )
            MetricRow(
                label = stringResource(R.string.report_gri),
                value = if (comp != null) java.lang.String.format(java.util.Locale.US, "%.0f / 100 (Zona %s) | %.0f (Zona %s)", metrics.gri, metrics.griZone, comp.gri, comp.griZone)
                else java.lang.String.format(java.util.Locale.US, "%.0f / 100 (Zona %s)", metrics.gri, metrics.griZone),
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.GRI) }
            )
            MetricRow(
                label = stringResource(R.string.report_variability_cv),
                value = if (comp != null) "%.1f %% (%.1f %%)".format(metrics.cv, comp.cv)
                else "%.1f %%".format(metrics.cv),
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.CV) }
            )
            MetricRow(
                label = stringResource(R.string.report_std_dev),
                value = if (comp != null) {
                    "${GlucoseUnitConverter.formatDouble(metrics.stdDev, glucoseUnit, 2, 1)} (${GlucoseUnitConverter.formatDouble(comp.stdDev, glucoseUnit, 2, 1)}) $uLabel"
                } else {
                    "${GlucoseUnitConverter.formatDouble(metrics.stdDev, glucoseUnit, 2, 1)} $uLabel"
                },
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.SD) }
            )
            MetricRow(
                label = stringResource(R.string.report_active_sensor),
                value = "%.1f %%".format(metrics.activeSensorPercent),
                onInfoClick = { onMetricHelpClick(ReportMetricHelp.ACTIVE_SENSOR) }
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            TirBarAdvanced(metrics, onInfoClick = { onMetricHelpClick(ReportMetricHelp.TIR) })

            Spacer(modifier = Modifier.height(16.dp))
            ClinicalTargetsSection(metrics.targetsStatus, onMetricHelpClick = onMetricHelpClick)

            Spacer(modifier = Modifier.height(16.dp))
            GlycemicEpisodesSection(metrics.episodes, onInfoClick = { onMetricHelpClick(ReportMetricHelp.EPISODES) })
        }
    }
}

@Composable
private fun GlycemicEpisodesSection(
    episodes: GlycemicEpisodesSummary,
    onInfoClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onInfoClick)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.report_episodes_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            )
        }
        MetricRow(
            stringResource(R.string.report_episodes_hypo_l1),
            "${episodes.hypoLevel1Count}" + if (episodes.hypoLevel1Count > 0) " (media %.0f min)".format(java.util.Locale.US, episodes.hypoLevel1AvgMinutes) else ""
        )
        MetricRow(
            stringResource(R.string.report_episodes_hypo_l2),
            "${episodes.hypoLevel2Count}" + if (episodes.hypoLevel2Count > 0) " (media %.0f min)".format(java.util.Locale.US, episodes.hypoLevel2AvgMinutes) else ""
        )
        MetricRow(
            stringResource(R.string.report_episodes_hyper),
            "${episodes.hyperCount}" + if (episodes.hyperCount > 0) " (media %.0f min)".format(java.util.Locale.US, episodes.hyperAvgMinutes) else ""
        )
        MetricRow(
            stringResource(R.string.report_episodes_hyper_severe),
            "${episodes.hyperSevereCount}"
        )
        episodes.mostFrequentHypoHour?.let { hr ->
            Text(
                text = stringResource(R.string.report_episodes_typical_hour, hr),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ClinicalTargetsSection(
    targets: AgpTargetsStatus,
    onMetricHelpClick: (ReportMetricHelp) -> Unit
) {
    Column {
        Text(
            text = stringResource(R.string.report_clinical_targets),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TargetChip(
                label = "TIR > 70%",
                isMet = targets.isTirMet,
                onClick = { onMetricHelpClick(ReportMetricHelp.TIR) },
                modifier = Modifier.weight(1f)
            )
            TargetChip(
                label = "TBR < 4%",
                isMet = targets.isTbrMet,
                onClick = { onMetricHelpClick(ReportMetricHelp.TIR) },
                modifier = Modifier.weight(1f)
            )
            TargetChip(
                label = "CV < 36%",
                isMet = targets.isCvMet,
                onClick = { onMetricHelpClick(ReportMetricHelp.CV) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TargetChip(
    label: String,
    isMet: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isMet) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
    val contentColor = if (isMet) Color(0xFF2E7D32) else Color(0xFFC62828)
    val statusText = if (isMet) "✓" else "!"

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(text = statusText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = contentColor)
        }
    }
}

@Composable
private fun InsulinStatsSection(
    metrics: ReportMetrics,
    onInfoClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onInfoClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.report_insulin_stats),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            MetricRow(
                stringResource(R.string.report_avg_tdi),
                "%.1f U".format(metrics.avgTdi)
            )
            MetricRow(
                stringResource(R.string.report_rapid_avg),
                "%.1f U (%.0f%%)".format(metrics.avgTdi * (metrics.bolusPercentage / 100.0), metrics.bolusPercentage)
            )
            MetricRow(
                stringResource(R.string.report_slow_avg),
                "%.1f U (%.0f%%)".format(metrics.avgTdi * (metrics.basalPercentage / 100.0), metrics.basalPercentage)
            )
            MetricRow(
                stringResource(R.string.report_basal_bolus),
                "%.0f%% / %.0f%%".format(metrics.basalPercentage, metrics.bolusPercentage)
            )
        }
    }
}

@Composable
private fun HourlyBlocksSummary(agpPoints: List<AgpPoint>, glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            Triple(stringResource(R.string.report_block_overnight), "00:00–06:00", 0..5 to Color(0xFF4FC3F7)),
            Triple(stringResource(R.string.report_block_morning), "06:00–12:00", 6..11 to Color(0xFFFFD54F)),
            Triple(stringResource(R.string.report_block_afternoon), "12:00–18:00", 12..17 to Color(0xFFFF8A65)),
            Triple(stringResource(R.string.report_block_evening), "18:00–00:00", 18..23 to Color(0xFFBA68C8))
        ).forEach { (blockTitle, hrLabel, hrData) ->
            val (hrRange, accentColor) = hrData
            val slice = agpPoints.filter { it.hour in hrRange }
            val avgG = slice.mapNotNull { it.avgGlucose.takeIf { g -> g > 0 } }.let { if (it.isNotEmpty()) it.average() else 0.0 }
            val sumRapid = slice.sumOf { it.avgRapidU }

            Surface(
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = blockTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = hrLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (avgG > 0) "${GlucoseUnitConverter.formatDouble(avgG, glucoseUnit, 1, 0)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}" else "--",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = "%.1f U".format(sumRapid),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF00ACC1),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetricRow(
    label: String,
    value: String,
    onInfoClick: (() -> Unit)? = null
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onInfoClick != null) Modifier.clickable(onClick = onInfoClick) else Modifier)
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier.padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium
            )
            if (onInfoClick != null) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End
        )
    }
}

private fun formatHoursMinutes(hours: Double): String {
    val totalMinutes = (hours * 60).toInt()
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

@Composable
private fun TirBarAdvanced(
    m: ReportMetrics,
    onInfoClick: () -> Unit
) {
    val tirAnim by animateFloatAsState(targetValue = m.tir.toFloat(), animationSpec = tween(1000), label = "tir")
    val tbrLowAnim by animateFloatAsState(targetValue = m.tbrLow.toFloat(), animationSpec = tween(1000), label = "tbr_low")
    val tbrVLowAnim by animateFloatAsState(targetValue = m.tbrVLow.toFloat(), animationSpec = tween(1000), label = "tbr_vlow")
    val tarHighAnim by animateFloatAsState(targetValue = m.tarHigh.toFloat(), animationSpec = tween(1000), label = "tar_high")
    val tarVHighAnim by animateFloatAsState(targetValue = m.tarVHigh.toFloat(), animationSpec = tween(1000), label = "tar_vhigh")

    Column(modifier = Modifier.clickable(onClick = onInfoClick)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Text(text = stringResource(R.string.report_time_in_range_label), style = MaterialTheme.typography.labelSmall)
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                )
            }
            Text(
                text = "%.0f%% (%s/día)".format(m.tir, formatHoursMinutes(m.timeInRangesHours.tirHours)),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
        
        Row(modifier = Modifier.fillMaxWidth().height(12.dp).background(ColorBgBar)) {
            if (tbrVLowAnim > 0.1f) Box(Modifier.weight(tbrVLowAnim).fillMaxHeight().background(ColorTbrVLow))
            if (tbrLowAnim > 0.1f) Box(Modifier.weight(tbrLowAnim).fillMaxHeight().background(ColorTbrLow))
            if (tirAnim > 0.1f) Box(Modifier.weight(tirAnim).fillMaxHeight().background(ColorTir))
            if (tarHighAnim > 0.1f) Box(Modifier.weight(tarHighAnim).fillMaxHeight().background(ColorTarHigh))
            if (tarVHighAnim > 0.1f) Box(Modifier.weight(tarVHighAnim).fillMaxHeight().background(ColorTarVHigh))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "%s (%s)".format(
                    stringResource(R.string.report_low_percent, m.tbrLow + m.tbrVLow),
                    formatHoursMinutes(m.timeInRangesHours.tbrLowHours + m.timeInRangesHours.tbrVLowHours)
                ), 
                style = MaterialTheme.typography.labelSmall, 
                color = ColorTbrLow
            )
            Text(
                text = "%s (%s)".format(
                    stringResource(R.string.report_high_percent, m.tarHigh + m.tarVHigh),
                    formatHoursMinutes(m.timeInRangesHours.tarHighHours + m.timeInRangesHours.tarVHighHours)
                ), 
                style = MaterialTheme.typography.labelSmall, 
                color = ColorTarHigh
            )
        }
    }
}

@Composable
private fun CvVariabilityCard(
    multiPeriodCv: MultiPeriodCv,
    compareRawAndCalibrated: Boolean,
    useOffset: Boolean,
    onInfoClick: () -> Unit
) {
    val currentCv = if (useOffset) multiPeriodCv.cv30d else multiPeriodCv.rawCv30d
    val isStable = currentCv < 36.0 && currentCv > 0.0

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp).clickable(onClick = onInfoClick),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.report_cv_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isStable) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                ) {
                    Text(
                        text = if (isStable) stringResource(R.string.report_cv_stable) else stringResource(R.string.report_cv_unstable),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isStable) Color(0xFF2E7D32) else Color(0xFFC62828),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.report_cv_card_explanation),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.report_cv_target_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CvPeriodCell(
                    label = stringResource(R.string.report_cv_period_7d),
                    rawCv = multiPeriodCv.rawCv7d,
                    offsetCv = multiPeriodCv.cv7d,
                    compareRawAndCalibrated = compareRawAndCalibrated,
                    useOffset = useOffset,
                    modifier = Modifier.weight(1f)
                )
                CvPeriodCell(
                    label = stringResource(R.string.report_cv_period_14d),
                    rawCv = multiPeriodCv.rawCv14d,
                    offsetCv = multiPeriodCv.cv14d,
                    compareRawAndCalibrated = compareRawAndCalibrated,
                    useOffset = useOffset,
                    modifier = Modifier.weight(1f)
                )
                CvPeriodCell(
                    label = stringResource(R.string.report_cv_period_30d),
                    rawCv = multiPeriodCv.rawCv30d,
                    offsetCv = multiPeriodCv.cv30d,
                    compareRawAndCalibrated = compareRawAndCalibrated,
                    useOffset = useOffset,
                    modifier = Modifier.weight(1f)
                )
                CvPeriodCell(
                    label = stringResource(R.string.report_cv_period_90d),
                    rawCv = multiPeriodCv.rawCv90d,
                    offsetCv = multiPeriodCv.cv90d,
                    compareRawAndCalibrated = compareRawAndCalibrated,
                    useOffset = useOffset,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CvPeriodCell(
    label: String,
    rawCv: Double,
    offsetCv: Double,
    compareRawAndCalibrated: Boolean,
    useOffset: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryCv = if (useOffset) offsetCv else rawCv
    val secondaryCv = if (useOffset) rawCv else offsetCv

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))

            if (compareRawAndCalibrated) {
                Text(
                    text = "%.1f%%".format(primaryCv),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "(%.1f%%)".format(secondaryCv),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Text(
                    text = "%.1f%%".format(primaryCv),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private enum class ReportMetricHelp(
    val titleRes: Int,
    val whatRes: Int,
    val useRes: Int,
    val valuesRes: Int
) {
    AVG_GLUCOSE(
        R.string.report_avg_glucose,
        R.string.report_help_avg_glucose_what,
        R.string.report_help_avg_glucose_use,
        R.string.report_help_avg_glucose_values
    ),
    GMI(
        R.string.report_gmi,
        R.string.report_help_gmi_what,
        R.string.report_help_gmi_use,
        R.string.report_help_gmi_values
    ),
    GRI(
        R.string.report_gri,
        R.string.report_help_gri_what,
        R.string.report_help_gri_use,
        R.string.report_help_gri_values
    ),
    CV(
        R.string.report_variability_cv,
        R.string.report_help_cv_what,
        R.string.report_help_cv_use,
        R.string.report_help_cv_values
    ),
    SD(
        R.string.report_std_dev,
        R.string.report_help_sd_what,
        R.string.report_help_sd_use,
        R.string.report_help_sd_values
    ),
    ACTIVE_SENSOR(
        R.string.report_active_sensor,
        R.string.report_help_active_sensor_what,
        R.string.report_help_active_sensor_use,
        R.string.report_help_active_sensor_values
    ),
    TIR(
        R.string.report_time_in_range_label,
        R.string.report_help_tir_what,
        R.string.report_help_tir_use,
        R.string.report_help_tir_values
    ),
    EPISODES(
        R.string.report_episodes_title,
        R.string.report_help_episodes_what,
        R.string.report_help_episodes_use,
        R.string.report_help_episodes_values
    ),
    INSULIN(
        R.string.report_insulin_stats,
        R.string.report_help_insulin_what,
        R.string.report_help_insulin_use,
        R.string.report_help_insulin_values
    )
}

@Composable
private fun MetricHelpDialog(
    help: ReportMetricHelp,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(help.titleRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricHelpSection(
                    heading = stringResource(R.string.report_legend_what_is_it),
                    body = stringResource(help.whatRes)
                )
                MetricHelpSection(
                    heading = stringResource(R.string.report_legend_how_used),
                    body = stringResource(help.useRes)
                )
                MetricHelpSection(
                    heading = stringResource(R.string.report_legend_values),
                    body = stringResource(help.valuesRes),
                    highlight = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}

@Composable
private fun MetricHelpSection(
    heading: String,
    body: String,
    highlight: Boolean = false
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlight) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun FullMetricsLegendDialog(
    onDismiss: () -> Unit,
    onSelectMetric: (ReportMetricHelp) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.report_legend_dialog_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.report_legend_tap_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ReportMetricHelp.entries.forEach { metric ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectMetric(metric) },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(metric.titleRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = stringResource(metric.whatRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(metric.valuesRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}

@Composable
private fun DetailedDailyLogSection(
    dailySummaries: List<DailySummary>,
    useOffset: Boolean,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onDayClick: (DailySummary) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = stringResource(R.string.report_daily_log_title, dailySummaries.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.report_daily_log_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (dailySummaries.isEmpty()) {
                Text(
                    text = stringResource(R.string.report_daily_log_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                dailySummaries.forEach { summary ->
                    DailySummaryRowCard(
                        summary = summary,
                        useOffset = useOffset,
                        glucoseUnit = glucoseUnit,
                        onClick = { onDayClick(summary) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DailySummaryRowCard(
    summary: DailySummary,
    useOffset: Boolean,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onClick: () -> Unit
) {
    val stats = remember(summary, useOffset) {
        val values = summary.glucose.map { g ->
            if (useOffset) g.calibratedValue.toDouble()
            else g.valueInMgPerDl.toDouble()
        }
        val count = values.size
        val avg = if (count > 0) values.average() else 0.0
        val minG = values.minOrNull()?.toInt() ?: 0
        val maxG = values.maxOrNull()?.toInt() ?: 0
        val tirPct = if (count > 0) ((values.count { it in 70.0..180.0 } * 100.0) / count).toInt() else 0
        val tbrPct = if (count > 0) ((values.count { it < 70.0 } * 100.0) / count).toInt() else 0
        val tarPct = if (count > 0) (100 - tirPct - tbrPct).coerceAtLeast(0) else 0
        val cvPct = if (count > 1 && avg > 0.0) {
            val variance = values.sumOf { (it - avg) * (it - avg) } / count
            ((kotlin.math.sqrt(variance) / avg) * 100.0).toInt()
        } else 0
        Triple(Triple(avg, minG, maxG), Triple(tirPct, tbrPct, tarPct), Pair(count, cvPct))
    }
    val avg = stats.first.first
    val minG = stats.first.second
    val maxG = stats.first.third
    val tirPct = stats.second.first
    val tbrPct = stats.second.second
    val tarPct = stats.second.third
    val count = stats.third.first
    val cvPct = stats.third.second

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = summary.date.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.report_daily_log_view_day),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (count > 0) {
                        "${GlucoseUnitConverter.formatDouble(avg, glucoseUnit, 1, 0)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}  (${GlucoseUnitConverter.formatValue(minG, glucoseUnit)}–${GlucoseUnitConverter.formatValue(maxG, glucoseUnit)})"
                    } else "--",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "CV $cvPct%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (cvPct >= 36) Color(0xFFC62828) else MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "$tirPct%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2E7D32)
                    )
                    Text("/", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "$tbrPct%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFC62828)
                    )
                    Text("/", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "$tarPct%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEF6C00)
                    )
                }

                val carbsPart = if (summary.carbs > 0) " • %.0fg HC".format(summary.carbs) else ""
                Text(
                    text = "%.1fR / %.1fL = %.1f U%s".format(summary.bolus, summary.basal, summary.insulin, carbsPart),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetailAnalysisDialog(
    detail: DailyDetailData,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = stringResource(R.string.report_day_detail_title, detail.date.toString()),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.report_day_detail_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3
                ) {
                    DayDetailKpiCard(
                        label = stringResource(R.string.report_day_detail_avg_glucose),
                        value = "${GlucoseUnitConverter.formatDouble(detail.avgGlucose, glucoseUnit, 1, 0)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}",
                        valueColor = Color(0xFFFFA000),
                        modifier = Modifier.weight(1f)
                    )
                    DayDetailKpiCard(
                        label = stringResource(R.string.report_day_detail_tir),
                        value = "${detail.tirPercent}%",
                        valueColor = Color(0xFF2E7D32),
                        modifier = Modifier.weight(1f)
                    )
                    DayDetailKpiCard(
                        label = stringResource(R.string.report_day_detail_rapid),
                        value = "%.1f U".format(detail.rapidTotalU),
                        valueColor = Color(0xFF00ACC1),
                        modifier = Modifier.weight(1f)
                    )
                    DayDetailKpiCard(
                        label = stringResource(R.string.report_day_detail_basal),
                        value = "%.1f U".format(detail.basalTotalU),
                        valueColor = Color(0xFF8E24AA),
                        modifier = Modifier.weight(1f)
                    )
                    DayDetailKpiCard(
                        label = stringResource(R.string.report_day_detail_corrections),
                        value = "${detail.correctionCount}",
                        valueColor = Color(0xFFD81B60),
                        modifier = Modifier.weight(1f)
                    )
                }

                DayDetailHourlyChart(hourlyPoints = detail.hourlyPoints, glucoseUnit = glucoseUnit)
            }
        }
    }
}

@Composable
private fun DayDetailKpiCard(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetailHourlyChart(hourlyPoints: List<DailyHourlyPoint>, glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL) {
    val density = LocalDensity.current
    var selectedHour by remember { mutableStateOf<Int?>(null) }

    val glucoseColor = Color(0xFFFFA000)
    val iobColor = Color(0xFF9C27B0)
    val rapidColor = Color(0xFF00ACC1)

    val maxGlucoseData = hourlyPoints.mapNotNull { it.avgGlucose }.maxOrNull() ?: 250.0
    val yMaxGlucose = maxOf(300.0, ((maxGlucoseData + 40.0) / 50.0).toInt() * 50.0).toFloat()
    val yMinGlucose = 40f

    val maxInsulinData = maxOf(
        hourlyPoints.maxOfOrNull { it.rapidInjectedU } ?: 0.0,
        hourlyPoints.maxOfOrNull { it.iobActiveU } ?: 0.0
    )
    val yMaxInsulin = maxOf(16.0, kotlin.math.ceil(maxInsulinData / 4.0) * 4.0).toFloat()

    val yTextPaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.GRAY
            textSize = with(density) { 9.sp.toPx() }
            textAlign = android.graphics.Paint.Align.RIGHT
            isAntiAlias = true
        }
    }
    val yRightPaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#00ACC1")
            textSize = with(density) { 9.sp.toPx() }
            textAlign = android.graphics.Paint.Align.LEFT
            isAntiAlias = true
        }
    }
    val xTextPaint = remember(density) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.DKGRAY
            textSize = with(density) { 9.sp.toPx() }
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        selectedHour?.let { hr ->
            val pt = hourlyPoints.getOrNull(hr)
            if (pt != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "%02d:00 h".format(hr),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                        pt.avgGlucose?.let { g ->
                            Text(
                                text = "${GlucoseUnitConverter.formatDouble(g, glucoseUnit, 1, 0)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = glucoseColor
                            )
                        }
                        if (pt.rapidInjectedU > 0.0) {
                            Text(
                                text = "%.1f U".format(pt.rapidInjectedU),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = rapidColor
                            )
                        }
                        if (pt.iobActiveU > 0.05) {
                            Text(
                                text = "IOB: %.1f U".format(pt.iobActiveU),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = iobColor
                            )
                        }
                    }
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .pointerInput(hourlyPoints) {
                    detectTapGestures { offset ->
                        val leftPad = with(density) { 34.dp.toPx() }
                        val rightPad = with(density) { 28.dp.toPx() }
                        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                        val relX = (offset.x - leftPad).coerceIn(0f, chartW)
                        val hr = ((relX / chartW) * 23f).toInt().coerceIn(0, 23)
                        selectedHour = if (selectedHour == hr) null else hr
                    }
                }
        ) {
            val leftPad = 34.dp.toPx()
            val rightPad = 28.dp.toPx()
            val topPad = 12.dp.toPx()
            val bottomPad = 24.dp.toPx()
            val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

            fun xForHour(hr: Int): Float = leftPad + (hr / 23f) * chartW
            fun yForGlucose(mg: Float): Float {
                val clamped = mg.coerceIn(yMinGlucose, yMaxGlucose)
                return topPad + chartH * (1f - (clamped - yMinGlucose) / (yMaxGlucose - yMinGlucose))
            }
            fun yForInsulin(u: Float): Float {
                val clamped = u.coerceIn(0f, yMaxInsulin)
                return topPad + chartH * (1f - clamped / yMaxInsulin)
            }

            // Target range band (70 - 180)
            val y180 = yForGlucose(180f)
            val y70 = yForGlucose(70f)
            drawRect(
                color = Color(0xFF4CAF50).copy(alpha = 0.09f),
                topLeft = Offset(leftPad, y180),
                size = Size(chartW, (y70 - y180).coerceAtLeast(0f))
            )

            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
            drawLine(Color(0xFFFFA000).copy(alpha = 0.65f), Offset(leftPad, y180), Offset(leftPad + chartW, y180), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            drawLine(Color(0xFFE91E63).copy(alpha = 0.65f), Offset(leftPad, y70), Offset(leftPad + chartW, y70), strokeWidth = 1.dp.toPx(), pathEffect = dash)

            // Y axis labels (Glucose left, Insulin right)
            listOf(40, 105, 170, 235, yMaxGlucose.toInt()).forEach { gv ->
                val y = yForGlucose(gv.toFloat())
                drawLine(Color.Gray.copy(alpha = 0.15f), Offset(leftPad, y), Offset(leftPad + chartW, y), strokeWidth = 1.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText("$gv", leftPad - 4.dp.toPx(), y + 3.dp.toPx(), yTextPaint)
            }
            val insStep = (yMaxInsulin / 4f).toInt().coerceAtLeast(1)
            for (iv in 0..yMaxInsulin.toInt() step insStep) {
                val y = yForInsulin(iv.toFloat())
                drawContext.canvas.nativeCanvas.drawText("$iv", leftPad + chartW + 4.dp.toPx(), y + 3.dp.toPx(), yRightPaint)
            }

            // X axis labels
            listOf(1, 3, 5, 7, 9, 11, 13, 15, 17, 19, 21, 23).forEach { hr ->
                val x = xForHour(hr)
                drawContext.canvas.nativeCanvas.drawText("%02d".format(hr), x, size.height - 6.dp.toPx(), xTextPaint)
            }

            // Rapid insulin bars
            val barWidth = (chartW / 24f) * 0.58f
            hourlyPoints.forEach { pt ->
                if (pt.rapidInjectedU > 0.0) {
                    val cx = xForHour(pt.hour)
                    val topY = yForInsulin(pt.rapidInjectedU.toFloat())
                    val bottomY = topPad + chartH
                    drawRect(
                        color = rapidColor.copy(alpha = 0.78f),
                        topLeft = Offset(cx - barWidth / 2f, topY),
                        size = Size(barWidth, (bottomY - topY).coerceAtLeast(0f))
                    )
                }
            }

            // Active IOB dotted curve
            val iobPath = Path()
            var iobStarted = false
            hourlyPoints.forEach { pt ->
                val x = xForHour(pt.hour)
                val y = yForInsulin(pt.iobActiveU.toFloat())
                if (!iobStarted) {
                    iobPath.moveTo(x, y)
                    iobStarted = true
                } else {
                    iobPath.lineTo(x, y)
                }
            }
            if (iobStarted) {
                drawPath(
                    path = iobPath,
                    color = iobColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                        cap = StrokeCap.Round
                    )
                )
            }

            // Glucose curve + points
            val glucosePath = Path()
            var gStarted = false
            hourlyPoints.forEach { pt ->
                val g = pt.avgGlucose ?: return@forEach
                val x = xForHour(pt.hour)
                val y = yForGlucose(g.toFloat())
                if (!gStarted) {
                    glucosePath.moveTo(x, y)
                    gStarted = true
                } else {
                    glucosePath.lineTo(x, y)
                }
            }
            if (gStarted) {
                drawPath(
                    path = glucosePath,
                    color = glucoseColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            hourlyPoints.forEach { pt ->
                val g = pt.avgGlucose ?: return@forEach
                val x = xForHour(pt.hour)
                val y = yForGlucose(g.toFloat())
                drawCircle(color = glucoseColor, radius = 3.5.dp.toPx(), center = Offset(x, y))
            }

            // Selected hour vertical highlight
            selectedHour?.let { hr ->
                val x = xForHour(hr)
                drawLine(
                    color = Color.Gray.copy(alpha = 0.6f),
                    start = Offset(x, topPad),
                    end = Offset(x, topPad + chartH),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DayChartLegendItem(
                color = glucoseColor,
                label = if (glucoseUnit == GlucoseUnit.MG_DL) {
                    stringResource(R.string.report_day_detail_legend_glucose)
                } else {
                    "${stringResource(R.string.report_day_detail_legend_glucose).substringBefore(" (")} (${GlucoseUnitConverter.unitLabel(glucoseUnit)})"
                }
            )
            DayChartLegendItem(color = iobColor, label = stringResource(R.string.report_day_detail_legend_iob))
            DayChartLegendItem(color = rapidColor, label = stringResource(R.string.report_day_detail_legend_rapid))
        }
    }
}

@Composable
private fun DayChartLegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, shape = CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun shareClinicalFile(context: android.content.Context, file: File, mimeType: String, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}

private fun sharePdf(context: android.content.Context, file: File, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}