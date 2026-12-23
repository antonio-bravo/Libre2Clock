package com.tonio.libre2clock.ui.report

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.util.GlucoseUnitConverter
import com.tonio.libre2clock.ui.icons.Fullscreen
import kotlin.math.roundToInt

private val ColorCalibratedBlue = Color(0xFF2563EB)
private val ColorRawOrange = Color(0xFFD97706)
private val ColorP1090LightBlue = Color(0xFFD0E1F9)
private val ColorP2575MidBlue = Color(0xFF90CAF9)
private val ColorTargetGreenBand = Color(0xFFE8F5E9)
private val ColorRapidCyan = Color(0xFF00ACC1)
private val ColorIobViolet = Color(0xFFAB47BC)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgpChartComponent(
    agpData: List<AgpPoint>,
    modifier: Modifier = Modifier,
    rawAgpData: List<AgpPoint>? = null,
    compareRawAndCalibrated: Boolean = false,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    isFullScreen: Boolean = false
) {
    val density = LocalDensity.current
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    var showFullScreenDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                shape = MaterialTheme.shapes.medium
            )
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.report_agp_profile_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (!isFullScreen) {
                IconButton(
                    onClick = { showFullScreenDialog = true }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fullscreen,
                        contentDescription = "Expand",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Inspección interactiva de la hora seleccionada
        selectedHour?.let { hr ->
            val pt = agpData.getOrNull(hr)
            val rawPt = rawAgpData?.getOrNull(hr)
            if (pt != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        text = String.format(java.util.Locale.US, "%02d:00", hr),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (pt.p75 > 0) {
                                    val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
                                    Text(
                                        text = "P25–P75: ${GlucoseUnitConverter.formatValue(pt.p25.roundToInt(), glucoseUnit)}–${GlucoseUnitConverter.formatValue(pt.p75.roundToInt(), glucoseUnit)} $uLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .clickable { selectedHour = null }
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
                            AgpInspectChip(
                                dotColor = ColorCalibratedBlue,
                                label = "Mediana",
                                value = "${GlucoseUnitConverter.formatValue(pt.median.roundToInt(), glucoseUnit)} $uLabel"
                            )
                            if (compareRawAndCalibrated && rawPt != null) {
                                AgpInspectChip(
                                    dotColor = ColorRawOrange,
                                    label = "Raw",
                                    value = "${GlucoseUnitConverter.formatValue(rawPt.median.roundToInt(), glucoseUnit)} $uLabel"
                                )
                            }
                            if (pt.avgRapidU > 0) {
                                AgpInspectChip(
                                    dotColor = ColorRapidCyan,
                                    label = "Rápida",
                                    value = "${String.format(java.util.Locale.US, "%.1f", pt.avgRapidU)} U"
                                )
                            }
                            if (pt.avgRapidIob > 0.05) {
                                AgpInspectChip(
                                    dotColor = ColorIobViolet,
                                    label = "IOB",
                                    value = "${String.format(java.util.Locale.US, "%.1f", pt.avgRapidIob)} U"
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val yTextPaint = remember(density) {
            Paint().apply {
                color = android.graphics.Color.GRAY
                textSize = with(density) { 9.sp.toPx() }
                textAlign = Paint.Align.RIGHT
                isAntiAlias = true
            }
        }

        val xTextPaint = remember(density) {
            Paint().apply {
                color = android.graphics.Color.DKGRAY
                textSize = with(density) { 9.sp.toPx() }
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
                isFakeBoldText = true
            }
        }

        val yInsulinTextPaint = remember(density) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#00ACC1")
                textSize = with(density) { 9.sp.toPx() }
                textAlign = Paint.Align.LEFT
                isAntiAlias = true
                isFakeBoldText = true
            }
        }

        val chartBoxHeight = if (isFullScreen) 340.dp else 230.dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartBoxHeight)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(agpData, scale) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 3.5f)
                            if (scale > 1f) {
                                panX += pan.x
                            } else {
                                panX = 0f
                            }
                        }
                    }
                    .pointerInput(agpData) {
                        detectTapGestures { offset ->
                            val leftMargin = 38.dp.toPx()
                            val rightMargin = 28.dp.toPx()
                            val chartWidth = size.width - leftMargin - rightMargin
                            
                            val relX = (offset.x - leftMargin - panX) / (chartWidth * scale)
                            if (relX in 0f..1f) {
                                val hour = (relX * 23f).roundToInt().coerceIn(0, 23)
                                selectedHour = if (selectedHour == hour) null else hour
                            }
                        }
                    }
            ) {
                if (agpData.isEmpty()) return@Canvas

                val leftMargin = 38.dp.toPx()
                val rightMargin = 28.dp.toPx()
                val topMargin = 12.dp.toPx()
                val bottomMargin = 28.dp.toPx()

                val chartWidth = size.width - leftMargin - rightMargin
                val chartHeight = size.height - topMargin - bottomMargin

                val minG = 40f
                val maxG = 350f
                val rangeG = maxG - minG

                // Limitar panX según la escala
                val maxPan = (chartWidth * (scale - 1f))
                panX = panX.coerceIn(-maxPan, 0f)

                // 1. EJE Y: DIBUJO DE ETIQUETAS DE VALORES DE GLUCOSA Y REJILLA HORIZONTAL
                val yTicks = listOf(350, 250, 180, 70, 40)
                yTicks.forEach { level ->
                    val yPos = topMargin + chartHeight - ((level - minG) / rangeG * chartHeight)

                    // Línea de cuadrícula
                    drawLine(
                        color = Color.LightGray.copy(alpha = 0.35f),
                        start = Offset(leftMargin, yPos),
                        end = Offset(leftMargin + chartWidth, yPos),
                        strokeWidth = 0.5.dp.toPx()
                    )

                    // Etiqueta del Eje Y
                    drawContext.canvas.nativeCanvas.drawText(
                        level.toString(),
                        leftMargin - 6.dp.toPx(),
                        yPos + 3.dp.toPx(),
                        yTextPaint
                    )
                }

                // 2. Target Green Band (70 - 180 mg/dL)
                val y180 = topMargin + chartHeight - ((180f - minG) / rangeG * chartHeight)
                val y70 = topMargin + chartHeight - ((70f - minG) / rangeG * chartHeight)

                drawRect(
                    color = ColorTargetGreenBand,
                    topLeft = Offset(leftMargin, y180),
                    size = Size(chartWidth, y70 - y180)
                )

                // Líneas punteadas de límite (70 y 180)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                drawLine(
                    color = Color.Gray.copy(alpha = 0.6f),
                    start = Offset(leftMargin, y180),
                    end = Offset(leftMargin + chartWidth, y180),
                    pathEffect = dashEffect,
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = Color.Gray.copy(alpha = 0.6f),
                    start = Offset(leftMargin, y70),
                    end = Offset(leftMargin + chartWidth, y70),
                    pathEffect = dashEffect,
                    strokeWidth = 1.dp.toPx()
                )

                // Borde de la gráfica
                drawRect(
                    color = Color.Gray.copy(alpha = 0.4f),
                    topLeft = Offset(leftMargin, topMargin),
                    size = Size(chartWidth, chartHeight),
                    style = Stroke(width = 1.dp.toPx())
                )

                // 3. EJE X: DIBUJO DE ETIQUETAS DE HORA Y REJILLA VERTICAL
                val hourTicks = listOf(0, 3, 6, 9, 12, 15, 18, 21, 24)
                hourTicks.forEach { hr ->
                    val relX = hr / 24f
                    val xPos = leftMargin + panX + (relX * chartWidth * scale)

                    if (xPos in leftMargin..(leftMargin + chartWidth)) {
                        // Línea vertical
                        drawLine(
                            color = Color.LightGray.copy(alpha = 0.35f),
                            start = Offset(xPos, topMargin),
                            end = Offset(xPos, topMargin + chartHeight),
                            strokeWidth = 0.5.dp.toPx()
                        )

                        // Texto de hora
                        val label = String.format(java.util.Locale.US, "%02d:00", if (hr == 24) 0 else hr)
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            xPos,
                            topMargin + chartHeight + 18.dp.toPx(),
                            xTextPaint
                        )
                    }
                }

                // 3.5 BARRAS DE INSULINA RÁPIDA (CIAN) Y CURVA DE IOB (VIOLETA)
                val maxRapid = agpData.maxOfOrNull { it.avgRapidU }?.coerceAtLeast(1.0) ?: 1.0
                val barWidth = (chartWidth * scale / 24f) * 0.55f

                // Eje Y Derecho: Escala de Insulina (U)
                val insulinTicks = listOf(0.0, maxRapid * 0.25, maxRapid * 0.5, maxRapid * 0.75, maxRapid)
                insulinTicks.forEach { valU ->
                    val yPos = topMargin + chartHeight - ((valU / maxRapid).toFloat() * chartHeight * 0.45f)
                    drawContext.canvas.nativeCanvas.drawText(
                        "%.0f".format(valU),
                        leftMargin + chartWidth + 6.dp.toPx(),
                        yPos + 3.dp.toPx(),
                        yInsulinTextPaint
                    )
                }

                agpData.forEachIndexed { i, pt ->
                    val x = leftMargin + panX + (i + 0.5f) * (chartWidth * scale / 24f)
                    if (x in leftMargin..(leftMargin + chartWidth)) {
                        if (pt.avgRapidU > 0) {
                            val barH = (pt.avgRapidU / maxRapid).toFloat() * (chartHeight * 0.45f)
                            drawRect(
                                color = ColorRapidCyan.copy(alpha = 0.85f),
                                topLeft = Offset(x - barWidth / 2f, topMargin + chartHeight - barH),
                                size = Size(barWidth, barH)
                            )
                        }
                    }
                }

                // Curva de IOB activa (Violeta)
                val iobPath = Path()
                val maxIob = agpData.maxOfOrNull { it.avgRapidIob }?.coerceAtLeast(1.0) ?: 1.0
                agpData.forEachIndexed { i, pt ->
                    if (pt.avgRapidIob > 0.01) {
                        val x = leftMargin + panX + (i / 23f) * chartWidth * scale
                        val iobH = (pt.avgRapidIob / maxIob).toFloat() * (chartHeight * 0.5f)
                        val y = topMargin + chartHeight - iobH
                        if (iobPath.isEmpty) iobPath.moveTo(x, y) else iobPath.lineTo(x, y)
                    }
                }
                if (!iobPath.isEmpty) {
                    drawPath(
                        path = iobPath,
                        color = ColorIobViolet,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        )
                    )
                }

                // 4. BANDS DE PERCENTILES PARA DATOS CALIBRADOS
                drawPercentileBand(
                    agpData = agpData,
                    lowSelector = { it.p10 },
                    highSelector = { it.p90 },
                    leftMargin = leftMargin,
                    topMargin = topMargin,
                    chartWidth = chartWidth * scale,
                    chartHeight = chartHeight,
                    panX = panX,
                    minG = minG,
                    rangeG = rangeG,
                    color = ColorP1090LightBlue
                )

                drawPercentileBand(
                    agpData = agpData,
                    lowSelector = { it.p25 },
                    highSelector = { it.p75 },
                    leftMargin = leftMargin,
                    topMargin = topMargin,
                    chartWidth = chartWidth * scale,
                    chartHeight = chartHeight,
                    panX = panX,
                    minG = minG,
                    rangeG = rangeG,
                    color = ColorP2575MidBlue
                )

                // 5. MEDIANA CALIBRADA (P50)
                drawMedianCurve(
                    agpData = agpData,
                    leftMargin = leftMargin,
                    topMargin = topMargin,
                    chartWidth = chartWidth * scale,
                    chartHeight = chartHeight,
                    panX = panX,
                    minG = minG,
                    rangeG = rangeG,
                    color = ColorCalibratedBlue,
                    isDashed = false
                )

                // 6. MEDIANA RAW (SI ESTÁ COMPARANDO)
                if (compareRawAndCalibrated && !rawAgpData.isNullOrEmpty()) {
                    drawMedianCurve(
                        agpData = rawAgpData,
                        leftMargin = leftMargin,
                        topMargin = topMargin,
                        chartWidth = chartWidth * scale,
                        chartHeight = chartHeight,
                        panX = panX,
                        minG = minG,
                        rangeG = rangeG,
                        color = ColorRawOrange,
                        isDashed = true
                    )
                }

                // 7. INDICADOR DE HORA SELECCIONADA
                selectedHour?.let { hr ->
                    val relX = hr / 23f
                    val selX = leftMargin + panX + (relX * chartWidth * scale)
                    if (selX in leftMargin..(leftMargin + chartWidth)) {
                        drawLine(
                            color = ColorCalibratedBlue,
                            start = Offset(selX, topMargin),
                            end = Offset(selX, topMargin + chartHeight),
                            strokeWidth = 2.dp.toPx()
                        )

                        agpData.getOrNull(hr)?.let { pt ->
                            val calY = topMargin + chartHeight - ((pt.median.toFloat().coerceIn(minG, maxG) - minG) / rangeG * chartHeight)
                            drawCircle(color = ColorCalibratedBlue, radius = 5.dp.toPx(), center = Offset(selX, calY))
                            drawCircle(color = Color.White, radius = 2.5.dp.toPx(), center = Offset(selX, calY))
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Fila de Leyendas organizadas en 2 líneas
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendItem(color = ColorP1090LightBlue, label = "P10–90%")
                LegendItem(color = ColorP2575MidBlue, label = "P25–75%")
                LegendItem(color = ColorCalibratedBlue, label = "Mediana")
                if (compareRawAndCalibrated && !rawAgpData.isNullOrEmpty()) {
                    LegendItem(color = ColorRawOrange, label = "Mediana Raw")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendItem(color = ColorRapidCyan, label = stringResource(R.string.report_legend_rapid))
                LegendItem(color = ColorIobViolet, label = stringResource(R.string.report_legend_iob))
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
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.report_agp_profile_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { showFullScreenDialog = false }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }

                    AgpChartComponent(
                        agpData = agpData,
                        rawAgpData = rawAgpData,
                        compareRawAndCalibrated = compareRawAndCalibrated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        isFullScreen = true
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawPercentileBand(
    agpData: List<AgpPoint>,
    lowSelector: (AgpPoint) -> Double,
    highSelector: (AgpPoint) -> Double,
    leftMargin: Float,
    topMargin: Float,
    chartWidth: Float,
    chartHeight: Float,
    panX: Float,
    minG: Float,
    rangeG: Float,
    color: Color
) {
    if (agpData.isEmpty()) return
    val maxG = minG + rangeG
    val path = Path()

    // Curva superior (valores altos)
    agpData.forEachIndexed { i, pt ->
        val x = leftMargin + panX + (i / 23f) * chartWidth
        val highVal = highSelector(pt).toFloat().coerceIn(minG, maxG)
        val y = topMargin + chartHeight - ((highVal - minG) / rangeG * chartHeight)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }

    // Curva inferior invertida (valores bajos)
    for (i in agpData.indices.reversed()) {
        val pt = agpData[i]
        val x = leftMargin + panX + (i / 23f) * chartWidth
        val lowVal = lowSelector(pt).toFloat().coerceIn(minG, maxG)
        val y = topMargin + chartHeight - ((lowVal - minG) / rangeG * chartHeight)
        path.lineTo(x, y)
    }

    path.close()
    drawPath(path = path, color = color)
}

private fun DrawScope.drawMedianCurve(
    agpData: List<AgpPoint>,
    leftMargin: Float,
    topMargin: Float,
    chartWidth: Float,
    chartHeight: Float,
    panX: Float,
    minG: Float,
    rangeG: Float,
    color: Color,
    isDashed: Boolean
) {
    if (agpData.isEmpty()) return
    val maxG = minG + rangeG
    val path = Path()

    agpData.forEachIndexed { i, pt ->
        val medianVal = pt.median.toFloat()
        if (medianVal > 0) {
            val x = leftMargin + panX + (i / 23f) * chartWidth
            val y = topMargin + chartHeight - ((medianVal.coerceIn(minG, maxG) - minG) / rangeG * chartHeight)
            if (path.isEmpty) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    val style = if (isDashed) {
        Stroke(
            width = 2.5f.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )
    } else {
        Stroke(width = 2.5f.dp.toPx())
    }

    drawPath(path = path, color = color, style = style)
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = MaterialTheme.shapes.extraSmall)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AgpInspectChip(
    dotColor: Color,
    label: String,
    value: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(color = dotColor, shape = CircleShape)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = dotColor
            )
        }
    }
}
