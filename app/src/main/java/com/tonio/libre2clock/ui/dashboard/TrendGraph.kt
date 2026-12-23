package com.tonio.libre2clock.ui.dashboard

import android.graphics.Paint
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import com.tonio.libre2clock.ui.icons.Fullscreen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.util.GlucoseUnitConverter
import com.tonio.libre2clock.ui.report.AgpPoint
import com.tonio.libre2clock.util.TimestampParser
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

// --- Colores estilizados y claros para distinguir mediciones ---
private val RAW_LINE_COLOR = Color(0xFF78909C)           // Gris Pizarra (Línea sin calibrar)
private val CALIBRATED_LINE_COLOR = Color(0xFF00ACC1)    // Cyan (Línea calibrada en rango)
private val LOW_GLUCOSE_COLOR = Color(0xFFE53935)       // Rojo Vivo (Baja < targetLow)
private val HIGH_GLUCOSE_COLOR = Color(0xFFFB8C00)      // Ámbar/Naranja (Alta > targetHigh)
private val HEALTHY_BAND_COLOR = Color(0xFF4CAF50).copy(alpha = 0.12f) // Sombra Verde Rango Saludable
private val HEALTHY_BORDER_COLOR = Color(0xFF4CAF50).copy(alpha = 0.5f)

private fun measurementInstant(measurement: GlucoseMeasurement): Instant? {
    return TimestampParser.parseMeasurementInstant(measurement)
}

private data class NormalizedPoint(
    val relX: Float,
    val relRawY: Float,
    val relCalY: Float,
    val epoch: Long,
    val measurement: GlucoseMeasurement,
    val isLow: Boolean,
    val isHigh: Boolean
)

private data class NormalizedPredPoint(
    val relX: Float,
    val relRawY: Float,
    val relCalY: Float,
    val epoch: Long,
    val calibratedValue: Int,
    val rawValue: Int
)

@Composable
fun InteractiveTrendGraph(
    measurements: List<GlucoseMeasurement>,
    modifier: Modifier = Modifier,
    predictedPoints: List<Pair<Instant, Int>> = emptyList(),
    targetLow: Int = 70,
    targetHigh: Int = 180,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    isFullScreen: Boolean = false,
    onCloseFullScreen: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    val screenWidth = with(density) { windowInfo.containerSize.width.toDp() }
    
    val scrollState = rememberScrollState()
    var selectedMeasurement by remember { mutableStateOf<GlucoseMeasurement?>(null) }
    var selectedWindowHours by remember { mutableIntStateOf(6) }
    var showFullScreenDialog by remember { mutableStateOf(false) }

    val defaultHeight = if (isFullScreen) 340.dp else 220.dp
    var graphHeightDp by remember(isFullScreen) { mutableStateOf(defaultHeight) }

    // 1. PRE-CÁLCULO DE DIBUJO Y RUTAS EN PÍXELES REALES
    val graphData = remember(measurements, predictedPoints, screenWidth, density, targetLow, targetHigh) {
        val raw = measurements.mapNotNull { m ->
            measurementInstant(m)?.let { it to m }
        }.sortedBy { it.first }

        val downsampled = if (raw.size > 1500) {
            val step = max(1, raw.size / 1000)
            val result = ArrayList<Pair<Instant, GlucoseMeasurement>>(1000)
            for (i in raw.indices step step) {
                result.add(raw[i])
            }
            if (result.lastOrNull() != raw.lastOrNull()) result.add(raw.last())
            result
        } else {
            raw
        }

        if (downsampled.isEmpty()) return@remember null

        val minGlucose = 40f
        val maxGlucose = 350f
        val range = (maxGlucose - minGlucose).coerceAtLeast(1f)

        val firstInstant = downsampled.first().first
        val lastDataInstant = downsampled.last().first

        val validPredicted = predictedPoints.filter { !it.first.isBefore(lastDataInstant) }
        val lastInstant = validPredicted.lastOrNull()?.first ?: lastDataInstant
        
        val totalSeconds = max(1L, lastInstant.epochSecond - firstInstant.epochSecond)

        val normalizedPoints = ArrayList<NormalizedPoint>(downsampled.size)

        downsampled.forEach { (instant, measurement) ->
            val currentEpoch = instant.epochSecond
            val relX = ((currentEpoch - firstInstant.epochSecond).toFloat() / totalSeconds).coerceIn(0f, 1f)
            
            val relRawY = (1f - ((measurement.value - minGlucose) / range)).coerceIn(0f, 1f)
            
            val calValue = measurement.calibratedValue
            val relCalY = (1f - ((calValue - minGlucose) / range)).coerceIn(0f, 1f)

            val isLow = calValue < targetLow
            val isHigh = calValue > targetHigh

            normalizedPoints.add(
                NormalizedPoint(relX, relRawY, relCalY, currentEpoch, measurement, isLow, isHigh)
            )
        }

        val normalizedPredPoints = ArrayList<NormalizedPredPoint>()
        if (validPredicted.isNotEmpty() && downsampled.isNotEmpty()) {
            val lastDataPoint = downsampled.last()
            val startInstant = lastDataPoint.first
            val lastRawValue = lastDataPoint.second.value
            val lastCalValue = lastDataPoint.second.calibratedValue
            
            val offset = lastCalValue - lastRawValue

            val startRelX = ((startInstant.epochSecond - firstInstant.epochSecond).toFloat() / totalSeconds).coerceIn(0f, 1f)
            val startRelRawY = (1f - ((lastRawValue - minGlucose) / range)).coerceIn(0f, 1f)
            val startRelCalY = (1f - ((lastCalValue - minGlucose) / range)).coerceIn(0f, 1f)

            normalizedPredPoints.add(
                NormalizedPredPoint(
                    relX = startRelX,
                    relRawY = startRelRawY,
                    relCalY = startRelCalY,
                    epoch = startInstant.epochSecond,
                    calibratedValue = lastCalValue,
                    rawValue = lastRawValue
                )
            )

            validPredicted.forEach { (instant, predCalValue) ->
                val predRawValue = (predCalValue - offset).coerceAtLeast(40)

                val relX = ((instant.epochSecond - firstInstant.epochSecond).toFloat() / totalSeconds).coerceIn(0f, 1f)
                val relRawY = (1f - ((predRawValue - minGlucose) / range)).coerceIn(0f, 1f)
                val relCalY = (1f - ((predCalValue - minGlucose) / range)).coerceIn(0f, 1f)

                normalizedPredPoints.add(
                    NormalizedPredPoint(
                        relX = relX,
                        relRawY = relRawY,
                        relCalY = relCalY,
                        epoch = instant.epochSecond,
                        calibratedValue = predCalValue,
                        rawValue = predRawValue
                    )
                )
            }
        }

        GraphData(normalizedPoints, normalizedPredPoints, firstInstant, lastInstant, totalSeconds)
    }

    if (graphData == null) {
        Card(modifier = modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.graph_no_data), style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    val pixelsPerHour = remember(screenWidth, selectedWindowHours) {
        screenWidth / selectedWindowHours.toFloat()
    }
    val totalDurationHours = graphData.totalSeconds / 3600.0
    val graphWidth = (totalDurationHours * pixelsPerHour.value).dp.coerceAtLeast(screenWidth)

    LaunchedEffect(graphData.normalizedPoints.size, selectedWindowHours, graphWidth) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    val tickPaint = remember(density) {
        Paint().apply {
            color = android.graphics.Color.DKGRAY
            textSize = with(density) { 10.sp.toPx() }
            textAlign = Paint.Align.LEFT
            isAntiAlias = true
            isFakeBoldText = true
        }
    }

    val targetLowPaint = remember(density, tickPaint) {
        Paint(tickPaint).apply { color = android.graphics.Color.RED }
    }

    val targetHighPaint = remember(density, tickPaint) {
        Paint(tickPaint).apply { color = android.graphics.Color.GREEN }
    }

    val labelPaint = remember(density) {
        Paint().apply {
            color = android.graphics.Color.GRAY
            textSize = with(density) { 11.sp.toPx() }
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
    }

    val hourFormatter = remember(is24Hour) {
        DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h a")
    }
    val zone = ZoneId.systemDefault()
    val primaryColor = MaterialTheme.colorScheme.primary

    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // --- Cabecera con Controles Responsivos ---
            Column(modifier = Modifier.fillMaxWidth()) {
                // Fila 1: Título y Botón Ampliar/Salir
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isFullScreen) stringResource(R.string.graph_title_hd) else stringResource(R.string.graph_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    if (!isFullScreen) {
                        OutlinedButton(
                            onClick = { showFullScreenDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.graph_btn_expand),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Button(
                            onClick = { onCloseFullScreen?.invoke() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.graph_btn_exit),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.graph_btn_exit),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Fila 2: Selector de Ventana Temporal en Segmentos (4 partes iguales)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().height(32.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(3, 6, 12, 24).forEach { hours ->
                            val isSelected = selectedWindowHours == hours
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(2.dp)
                                    .background(
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable { selectedWindowHours = hours },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${hours}h",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Fila 3: Leyenda explicativa de colores
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(10.dp, 3.dp).background(RAW_LINE_COLOR))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.graph_legend_raw), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(10.dp, 3.dp).background(CALIBRATED_LINE_COLOR))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.graph_legend_calibrated), style = MaterialTheme.typography.labelSmall)
                    }
                    if (predictedPoints.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .width(12.dp)
                                    .height(3.dp)
                                    .background(CALIBRATED_LINE_COLOR.copy(alpha = 0.8f))
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.graph_legend_projection), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(8.dp).background(Color(0xFF4CAF50).copy(alpha = 0.4f)))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.graph_legend_target, targetLow, targetHigh), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(8.dp).background(LOW_GLUCOSE_COLOR))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.graph_legend_low, targetLow), style = MaterialTheme.typography.labelSmall)
                    }

                    if (graphHeightDp != defaultHeight) {
                        TextButton(
                            onClick = { graphHeightDp = defaultHeight },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.graph_btn_reset_height),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            selectedMeasurement?.let { selected ->
                Spacer(modifier = Modifier.height(8.dp))
                val dualValue = GlucoseUnitConverter.formatDualValue(selected.value, selected.calibratedValue, glucoseUnit)
                val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
                val formattedTimestamp = remember(selected) { formatSelectedTimestamp(selected) }
                val statusText = when {
                    selected.calibratedValue < targetLow ->
                        if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.graph_status_low, targetLow)
                        else "🔴 < ${GlucoseUnitConverter.formatValue(targetLow, glucoseUnit)} $uLabel"
                    selected.calibratedValue > targetHigh ->
                        if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.graph_status_high, targetHigh)
                        else "🟧 > ${GlucoseUnitConverter.formatValue(targetHigh, glucoseUnit)} $uLabel"
                    else -> stringResource(R.string.graph_status_in_range)
                }

                val selectedIndex = remember(selected, graphData.normalizedPoints) {
                    graphData.normalizedPoints.indexOfFirst { it.measurement == selected }
                }

                val deltaText = remember(selectedIndex, graphData.normalizedPoints, glucoseUnit) {
                    if (selectedIndex > 0) {
                        val prevVal = graphData.normalizedPoints[selectedIndex - 1].measurement.calibratedValue
                        val currVal = selected.calibratedValue
                        val diff = currVal - prevVal
                        when {
                            diff > 0 -> "▲ ${GlucoseUnitConverter.formatSignedDelta(diff, glucoseUnit)}"
                            diff < 0 -> "▼ ${GlucoseUnitConverter.formatSignedDelta(diff, glucoseUnit)}"
                            else -> "► 0"
                        }
                    } else null
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when {
                        selected.calibratedValue < targetLow -> MaterialTheme.colorScheme.errorContainer
                        selected.calibratedValue > targetHigh -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$formattedTimestamp  •  $dualValue $uLabel ${deltaText?.let { " ($it)" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // --- Área del Gráfico con Eje Y Fijo e Interacción ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(graphHeightDp)
            ) {
                // Lienzo Desplazable Horizontalmente para el Gráfico
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(scrollState)
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(graphWidth)
                            .fillMaxHeight()
                            .pointerInput(graphData) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        graphHeightDp = defaultHeight
                                    },
                                    onTap = { offset ->
                                        val tapRatio = (offset.x / size.width).coerceIn(0f, 1f)
                                        val targetIndex = (tapRatio * (graphData.normalizedPoints.size - 1))
                                            .toInt()
                                            .coerceIn(0, graphData.normalizedPoints.size - 1)
                                        selectedMeasurement = graphData.normalizedPoints[targetIndex].measurement
                                    }
                                )
                            }
                    ) {
                        val width = size.width
                        val height = size.height
                        val topPadding = 16.dp.toPx()
                        val bottomLabelSpace = 36.dp.toPx()
                        val plotHeight = (height - bottomLabelSpace - topPadding).coerceAtLeast(1f)

                        // 1. DIBUJO DE LA BANDA SOMBREADA DEL RANGO SALUDABLE (40 - 350 mg/dL)
                        val minGlucose = 40f
                        val range = 310f

                        val yTargetHigh = topPadding + (1f - ((targetHigh.toFloat() - minGlucose) / range)) * plotHeight
                        val yTargetLow = topPadding + (1f - ((targetLow.toFloat() - minGlucose) / range)) * plotHeight

                        drawRect(
                            color = HEALTHY_BAND_COLOR,
                            topLeft = Offset(0f, yTargetHigh),
                            size = Size(width, (yTargetLow - yTargetHigh).coerceAtLeast(1f))
                        )

                        // Líneas límite del rango objetivo
                        drawLine(
                            color = HEALTHY_BORDER_COLOR,
                            start = Offset(0f, yTargetHigh),
                            end = Offset(width, yTargetHigh),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f)
                        )
                        drawLine(
                            color = LOW_GLUCOSE_COLOR.copy(alpha = 0.5f),
                            start = Offset(0f, yTargetLow),
                            end = Offset(width, yTargetLow),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f)
                        )

                        // 2. CONSTRUCCIÓN Y DIBUJO DE LAS LÍNEAS DE GLUCOSA (Alineación Y Exacta)
                        val rawPath = Path()
                        val calPath = Path()
                        val lowPath = Path()

                        var isFirstPoint = true
                        var isFirstLow = true
                        var lastEpoch = 0L

                        graphData.normalizedPoints.forEach { pt ->
                            val ptX = pt.relX * width
                            val rawY = topPadding + (pt.relRawY * plotHeight)
                            val calY = topPadding + (pt.relCalY * plotHeight)

                            val isGap = !isFirstPoint && (pt.epoch - lastEpoch) > 900

                            if (isFirstPoint || isGap) {
                                rawPath.moveTo(ptX, rawY)
                                calPath.moveTo(ptX, calY)
                                isFirstPoint = false
                            } else {
                                rawPath.lineTo(ptX, rawY)
                                calPath.lineTo(ptX, calY)
                            }

                            if (pt.isLow) {
                                if (isFirstLow || isGap) {
                                    lowPath.moveTo(ptX, calY)
                                    isFirstLow = false
                                } else {
                                    lowPath.lineTo(ptX, calY)
                                }
                            } else {
                                isFirstLow = true
                            }
                            lastEpoch = pt.epoch
                        }

                        // Línea Original (Raw / Sin calibrar): Gris Punteada
                        drawPath(
                            path = rawPath,
                            color = RAW_LINE_COLOR,
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()), 0f)
                            )
                        )

                        // Línea Calibrada Principal: Cyan/Azul Continua
                        drawPath(
                            path = calPath,
                            color = CALIBRATED_LINE_COLOR,
                            style = Stroke(width = 2.5.dp.toPx())
                        )

                        // Sobrescribir segmentos en Rojo Vivo donde la glucosa está baja (< targetLow)
                        drawPath(
                            path = lowPath,
                            color = LOW_GLUCOSE_COLOR,
                            style = Stroke(width = 3.5.dp.toPx())
                        )

                        // Predicción futura (Proyección de Insulina / IOB) con ambas curvas (Raw y Calibrada) suaves
                        if (graphData.normalizedPredPoints.size >= 2) {
                            val predCalPath = Path()
                            val predRawPath = Path()

                            val calPoints = graphData.normalizedPredPoints.map { 
                                Offset(it.relX * width, topPadding + (it.relCalY * plotHeight)) 
                            }
                            val rawPoints = graphData.normalizedPredPoints.map { 
                                Offset(it.relX * width, topPadding + (it.relRawY * plotHeight)) 
                            }

                            // 1. Línea predicha sin calibrar (Raw): Gris Punteada suave (Bézier)
                            predRawPath.moveTo(rawPoints[0].x, rawPoints[0].y)
                            for (i in 0 until rawPoints.size - 1) {
                                val p0 = rawPoints[i]
                                val p1 = rawPoints[i + 1]
                                val controlX1 = (p0.x + p1.x) / 2f
                                val controlX2 = (p0.x + p1.x) / 2f
                                predRawPath.cubicTo(controlX1, p0.y, controlX2, p1.y, p1.x, p1.y)
                            }

                            drawPath(
                                path = predRawPath,
                                color = RAW_LINE_COLOR.copy(alpha = 0.6f),
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f)
                                )
                            )

                            // 2. Línea predicha calibrada con offset: Cyan Punteada suave (Bézier)
                            predCalPath.moveTo(calPoints[0].x, calPoints[0].y)
                            for (i in 0 until calPoints.size - 1) {
                                val p0 = calPoints[i]
                                val p1 = calPoints[i + 1]
                                val controlX1 = (p0.x + p1.x) / 2f
                                val controlX2 = (p0.x + p1.x) / 2f
                                predCalPath.cubicTo(controlX1, p0.y, controlX2, p1.y, p1.x, p1.y)
                            }

                            drawPath(
                                path = predCalPath,
                                color = CALIBRATED_LINE_COLOR.copy(alpha = 0.85f),
                                style = Stroke(
                                    width = 2.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f)
                                )
                            )

                            // Puntos destacados predichos
                            graphData.normalizedPredPoints.drop(1).forEach { pt ->
                                val ptX = pt.relX * width
                                val ptCalY = topPadding + (pt.relCalY * plotHeight)
                                drawCircle(
                                    color = CALIBRATED_LINE_COLOR.copy(alpha = 0.9f),
                                    radius = 3.dp.toPx(),
                                    center = Offset(ptX, ptCalY)
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 1.2.dp.toPx(),
                                    center = Offset(ptX, ptCalY)
                                )
                            }
                        }

                        // 3. DIBUJO DE PUNTOS DESTACADOS (Rojo para glucosa baja)
                        graphData.normalizedPoints.forEach { pt ->
                            val ptX = pt.relX * width
                            val ptCalY = topPadding + (pt.relCalY * plotHeight)
                            
                            if (pt.isLow) {
                                drawCircle(color = LOW_GLUCOSE_COLOR, radius = 3.5.dp.toPx(), center = Offset(ptX, ptCalY))
                                drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = Offset(ptX, ptCalY))
                            } else if (pt.isHigh) {
                                drawCircle(color = HIGH_GLUCOSE_COLOR, radius = 3.5.dp.toPx(), center = Offset(ptX, ptCalY))
                                drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = Offset(ptX, ptCalY))
                            }
                        }

                        // 4. EJE X Y REJILLA TEMPORAL
                        val tickValues = listOf(40, 70, 100, 150, 180, 250, 300, 350)
                        tickValues.forEach { value ->
                            val relY = (1f - ((value - 40f) / 310f)).coerceIn(0f, 1f)
                            val y = topPadding + (relY * plotHeight)
                            
                            drawLine(
                                color = Color.Gray.copy(alpha = 0.15f), 
                                start = Offset(0f, y), 
                                end = Offset(width, y), 
                                strokeWidth = 0.5.dp.toPx()
                            )
                        }

                        val intervalSeconds = 3L * 60L * 60L
                        val startDateTime = LocalDateTime.ofInstant(graphData.firstInstant, zone)
                        val alignedStartHour = (startDateTime.hour / 3) * 3
                        
                        var cursor = startDateTime.withHour(alignedStartHour).withMinute(0).withSecond(0).withNano(0).atZone(zone).toInstant()
                        
                        while (cursor.isAfter(graphData.firstInstant)) {
                            cursor = cursor.minusSeconds(intervalSeconds)
                        }
                        while (cursor.plusSeconds(intervalSeconds).isBefore(graphData.firstInstant)) {
                            cursor = cursor.plusSeconds(intervalSeconds)
                        }

                        val dateFmt = DateFormat.getDateFormat(context)
                        while (!cursor.isAfter(graphData.lastInstant)) {
                            val relX = ((cursor.epochSecond - graphData.firstInstant.epochSecond).toFloat() / graphData.totalSeconds).coerceIn(0f, 1f)
                            val x = relX * width
                            
                            if (cursor.isAfter(graphData.firstInstant) || cursor == graphData.firstInstant) {
                                drawLine(
                                    color = Color.Gray.copy(alpha = 0.15f), 
                                    start = Offset(x, topPadding), 
                                    end = Offset(x, topPadding + plotHeight), 
                                    strokeWidth = 0.5.dp.toPx()
                                )

                                val localDateTime = LocalDateTime.ofInstant(cursor, zone)
                                val showDate = cursor == graphData.firstInstant || localDateTime.hour == 0
                                
                                if (showDate) {
                                    val dateStr = dateFmt.format(Date.from(cursor))
                                    drawContext.canvas.nativeCanvas.drawText(dateStr, x, topPadding + plotHeight + 14.dp.toPx(), labelPaint)
                                }
                                drawContext.canvas.nativeCanvas.drawText(
                                    hourFormatter.format(localDateTime), 
                                    x, 
                                    topPadding + plotHeight + 28.dp.toPx(), 
                                    labelPaint
                                )
                            }
                            cursor = cursor.plusSeconds(intervalSeconds)
                        }

                        // Indicador de selección al hacer tap o arrastrar
                        selectedMeasurement?.let { selected ->
                            measurementInstant(selected)?.let { selInstant ->
                                val selRelX = ((selInstant.epochSecond - graphData.firstInstant.epochSecond).toFloat() / graphData.totalSeconds).coerceIn(0f, 1f)
                                val selX = selRelX * width
                                val selCalY = topPadding + ((1f - ((selected.calibratedValue - 40f) / 310f)).coerceIn(0f, 1f) * plotHeight)

                                drawLine(
                                    color = primaryColor.copy(alpha = 0.7f),
                                    start = Offset(selX, topPadding),
                                    end = Offset(selX, topPadding + plotHeight),
                                    strokeWidth = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                                )

                                // Anillo de resalte en el punto seleccionado
                                drawCircle(
                                    color = primaryColor,
                                    radius = 6.dp.toPx(),
                                    center = Offset(selX, selCalY)
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 3.dp.toPx(),
                                    center = Offset(selX, selCalY)
                                )
                            }
                        }
                    }
                }

                // 5. SUPERPOSICIÓN FIJA Y LEGIBLE DEL EJE Y (Sticky Y-Axis)
                Canvas(
                    modifier = Modifier
                        .width(42.dp)
                        .fillMaxHeight()
                ) {
                    val height = size.height
                    val topPadding = 16.dp.toPx()
                    val bottomLabelSpace = 36.dp.toPx()
                    val plotHeight = (height - bottomLabelSpace - topPadding).coerceAtLeast(1f)

                    // Fondo semitransparente para garantizar lectura perfecta del Eje Y sobre el gráfico
                    drawRect(
                        color = Color.Black.copy(alpha = 0.25f),
                        size = Size(42.dp.toPx(), height)
                    )

                    val ticks = listOf(50, targetLow, 100, 150, targetHigh, 200, 250, 300, 350)
                    ticks.distinct().sorted().forEach { value ->
                        val relY = (1f - ((value - 50f) / 300f)).coerceIn(0f, 1f)
                        val y = topPadding + (relY * plotHeight)

                        val paintToUse = when (value) {
                            targetLow -> targetLowPaint
                            targetHigh -> targetHighPaint
                            else -> tickPaint
                        }

                        drawContext.canvas.nativeCanvas.drawText(
                            GlucoseUnitConverter.formatValue(value, glucoseUnit),
                            4.dp.toPx(),
                            y + 3.dp.toPx(),
                            paintToUse
                        )
                    }
                }
            }

            // Indicador de tirador para ajustar altura
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val deltaDp = (dragAmount.y / density.density).dp
                            graphHeightDp = (graphHeightDp - deltaDp).coerceIn(160.dp, 500.dp)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(6.dp)
                        .background(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(3.dp)
                        )
                )
            }
        }
    }

    if (showFullScreenDialog) {
        Dialog(
            onDismissRequest = { showFullScreenDialog = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding(),
                color = MaterialTheme.colorScheme.background
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                ) {
                    InteractiveTrendGraph(
                        measurements = measurements,
                        predictedPoints = predictedPoints,
                        targetLow = targetLow,
                        targetHigh = targetHigh,
                        glucoseUnit = glucoseUnit,
                        isFullScreen = true,
                        onCloseFullScreen = { showFullScreenDialog = false },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

private data class GraphData(
    val normalizedPoints: List<NormalizedPoint>,
    val normalizedPredPoints: List<NormalizedPredPoint>,
    val firstInstant: Instant,
    val lastInstant: Instant,
    val totalSeconds: Long
)

private fun formatSelectedTimestamp(measurement: GlucoseMeasurement): String {
    val instant = TimestampParser.parseMeasurementInstant(measurement) ?: return measurement.timestamp
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    return formatter.format(instant.atZone(ZoneId.systemDefault()))
}
