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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.ui.dashboard.InteractiveTrendGraph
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
    
    var showDatePicker by remember { mutableStateOf<DatePickerType?>(null) }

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
                val activeAgp = if (useOffset) agpData else (rawAgpData ?: agpData)
                val compareAgp = if (useOffset) rawAgpData else agpData

                activeMetrics?.let { m ->
                    GlucoseStatsSection(
                        metrics = m,
                        compareMetrics = compareMetrics,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        useOffset = useOffset
                    )
                    CvVariabilityCard(
                        multiPeriodCv = multiPeriodCv,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        useOffset = useOffset
                    )
                    InsulinStatsSection(m)
                }

                if (activeAgp.isNotEmpty()) {
                    AgpChartComponent(
                        agpData = activeAgp,
                        rawAgpData = compareAgp,
                        compareRawAndCalibrated = compareRawAndCalibrated
                    )
                    HourlyBlocksSummary(agpPoints = activeAgp)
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
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text(stringResource(labelRes), maxLines = 1, style = MaterialTheme.typography.labelSmall)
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
    useOffset: Boolean = true
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = stringResource(R.string.report_glucose_summary), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            
            val comp = if (compareRawAndCalibrated) compareMetrics else null
            val rawTag = if (useOffset) "raw" else "cal"

            MetricRow(
                stringResource(R.string.report_avg_glucose),
                if (comp != null) "%.0f mg/dL (%.0f %s)".format(metrics.avgGlucose, comp.avgGlucose, rawTag)
                else "%.0f mg/dL".format(metrics.avgGlucose)
            )
            MetricRow(
                stringResource(R.string.report_gmi),
                if (comp != null) "%.1f %% (%.1f %%)".format(metrics.gmi, comp.gmi)
                else "%.1f %%".format(metrics.gmi)
            )
            MetricRow(
                stringResource(R.string.report_gri),
                if (comp != null) java.lang.String.format(java.util.Locale.US, "%.0f / 100 (Zona %s) | %.0f (Zona %s)", metrics.gri, metrics.griZone, comp.gri, comp.griZone)
                else java.lang.String.format(java.util.Locale.US, "%.0f / 100 (Zona %s)", metrics.gri, metrics.griZone)
            )
            MetricRow(
                stringResource(R.string.report_variability_cv),
                if (comp != null) "%.1f %% (%.1f %%)".format(metrics.cv, comp.cv)
                else "%.1f %%".format(metrics.cv)
            )
            MetricRow(
                stringResource(R.string.report_std_dev),
                if (comp != null) "%.1f mg/dL (%.1f mg/dL)".format(metrics.stdDev, comp.stdDev)
                else "%.1f mg/dL".format(metrics.stdDev)
            )
            MetricRow(
                stringResource(R.string.report_active_sensor),
                "%.1f %%".format(metrics.activeSensorPercent)
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            TirBarAdvanced(metrics)

            Spacer(modifier = Modifier.height(16.dp))
            ClinicalTargetsSection(metrics.targetsStatus)

            Spacer(modifier = Modifier.height(16.dp))
            GlycemicEpisodesSection(metrics.episodes)
        }
    }
}

@Composable
private fun GlycemicEpisodesSection(episodes: GlycemicEpisodesSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.report_episodes_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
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
private fun ClinicalTargetsSection(targets: AgpTargetsStatus) {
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
                modifier = Modifier.weight(1f)
            )
            TargetChip(
                label = "TBR < 4%",
                isMet = targets.isTbrMet,
                modifier = Modifier.weight(1f)
            )
            TargetChip(
                label = "CV < 36%",
                isMet = targets.isCvMet,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TargetChip(label: String, isMet: Boolean, modifier: Modifier = Modifier) {
    val containerColor = if (isMet) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
    val contentColor = if (isMet) Color(0xFF2E7D32) else Color(0xFFC62828)
    val statusText = if (isMet) "✓" else "!"

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = contentColor)
            Text(text = statusText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = contentColor)
        }
    }
}

@Composable
private fun InsulinStatsSection(metrics: ReportMetrics) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.report_insulin_stats),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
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
private fun HourlyBlocksSummary(agpPoints: List<AgpPoint>) {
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
                    modifier = Modifier.padding(10.dp),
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
                        text = if (avgG > 0) "%.0f mg/dL".format(avgG) else "--",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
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

@Composable
private fun MetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
    }
}

private fun formatHoursMinutes(hours: Double): String {
    val totalMinutes = (hours * 60).toInt()
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

@Composable
private fun TirBarAdvanced(m: ReportMetrics) {
    val tirAnim by animateFloatAsState(targetValue = m.tir.toFloat(), animationSpec = tween(1000), label = "tir")
    val tbrLowAnim by animateFloatAsState(targetValue = m.tbrLow.toFloat(), animationSpec = tween(1000), label = "tbr_low")
    val tbrVLowAnim by animateFloatAsState(targetValue = m.tbrVLow.toFloat(), animationSpec = tween(1000), label = "tbr_vlow")
    val tarHighAnim by animateFloatAsState(targetValue = m.tarHigh.toFloat(), animationSpec = tween(1000), label = "tar_high")
    val tarVHighAnim by animateFloatAsState(targetValue = m.tarVHigh.toFloat(), animationSpec = tween(1000), label = "tar_vhigh")

    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = stringResource(R.string.report_time_in_range_label), style = MaterialTheme.typography.labelSmall)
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
    useOffset: Boolean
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
                Text(
                    text = stringResource(R.string.report_cv_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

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