package com.tonio.libre2clock.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import com.tonio.libre2clock.ui.icons.Bolt
import com.tonio.libre2clock.ui.icons.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.AlarmSchedule
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.data.model.RangeOffsetInsight
import com.tonio.libre2clock.util.GlucoseUnitConverter
import com.tonio.libre2clock.util.SectionPerfTelemetry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun SettingsCategoryItem(
    title: String,
    description: String,
    icon: ImageVector,
    perfStats: SectionPerfTelemetry.Snapshot? = null,
    onClick: () -> Unit
) {
    // OPTIMIZACIÓN: Memoizar el feedback háptico evita búsquedas repetidas en el árbol
    val haptic = LocalHapticFeedback.current
    
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (perfStats != null) {
                PerformanceMetricBadge(perfStats)
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
    }
}

@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.padding(vertical = 12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp, start = 4.dp)
        )
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
fun ScheduleItem(
    schedule: AlarmSchedule,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    // OPTIMIZACIÓN: Memoizar el cálculo de días y el texto de intervalo
    val daysText = remember(schedule.daysOfWeek) {
        schedule.daysOfWeek.sorted().map { day ->
            when (day) {
                1 -> "Mon"
                2 -> "Tue"
                3 -> "Wed"
                4 -> "Thu"
                5 -> "Fri"
                6 -> "Sat"
                7 -> "Sun"
                else -> ""
            }
        }.joinToString(", ")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = schedule.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${schedule.startTime} - ${schedule.endTime}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (schedule.intervalMinutes != null || schedule.startMinute != null) {
                    val intv = schedule.intervalMinutes?.toString() ?: stringResource(R.string.settings_global_placeholder)
                    val start = schedule.startMinute?.toString() ?: stringResource(R.string.settings_global_placeholder)
                    Text(
                        text = stringResource(R.string.settings_schedule_interval_row, intv, start),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Text(
                    text = daysText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // CORRECCIÓN: Eliminado Modifier.scale(0.7f) que distorsiona el área táctil.
                // Se usa un Switch de tamaño estándar, que es la práctica recomendada.
                Switch(
                    checked = schedule.isEnabled,
                    onCheckedChange = onToggle
                )
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDialog(
    isWatchSchedule: Boolean,
    initialSchedule: AlarmSchedule? = null,
    onDismiss: () -> Unit,
    onConfirm: (AlarmSchedule) -> Unit
) {
    // OPTIMIZACIÓN: Los estados se reinician si cambia initialSchedule (ej. al reutilizar el diálogo)
    var name by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.name ?: "Normal Schedule") 
    }
    var startTime by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.startTime ?: "09:00") 
    }
    var endTime by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.endTime ?: "22:00") 
    }
    var selectedDays by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.daysOfWeek?.toSet() ?: (1..7).toSet()) 
    }
    var intervalText by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.intervalMinutes?.toString() ?: "") 
    }
    var startMinuteText by remember(initialSchedule) { 
        mutableStateOf(initialSchedule?.startMinute?.toString() ?: "") 
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initialSchedule == null) R.string.settings_add_active_schedule else R.string.settings_edit_schedule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_schedule_name)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { startTime = it },
                        label = { Text(stringResource(R.string.settings_schedule_start)) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { endTime = it },
                        label = { Text(stringResource(R.string.settings_schedule_end)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                
                if (isWatchSchedule) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.settings_watch_overrides),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it },
                        label = { Text(stringResource(R.string.settings_override_interval)) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.settings_global_placeholder)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                Text(stringResource(R.string.settings_active_days), style = MaterialTheme.typography.labelMedium)
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..7).forEach { day ->
                        val label = when(day) {
                            1 -> stringResource(R.string.day_mon_short)
                            2 -> stringResource(R.string.day_tue_short)
                            3 -> stringResource(R.string.day_wed_short)
                            4 -> stringResource(R.string.day_thu_short)
                            5 -> stringResource(R.string.day_fri_short)
                            6 -> stringResource(R.string.day_sat_short)
                            7 -> stringResource(R.string.day_sun_short)
                            else -> ""
                        }
                        FilterChip(
                            selected = day in selectedDays,
                            onClick = {
                                selectedDays = if (day in selectedDays) selectedDays - day else selectedDays + day
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    AlarmSchedule(
                        id = initialSchedule?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name,
                        startTime = startTime,
                        endTime = endTime,
                        daysOfWeek = selectedDays.toList(),
                        isEnabled = initialSchedule?.isEnabled ?: true,
                        intervalMinutes = intervalText.toIntOrNull(),
                        startMinute = initialSchedule?.startMinute
                    )
                )
            }) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@Composable
fun RangeItem(
    range: GlucoseOffsetRange,
    insight: RangeOffsetInsight?,
    autoRangeMode: AutoRangeOffsetMode = AutoRangeOffsetMode.OFF,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onDelete: () -> Unit,
    onEdit: () -> Unit
) {
    val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val minDisplay = if (range.min == 0) "0" else GlucoseUnitConverter.formatValue(range.min, glucoseUnit)
                val maxDisplay = range.max?.let { GlucoseUnitConverter.formatValue(it, glucoseUnit) } ?: "∞"
                Text(
                    text = if (glucoseUnit == GlucoseUnit.MG_DL) {
                        stringResource(R.string.settings_range_label, range.min, range.max?.toString() ?: "∞")
                    } else {
                        "$minDisplay – $maxDisplay $uLabel"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                if (autoRangeMode == AutoRangeOffsetMode.BY_RANGE && insight != null) {
                    val dynamicPctSign = if (insight.suggestedPercentage >= 0) "+" else ""
                    val dynamicOffsetSign = if (insight.suggestedOffset >= 0) "+" else ""
                    val pctStr = String.format(Locale.US, "%.1f", insight.suggestedPercentage)
                    
                    val textToShow = if (insight.suggestedOffset != 0) {
                        if (glucoseUnit == GlucoseUnit.MG_DL) {
                            stringResource(
                                R.string.settings_range_dynamic_applied_with_offset,
                                dynamicPctSign,
                                pctStr,
                                dynamicOffsetSign,
                                insight.suggestedOffset
                            )
                        } else {
                            "$dynamicPctSign$pctStr% (${GlucoseUnitConverter.formatSignedDelta(insight.suggestedOffset, glucoseUnit)} $uLabel)"
                        }
                    } else {
                        stringResource(
                            R.string.settings_range_dynamic_applied,
                            dynamicPctSign,
                            pctStr
                        )
                    }

                    Text(
                        text = textToShow,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Text(
                        text = if (glucoseUnit == GlucoseUnit.MG_DL) {
                            stringResource(R.string.settings_range_fixed_offset, if (range.offset >= 0) "+" else "", range.offset)
                        } else {
                            "${stringResource(R.string.settings_range_fixed_offset, "", 0).substringBefore(": ")}: ${GlucoseUnitConverter.formatSignedDelta(range.offset, glucoseUnit)} $uLabel"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_range_percentage_offset, if (range.percentage >= 0) "+" else "", range.percentage),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (insight != null) {
                    val currentSensorText = insight.currentSensorRawDeviationPct?.let { 
                        "${if (it >= 0) "+" else ""}${String.format(Locale.US, "%.1f", it)}%"
                    } ?: "--"

                    val totalText = "${if (insight.signedRawDeviationPct >= 0) "+" else ""}${String.format(
                        Locale.US, "%.1f", insight.signedRawDeviationPct)}%"

                    val samplesText = if (insight.currentSensorSampleCount > 0) {
                        "${insight.currentSensorSampleCount}/${insight.sampleCount}"
                    } else {
                        "${insight.sampleCount}"
                    }

                    val hasHighError = abs(insight.currentSensorRawDeviationPct ?: insight.signedRawDeviationPct) > 15.0

                    Text(
                        text = stringResource(
                            R.string.settings_range_sensor_audit,
                            currentSensorText,
                            totalText,
                            samplesText
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasHighError) 
                            MaterialTheme.colorScheme.error 
                        else 
                            MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.ExtraBold
                    )

                    val smartModeText = if (insight.isSensorSpecific) {
                        pluralStringResource(R.plurals.settings_range_smart_sensor, insight.sampleCount, insight.sampleCount)
                    } else if (insight.sampleCount > 0) {
                        pluralStringResource(R.plurals.settings_range_smart_fallback, insight.sampleCount, insight.sampleCount)
                    } else null

                    if (smartModeText != null) {
                        Text(
                            text = smartModeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
        }
    }
}

@Composable
fun RangeDialog(
    initialRange: GlucoseOffsetRange? = null,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onDismiss: () -> Unit,
    onConfirm: (GlucoseOffsetRange) -> Unit
) {
    val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
    val isMmol = glucoseUnit == GlucoseUnit.MMOL_L
    // OPTIMIZACIÓN: Los estados se reinician si cambia initialRange
    var minText by remember(initialRange, glucoseUnit) {
        mutableStateOf(
            initialRange?.min?.let {
                if (it == 0) "0" else GlucoseUnitConverter.formatValue(it, glucoseUnit)
            } ?: ""
        )
    }
    var maxText by remember(initialRange, glucoseUnit) {
        mutableStateOf(
            initialRange?.max?.let { GlucoseUnitConverter.formatValue(it, glucoseUnit) } ?: ""
        )
    }
    var offsetText by remember(initialRange, glucoseUnit) {
        mutableStateOf(
            initialRange?.offset?.let {
                if (isMmol) String.format(Locale.US, "%.1f", GlucoseUnitConverter.mgDlToMmol(it))
                else it.toString()
            } ?: ""
        )
    }
    var percentageText by remember(initialRange) { mutableStateOf(initialRange?.percentage?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initialRange == null) R.string.settings_add_range else R.string.settings_edit_range)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minText,
                    onValueChange = { minText = it.filter { c -> c.isDigit() || c == '-' || (isMmol && (c == '.' || c == ',')) } },
                    label = { Text("${stringResource(R.string.settings_min_glucose)} ($uLabel)") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (isMmol) KeyboardType.Decimal else KeyboardType.Number)
                )
                OutlinedTextField(
                    value = maxText,
                    onValueChange = { maxText = it.filter { c -> c.isDigit() || c == '-' || (isMmol && (c == '.' || c == ',')) } },
                    label = { Text("${stringResource(R.string.settings_max_glucose_label)} ($uLabel)") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (isMmol) KeyboardType.Decimal else KeyboardType.Number)
                )
                OutlinedTextField(
                    value = offsetText,
                    onValueChange = { offsetText = it.filter { c -> c.isDigit() || c == '-' || (isMmol && (c == '.' || c == ',')) } },
                    label = {
                        Text(
                            if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.settings_fixed_offset_label)
                            else "${stringResource(R.string.settings_fixed_offset_label).substringBefore(" (")} ($uLabel)"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (isMmol) KeyboardType.Decimal else KeyboardType.Number)
                )
                OutlinedTextField(
                    value = percentageText,
                    onValueChange = { percentageText = it.filter { c -> c.isDigit() || c == '-' } },
                    label = { Text(stringResource(R.string.settings_percentage_offset_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minVal = minText.replace(',', '.').toDoubleOrNull() ?: 0.0
                val maxVal = maxText.replace(',', '.').toDoubleOrNull()
                val offVal = offsetText.replace(',', '.').toDoubleOrNull() ?: 0.0
                val min = if (isMmol) GlucoseUnitConverter.mmolToMgDl(minVal) else minVal.toInt()
                val max = maxVal?.let { if (isMmol) GlucoseUnitConverter.mmolToMgDl(it) else it.toInt() }
                val offset = if (isMmol) GlucoseUnitConverter.mmolToMgDl(offVal) else offVal.toInt()
                val percentage = percentageText.toIntOrNull() ?: 0
                onConfirm(GlucoseOffsetRange(min, max, offset, percentage))
            }) { Text(stringResource(R.string.settings_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

// CORRECCIÓN: Renombrado a localizedSectionName (Composable que retorna valor debe iniciar en minúscula).
@Composable
fun localizedSectionName(section: String): String {
    return when (section) {
        "dashboard_metrics_v1", "dashboard_metrics_v2", "historical_metrics_v2" -> 
            stringResource(R.string.settings_perf_section_dashboard)
        "report_metrics_v1", "report_metrics_v2" -> 
            stringResource(R.string.settings_perf_section_report_metrics)
        "report_agp_v1", "report_agp_v2" -> 
            stringResource(R.string.settings_perf_section_report_agp)
        "report_daily_v1", "report_daily_v2" -> 
            stringResource(R.string.settings_perf_section_report_daily)
        "settings_range_insights_v1" -> 
            stringResource(R.string.settings_perf_section_range_insights)
        "insulin_basal_expiry" -> 
            stringResource(R.string.settings_perf_section_insulin_basal_expiry)
        "insulin_bolus_calc" -> 
            stringResource(R.string.settings_perf_section_insulin_bolus_calc)
        "capillary_screen_enter" -> 
            stringResource(R.string.settings_perf_section_capillary_enter)
        "capillary_screen_stats" -> 
            stringResource(R.string.settings_perf_section_capillary_stats)
        "dashboard_screen_enter" -> 
            stringResource(R.string.settings_perf_section_dashboard_enter)
        else -> 
            stringResource(R.string.settings_perf_section_unknown, section)
    }
}

// OPTIMIZACIÓN: Helper centralizado para evitar duplicación de lógica de colores
private fun getPerformanceColor(avgDurationMs: Int): Color = when {
    avgDurationMs < 50 -> Color(0xFF4CAF50)   // Verde: rápido
    avgDurationMs < 200 -> Color(0xFFFF9800)  // Naranja: aceptable
    else -> Color(0xFFF44336)                  // Rojo: lento
}

@Composable
fun SectionPerformanceCard(
    stats: SectionPerfTelemetry.Snapshot,
    label: String
) {
    val statusColor = getPerformanceColor(stats.avgDurationMs.roundToInt())

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = statusColor.copy(alpha = 0.05f)
        ),
        border = BorderStroke(0.5.dp, statusColor.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                // OPTIMIZACIÓN: Eliminada la manipulación frágil de strings con substringBefore.
                // Se usa un formato directo y claro.
                Text(
                    text = "${stats.calls} calls • Avg: ${stats.avgDurationMs.roundToInt()} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PerformanceMetricBadge(
    stats: SectionPerfTelemetry.Snapshot?,
    modifier: Modifier = Modifier
) {
    if (stats == null) return
    
    val color = getPerformanceColor(stats.avgDurationMs.roundToInt())

    Surface(
        color = color.copy(alpha = 0.1f),
        shape = MaterialTheme.shapes.extraSmall,
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Speed,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(10.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "${stats.avgDurationMs.roundToInt()}${stringResource(R.string.settings_perf_ms_short)}",
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

// OPTIMIZACIÓN: DateTimeFormatter cacheado como propiedad estática para evitar recreación
private object BackupTimestampFormatter {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
    
    fun format(timestamp: Long): String = formatter.format(Instant.ofEpochMilli(timestamp))
}

fun formatBackupTimestamp(timestamp: Long): String = BackupTimestampFormatter.format(timestamp)