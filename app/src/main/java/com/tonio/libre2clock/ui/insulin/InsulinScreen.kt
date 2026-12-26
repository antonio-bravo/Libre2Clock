package com.tonio.libre2clock.ui.insulin

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import com.tonio.libre2clock.ui.icons.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.InsulinType
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.InsulinProcessor
import kotlin.math.roundToInt
import com.tonio.libre2clock.ui.components.DateHourMinuteInput
import com.tonio.libre2clock.ui.settings.SettingsViewModel
import com.tonio.libre2clock.util.GlucoseUnitConverter
import com.tonio.libre2clock.util.SectionPerfTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.system.measureTimeMillis

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsulinHubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onNavigateToLogs: () -> Unit
) {
    val doses by viewModel.insulinDoses.collectAsStateWithLifecycle()
    val rapidDurationMins by viewModel.rapidDurationMins.collectAsStateWithLifecycle()
    val slowDurationMins by viewModel.slowDurationMins.collectAsStateWithLifecycle()
    val icRuleConstant by viewModel.icRuleConstant.collectAsStateWithLifecycle()
    val isfRuleConstant by viewModel.isfRuleConstant.collectAsStateWithLifecycle()
    val manualTdi by viewModel.manualTdi.collectAsStateWithLifecycle()
    val manualIsf by viewModel.manualIsf.collectAsStateWithLifecycle()
    val targetGlucose by viewModel.targetGlucose.collectAsStateWithLifecycle()
    val currentGlucoseData by viewModel.currentGlucose.collectAsStateWithLifecycle()
    val useCalibratedForAlarms by viewModel.useCalibratedForAlarms.collectAsStateWithLifecycle()
    val deductIobForBolus by viewModel.deductIobForBolus.collectAsStateWithLifecycle()
    val isFollowerMode by viewModel.isFollowerMode.collectAsStateWithLifecycle()
    val bolusTimeProfiles by viewModel.bolusTimeProfiles.collectAsStateWithLifecycle()
    val glucoseUnit by viewModel.glucoseUnit.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }

    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowTick = System.currentTimeMillis()
        }
    }

    val tdiCalculationDays by viewModel.tdiCalculationDays.collectAsStateWithLifecycle()
    val calculatedTdi = remember(doses, tdiCalculationDays) { InsulinProcessor.calculateAverageDaily(doses, tdiCalculationDays) }
    val tdi = manualTdi ?: calculatedTdi
    val calculatedIsf = if (tdi > 0) isfRuleConstant.toDouble() / tdi else 0.0
    val resolvedParams = remember(tdi, icRuleConstant, isfRuleConstant, manualIsf, targetGlucose, bolusTimeProfiles, nowTick) {
        InsulinProcessor.resolveBolusParams(
            tdi = tdi,
            icConstant = icRuleConstant,
            isfConstant = isfRuleConstant,
            manualIsf = manualIsf,
            defaultTargetGlucose = targetGlucose,
            profiles = bolusTimeProfiles
        )
    }
    val isf = resolvedParams.isf
    val icRatio = resolvedParams.icRatio
    val effectiveTargetGlucose = resolvedParams.targetGlucose
    val icRatioOverride = icRatio.takeIf { it > 0.0 }

    // OPTIMIZACIÓN: Partición en una sola pasada en lugar de dos filtros separados
    val (rapidDoses, slowDoses) = remember(doses) {
        doses.partition { it.type == InsulinType.RAPID }
    }

    val totalIOB = remember(doses, nowTick) { InsulinProcessor.calculateTotalIOB(doses) }
    val rapidIOB = remember(rapidDoses, nowTick) { InsulinProcessor.calculateTotalIOB(rapidDoses) }
    val slowIOB = remember(slowDoses, nowTick) { InsulinProcessor.calculateTotalIOB(slowDoses) }
    val activeThreads = remember(doses, nowTick) { doses.count { InsulinProcessor.calculateIOB(it) > 0 } }

    var isBasalExpiringSoon by remember { mutableStateOf(false) }
    LaunchedEffect(doses) {
        isBasalExpiringSoon = withContext(Dispatchers.Default) {
            InsulinProcessor.isBasalExpiringSoon(doses)
        }
    }

    val (suggestedUnitsRaw, suggestedUnitsCal) = remember(currentGlucoseData, tdi, isf, effectiveTargetGlucose, icRatioOverride, isBasalExpiringSoon, rapidIOB, deductIobForBolus) {
        val rawG = currentGlucoseData?.takeIf { !GlucoseProcessor.isMeasurementStale(it) }?.value
        val calG = currentGlucoseData?.takeIf { !GlucoseProcessor.isMeasurementStale(it) }?.calibratedValue ?: rawG

        val rawUnits = rawG?.let {
            InsulinProcessor.getSuggestedBolusDetailed(
                carbs = 0.0,
                currentGlucose = it,
                targetGlucose = effectiveTargetGlucose,
                tdi = tdi,
                icConstant = icRuleConstant,
                isf = isf,
                isBasalExpiringSoon = isBasalExpiringSoon,
                iob = rapidIOB,
                deductIob = deductIobForBolus,
                icRatioOverride = icRatioOverride
            ).takeIf { b -> b.hasValidParams }?.total
        }
        val calUnits = calG?.let {
            InsulinProcessor.getSuggestedBolusDetailed(
                carbs = 0.0,
                currentGlucose = it,
                targetGlucose = effectiveTargetGlucose,
                tdi = tdi,
                icConstant = icRuleConstant,
                isf = isf,
                isBasalExpiringSoon = isBasalExpiringSoon,
                iob = rapidIOB,
                deductIob = deductIobForBolus,
                icRatioOverride = icRatioOverride
            ).takeIf { b -> b.hasValidParams }?.total
        }
        rawUnits to calUnits
    }

    val today = LocalDate.now()
    // OPTIMIZACIÓN: 'today' añadido a las claves de remember para recalcular si cambia el día
    val todayTotal = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today) }
    val todayRapid = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today, InsulinType.RAPID) }
    val todaySlow = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today, InsulinType.SLOW) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.insulin_hub_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            if (!isFollowerMode) {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_insulin_dose))
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                ActiveInsulinCard(
                    total = totalIOB,
                    rapid = rapidIOB,
                    slow = slowIOB,
                    fs = isf,
                    activeThreads = activeThreads,
                    isManualFs = manualIsf != null,
                    calculatedTdi = calculatedTdi,
                    calculatedIsf = calculatedIsf,
                    todayTotal = todayTotal,
                    isManualTdi = manualTdi != null,
                    tdiCalculationDays = tdiCalculationDays,
                    glucoseUnit = glucoseUnit
                )
            }
            item {
                InsulinSummaryCard(
                    tdi = tdi,
                    calculatedTdi = calculatedTdi,
                    isf = isf,
                    calculatedIsf = calculatedIsf,
                    icRatio = icRatio,
                    todayTotal = todayTotal,
                    isManualTdi = manualTdi != null,
                    isManualIsf = manualIsf != null,
                    glucoseUnit = glucoseUnit
                )
            }
            item {
                BolusCalculatorCard(
                    tdi = tdi,
                    calculatedTdi = calculatedTdi,
                    icRatio = icRatio,
                    isf = isf,
                    calculatedIsf = calculatedIsf,
                    manualIsf = manualIsf,
                    manualTdi = manualTdi,
                    icConstant = icRuleConstant,
                    isfConstant = isfRuleConstant,
                    targetGlucose = effectiveTargetGlucose,
                    currentGlucose = currentGlucoseData,
                    doses = doses,
                    rapidIOB = rapidIOB,
                    deductIobForBolus = deductIobForBolus,
                    viewModel = viewModel,
                    isBasalExpiringSoon = isBasalExpiringSoon,
                    useCalibratedForAlarms = useCalibratedForAlarms,
                    icRatioOverride = icRatioOverride,
                    activeProfileName = resolvedParams.activeProfileName,
                    glucoseUnit = glucoseUnit
                )
            }
            item { TodayStatsCard(todayRapid, todaySlow) }
            item {
                Button(
                    onClick = onNavigateToLogs,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Icon(Icons.Filled.History, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.insulin_view_logs))
                }
            }
            item {
                AdvancedSettingsCard(
                    rapidDurationMins,
                    slowDurationMins,
                    icRuleConstant,
                    isfRuleConstant,
                    manualTdi,
                    manualIsf,
                    viewModel
                )
            }
            item { Spacer(modifier = Modifier.height(80.dp)) }
        }
    }

    if (showAddDialog) {
        val capillaryReadings by viewModel.capillaryReadings.collectAsStateWithLifecycle()
        InsulinDoseDialog(
            rapidDuration = rapidDurationMins,
            slowDuration = slowDurationMins,
            suggestedUnits = suggestedUnitsRaw,
            suggestedUnitsCal = suggestedUnitsCal,
            isf = isf,
            tdi = tdi,
            icConstant = icRuleConstant,
            targetGlucose = effectiveTargetGlucose,
            icRatioOverride = icRatioOverride,
            currentGlucose = currentGlucoseData,
            capillaryReadings = capillaryReadings,
            isBasalExpiringSoon = isBasalExpiringSoon,
            rapidIOB = rapidIOB,
            deductIobForBolus = deductIobForBolus,
            onDeductIobChange = viewModel::updateDeductIobForBolus,
            glucoseUnit = glucoseUnit,
            onDismiss = { showAddDialog = false },
            onConfirm = {
                viewModel.addInsulinDose(it)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun InsulinSummaryCard(
    tdi: Double, calculatedTdi: Double, isf: Double, calculatedIsf: Double,
    icRatio: Double, todayTotal: Double, isManualTdi: Boolean, isManualIsf: Boolean,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = stringResource(R.string.insulin_summary_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.insulin_tdi_full), style = MaterialTheme.typography.labelSmall)
                    Text(text = String.format(Locale.US, "%.1f U", tdi), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(text = if (isManualTdi) stringResource(R.string.insulin_manual) else stringResource(R.string.insulin_auto_30d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.insulin_isf_full), style = MaterialTheme.typography.labelSmall)
                    Text(text = GlucoseUnitConverter.formatDouble(isf, glucoseUnit, 1, 1), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(text = if (isManualIsf) stringResource(R.string.insulin_manual) else stringResource(R.string.insulin_calculated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.insulin_ic_full), style = MaterialTheme.typography.labelSmall)
                    Text(text = String.format(Locale.US, "%.1f g/U", icRatio), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(text = stringResource(R.string.insulin_calculated_with_tdi), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.insulin_daily_total_today_label), style = MaterialTheme.typography.labelSmall)
                    Text(text = String.format(Locale.US, "%.1f U", todayTotal), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(text = stringResource(R.string.insulin_tdi_calc_short, calculatedTdi), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
                }
            }
            Text(
                text = if (glucoseUnit == GlucoseUnit.MG_DL) {
                    stringResource(R.string.insulin_isf_calc_val, calculatedIsf)
                } else {
                    "ISF: ${GlucoseUnitConverter.formatDouble(calculatedIsf, glucoseUnit, 1, 1)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}/U"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
fun ActiveInsulinCard(
    total: Double, rapid: Double, slow: Double, fs: Double, activeThreads: Int,
    isManualFs: Boolean, calculatedTdi: Double, calculatedIsf: Double, todayTotal: Double, isManualTdi: Boolean,
    tdiCalculationDays: Int = 30,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = stringResource(R.string.insulin_active_total), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.insulin_active_units, total), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(text = stringResource(R.string.insulin_active_split, rapid, slow), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            Text(text = stringResource(R.string.insulin_active_threads, activeThreads), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
            Text(text = stringResource(R.string.insulin_daily_total_today_val, todayTotal), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.1f), shape = MaterialTheme.shapes.small) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val formattedFs = if (fs > 0.0) {
                        if (glucoseUnit == GlucoseUnit.MMOL_L) {
                            GlucoseUnitConverter.formatDouble(fs, glucoseUnit, 1, 0)
                        } else if (fs % 1.0 == 0.0) String.format(Locale.US, "%.0f", fs) else String.format(Locale.US, "%.1f", fs)
                    } else {
                        "--"
                    }
                    Text(text = stringResource(R.string.dash_fs_label, formattedFs), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = if (isManualFs) stringResource(R.string.insulin_manual) else stringResource(R.string.insulin_calculated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                }
            }
            Text(text = "TDI (${tdiCalculationDays}d): ${String.format(Locale.US, "%.1f", calculatedTdi)} U ${if (isManualTdi) "(${stringResource(R.string.insulin_manual)})" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
            Text(
                text = if (glucoseUnit == GlucoseUnit.MG_DL) {
                    stringResource(R.string.insulin_isf_auto_from_tdi, calculatedIsf)
                } else {
                    "Auto ISF: ${GlucoseUnitConverter.formatDouble(calculatedIsf, glucoseUnit, 1, 1)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}/U"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
            )
        }
    }
}

@Suppress("DEPRECATION")
@Composable
fun BolusCalculatorCard(
    tdi: Double, calculatedTdi: Double, icRatio: Double, isf: Double, calculatedIsf: Double,
    manualIsf: Double?, manualTdi: Double?, icConstant: Int, isfConstant: Int,
    targetGlucose: Int, currentGlucose: GlucoseMeasurement?, doses: List<InsulinDose>,
    rapidIOB: Double, deductIobForBolus: Boolean,
    viewModel: SettingsViewModel, isBasalExpiringSoon: Boolean, useCalibratedForAlarms: Boolean,
    icRatioOverride: Double? = null, activeProfileName: String? = null,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL
) {
    var carbsText by remember { mutableStateOf("") }
    val isCurrentGlucoseStale = remember(currentGlucose) {
        currentGlucose != null && GlucoseProcessor.isMeasurementStale(currentGlucose)
    }

    val initialGlucoseText = remember(currentGlucose, glucoseUnit, isCurrentGlucoseStale) {
        if (isCurrentGlucoseStale) return@remember ""
        val real = currentGlucose?.value ?: 0
        val cal = currentGlucose?.calibratedValue ?: 0
        formatGlucoseInputForUnit(real, cal, glucoseUnit)
    }
    var glucoseText by remember(initialGlucoseText) { mutableStateOf(initialGlucoseText) }

    // Debounce en glucosa objetivo para no recortar mientras el usuario teclea (ej. "100" -> "1" -> 60)
    var targetGlucoseText by remember(targetGlucose, glucoseUnit) {
        mutableStateOf(
            if (glucoseUnit == GlucoseUnit.MMOL_L) GlucoseUnitConverter.formatValue(targetGlucose, glucoseUnit)
            else targetGlucose.toString()
        )
    }
    LaunchedEffect(targetGlucoseText, glucoseUnit) {
        delay(500)
        val parsedMgDl = if (glucoseUnit == GlucoseUnit.MMOL_L) {
            targetGlucoseText.replace(',', '.').toDoubleOrNull()?.let { GlucoseUnitConverter.mmolToMgDl(it) }
        } else {
            targetGlucoseText.toIntOrNull()
        }
        if (parsedMgDl != null && parsedMgDl in 60..180 && parsedMgDl != targetGlucose) {
            viewModel.updateTargetGlucose(parsedMgDl)
        }
    }

    // OPTIMIZACIÓN: Derivación de estado en lugar de LaunchedEffect para el slider
    val carbsFloat = carbsText.toFloatOrNull() ?: 0f
    var applyBasalBoost by remember(isBasalExpiringSoon) { mutableStateOf(isBasalExpiringSoon) }

    val suggestedResults = remember(carbsText, glucoseText, glucoseUnit, tdi, applyBasalBoost, isf, targetGlucose, icConstant, icRatioOverride, rapidIOB, deductIobForBolus) {
        val carbs = carbsText.toDoubleOrNull() ?: 0.0
        val (realG, calG) = parseGlucoseInputToMgDl(glucoseText, glucoseUnit)

        val breakdownReal = InsulinProcessor.getSuggestedBolusDetailed(carbs, realG, targetGlucose, tdi, icConstant, isf, applyBasalBoost, rapidIOB, deductIobForBolus, icRatioOverride)
        val breakdownCal = if (calG == realG) breakdownReal else
            InsulinProcessor.getSuggestedBolusDetailed(carbs, calG, targetGlucose, tdi, icConstant, isf, applyBasalBoost, rapidIOB, deductIobForBolus, icRatioOverride)

        Triple(realG, calG, breakdownReal to breakdownCal)
    }

    val baseSuggestedResults = remember(carbsText, glucoseText, glucoseUnit, tdi, isBasalExpiringSoon, isf, targetGlucose, icConstant, icRatioOverride, rapidIOB, deductIobForBolus) {
        if (!isBasalExpiringSoon) return@remember null
        val carbs = carbsText.toDoubleOrNull() ?: 0.0
        val (realG, calG) = parseGlucoseInputToMgDl(glucoseText, glucoseUnit)

        val baseReal = InsulinProcessor.getSuggestedBolusDetailed(carbs, realG, targetGlucose, tdi, icConstant, isf, false, rapidIOB, deductIobForBolus, icRatioOverride)
        val baseCal = if (calG == realG) baseReal else
            InsulinProcessor.getSuggestedBolusDetailed(carbs, calG, targetGlucose, tdi, icConstant, isf, false, rapidIOB, deductIobForBolus, icRatioOverride)

        baseReal to baseCal
    }

    val capillaryReadings by viewModel.capillaryReadings.collectAsStateWithLifecycle()
    val latestCapillary = remember(capillaryReadings) { capillaryReadings.firstOrNull() }
    var showBreakdownDetails by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = stringResource(R.string.calc_bolus_helper), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (!activeProfileName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.bolus_profiles_active_badge, activeProfileName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = it.filter { char -> char.isDigit() || char == '.' } },
                    label = { Text(stringResource(R.string.calc_carbs_label)) },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = glucoseText,
                    onValueChange = { glucoseText = filterGlucoseInputForUnit(it, glucoseUnit) },
                    label = {
                        Text(
                            if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.calc_glucose_label)
                            else "${stringResource(R.string.calc_glucose_label).substringBefore(" (")} (${GlucoseUnitConverter.unitLabel(glucoseUnit)})"
                        )
                    },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = if (glucoseUnit == GlucoseUnit.MMOL_L) KeyboardType.Decimal else KeyboardType.Number),
                    placeholder = { Text(stringResource(R.string.insulin_placeholder_real_offset)) }
                )
            }

            if (isCurrentGlucoseStale) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.calc_stale_glucose_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            latestCapillary?.let { cap ->
                Spacer(modifier = Modifier.height(4.dp))
                AssistChip(
                    onClick = {
                        glucoseText = if (glucoseUnit == GlucoseUnit.MMOL_L) {
                            GlucoseUnitConverter.formatValue(cap.value, glucoseUnit)
                        } else {
                            cap.value.toString()
                        }
                    },
                    label = {
                        Text(
                            if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.calc_latest_capillary_chip, cap.value)
                            else "🩸 ${GlucoseUnitConverter.formatValue(cap.value, glucoseUnit)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}"
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Slider(
                value = carbsFloat.coerceIn(0f, 150f),
                onValueChange = { newValue ->
                    carbsText = if (newValue < 0.5f) "" else String.format(Locale.US, "%.0f", newValue)
                },
                valueRange = 0f..150f,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))
            
            OutlinedTextField(
                value = targetGlucoseText,
                onValueChange = { targetGlucoseText = it.filter { c -> c.isDigit() || (glucoseUnit == GlucoseUnit.MMOL_L && (c == '.' || c == ',')) } },
                label = {
                    Text(
                        if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.settings_target_glucose)
                        else "${stringResource(R.string.settings_target_glucose).substringBefore(" (")} (${GlucoseUnitConverter.unitLabel(glucoseUnit)})"
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = if (glucoseUnit == GlucoseUnit.MMOL_L) KeyboardType.Decimal else KeyboardType.Number)
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = deductIobForBolus,
                    onCheckedChange = { viewModel.updateDeductIobForBolus(it) }
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.calc_deduct_iob_label, rapidIOB),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.calc_deduct_iob_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val (realG, calG, breakdowns) = suggestedResults
            val (bReal, bCal) = breakdowns
            val isDual = realG != calG && realG > 0

            if (isBasalExpiringSoon) {
                val fmt2 = { v: Double -> String.format(Locale.US, "%.2f", Math.floor(v * 100) / 100.0) }
                val fmtDual = { r: Double, c: Double ->
                    if (isDual) "${fmt2(r)}(${fmt2(c)})" else fmt2(r)
                }
                val baseR = baseSuggestedResults?.first?.total ?: bReal.total
                val baseC = baseSuggestedResults?.second?.total ?: bCal.total
                val surR = maxOf(0.0, bReal.total - baseR)
                val surC = maxOf(0.0, bCal.total - baseC)

                Spacer(modifier = Modifier.height(8.dp))
                BasalBoostCheckboxCard(
                    checked = applyBasalBoost,
                    onCheckedChange = { applyBasalBoost = it },
                    baseUnitsStr = fmtDual(baseR, baseC),
                    surchargeStr = fmtDual(surR, surC)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            
            val hasValidBolusParams = bReal.hasValidParams && bCal.hasValidParams
            val formatValue = { v: Double -> (Math.floor(v * 100) / 100.0) }
            val suggestedText = if (!hasValidBolusParams) {
                "--"
            } else if (isDual) {
                "${String.format(Locale.US, "%.2f", formatValue(bReal.total))}(${String.format(Locale.US, "%.2f", formatValue(bCal.total))})"
            } else {
                String.format(Locale.US, "%.2f", formatValue(bReal.total))
            }

            if (!hasValidBolusParams) {
                Text(
                    text = stringResource(R.string.calc_no_tdi_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            
            var showLogDialog by remember { mutableStateOf(false) }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedContent(
                        targetState = suggestedText,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "suggested_units_anim",
                        modifier = Modifier.weight(1f)
                    ) { targetUnits ->
                        Text(
                            text = stringResource(R.string.calc_suggested_bolus_dual, targetUnits),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { showLogDialog = true }, enabled = hasValidBolusParams) {
                        Icon(Icons.Default.AddCircle, contentDescription = "Log Suggested Dose")
                    }
                }
                
                if (showLogDialog) {
                    val initialUnits = if (useCalibratedForAlarms) bCal.total else bReal.total
                    val rapidDuration by viewModel.rapidDurationMins.collectAsStateWithLifecycle()
                    val slowDuration by viewModel.slowDurationMins.collectAsStateWithLifecycle()
                    
                    InsulinDoseDialog(
                        initialDose = InsulinDose(
                            units = (Math.floor(initialUnits * 100) / 100.0),
                            timestamp = "",
                            type = InsulinType.RAPID,
                            durationMinutes = 0,
                            carbs = carbsText.toDoubleOrNull()
                        ),
                        rapidDuration = rapidDuration,
                        slowDuration = slowDuration,
                        suggestedUnits = bReal.total,
                        suggestedUnitsCal = bCal.total,
                        isf = isf,
                        tdi = tdi,
                        icConstant = icConstant,
                        targetGlucose = targetGlucose,
                        icRatioOverride = icRatioOverride,
                        currentGlucose = currentGlucose,
                        capillaryReadings = capillaryReadings,
                        isBasalExpiringSoon = isBasalExpiringSoon,
                        initialBasalBoost = applyBasalBoost,
                        rapidIOB = rapidIOB,
                        deductIobForBolus = deductIobForBolus,
                        onDeductIobChange = viewModel::updateDeductIobForBolus,
                        onDismiss = { showLogDialog = false },
                        onConfirm = {
                            viewModel.addInsulinDose(it)
                            showLogDialog = false
                        }
                    )
                }
                
                if (isDual) {
                    Text(
                        text = "R: (HC: %.2f + Corr: %.2f) | O: (HC: %.2f + Corr: %.2f)".format(Locale.US, bReal.carbDose, bReal.correctionDose, bCal.carbDose, bCal.correctionDose),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.calc_breakdown_label, bReal.carbDose, bReal.correctionDose),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }

                TextButton(
                    onClick = { showBreakdownDetails = !showBreakdownDetails },
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = if (showBreakdownDetails) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (showBreakdownDetails) stringResource(R.string.calc_breakdown_collapse) else stringResource(R.string.calc_breakdown_expand),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                if (showBreakdownDetails) {
                    val activeBreakdown = if (useCalibratedForAlarms && isDual) bCal else bReal
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), MaterialTheme.shapes.small)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.calc_breakdown_carbs_detail, icRatio, activeBreakdown.carbDose),
                            style = MaterialTheme.typography.bodySmall
                        )
                        val corrG = if (useCalibratedForAlarms && isDual) calG else realG
                        val corrText = if (glucoseUnit == GlucoseUnit.MG_DL) {
                            stringResource(R.string.calc_breakdown_corr_detail, corrG, targetGlucose, isf, activeBreakdown.correctionDose)
                        } else {
                            val uLabel = GlucoseUnitConverter.unitLabel(glucoseUnit)
                            "🎯 ${GlucoseUnitConverter.formatValue(corrG, glucoseUnit)} -> ${GlucoseUnitConverter.formatValue(targetGlucose, glucoseUnit)} $uLabel | FS ${GlucoseUnitConverter.formatDouble(isf, glucoseUnit, 1, 1)}: ${String.format(Locale.US, "%.2f", activeBreakdown.correctionDose)} U"
                        }
                        Text(
                            text = corrText,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (applyBasalBoost) {
                            val basalSurcharge = (activeBreakdown.carbDose + activeBreakdown.correctionDose) * 0.20
                            Text(
                                text = stringResource(R.string.calc_breakdown_basal_detail, basalSurcharge),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (deductIobForBolus && activeBreakdown.appliedIob > 0) {
                            Text(
                                text = stringResource(R.string.calc_breakdown_iob_detail, activeBreakdown.appliedIob),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
            
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            
            Text(text = stringResource(R.string.calc_ic_ratio, icConstant, icRatio), style = MaterialTheme.typography.labelMedium)
            Text(text = stringResource(R.string.calc_isf, isf) + " " + if (manualIsf != null) stringResource(R.string.insulin_manual) else stringResource(R.string.insulin_calculated), style = MaterialTheme.typography.labelMedium)
            Text(text = stringResource(R.string.insulin_isf_auto_from_tdi, calculatedIsf), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(text = stringResource(R.string.insulin_tdi_used_val, tdi, if (manualTdi != null) stringResource(R.string.insulin_manual) else stringResource(R.string.insulin_auto_30d)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(text = stringResource(R.string.insulin_tdi_calc_30d_val, calculatedTdi), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
fun TodayStatsCard(rapid: Double, slow: Double) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = stringResource(R.string.insulin_today_stats), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = stringResource(R.string.insulin_total_breakdown, rapid + slow, rapid, slow), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun AdvancedSettingsCard(
    rapidMin: Int, slowMin: Int, icC: Int, isfC: Int, mTdi: Double?, mIsf: Double?, viewModel: SettingsViewModel
) {
    var tdiText by remember(mTdi) {
        mutableStateOf(mTdi?.let { if (it % 1.0 == 0.0) "%.0f".format(Locale.US, it) else it.toString() } ?: "40")
    }
    var isfText by remember(mIsf) {
        mutableStateOf(mIsf?.let { if (it % 1.0 == 0.0) "%.0f".format(Locale.US, it) else it.toString() } ?: "45")
    }

    // OPTIMIZACIÓN: Debounce para evitar escrituras excesivas en DataStore mientras el usuario escribe
    LaunchedEffect(tdiText) {
        if (mTdi != null) {
            delay(600)
            tdiText.toDoubleOrNull()?.let { viewModel.updateManualTdi(it) }
        }
    }
    LaunchedEffect(isfText) {
        if (mIsf != null) {
            delay(600)
            isfText.toDoubleOrNull()?.let { viewModel.updateManualIsf(it) }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text = stringResource(R.string.settings_advanced_insulin), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            DurationInput(stringResource(R.string.settings_rapid_duration), rapidMin, viewModel::updateRapidDuration)
            DurationInput(stringResource(R.string.settings_slow_duration), slowMin, viewModel::updateSlowDuration)

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp)

            OutlinedTextField(
                value = icC.toString(),
                onValueChange = { it.toIntOrNull()?.let(viewModel::updateIcRuleConstant) },
                label = { Text(stringResource(R.string.settings_ic_rule)) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            OutlinedTextField(
                value = isfC.toString(),
                onValueChange = { it.toIntOrNull()?.let(viewModel::updateIsfRuleConstant) },
                label = { Text(stringResource(R.string.settings_isf_rule)) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_manual_tdi),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(
                        checked = mTdi != null,
                        onCheckedChange = { isEnabled ->
                            if (!isEnabled) {
                                viewModel.updateManualTdi(null)
                            } else {
                                val valToSet = tdiText.toDoubleOrNull() ?: 40.0
                                tdiText = if (valToSet % 1.0 == 0.0) "%.0f".format(Locale.US, valToSet) else valToSet.toString()
                                viewModel.updateManualTdi(valToSet)
                            }
                        }
                    )
                }
                if (mTdi != null) {
                    OutlinedTextField(
                        value = tdiText,
                        onValueChange = { tdiText = it },
                        label = { Text(stringResource(R.string.insulin_manual_tdi_value_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { tdiText.toDoubleOrNull()?.let { viewModel.updateManualTdi(it) } })
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_manual_isf),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(
                        checked = mIsf != null,
                        onCheckedChange = { isEnabled ->
                            if (!isEnabled) {
                                viewModel.updateManualIsf(null)
                            } else {
                                val valToSet = isfText.toDoubleOrNull() ?: 45.0
                                isfText = if (valToSet % 1.0 == 0.0) "%.0f".format(Locale.US, valToSet) else valToSet.toString()
                                viewModel.updateManualIsf(valToSet)
                            }
                        }
                    )
                }
                if (mIsf != null) {
                    OutlinedTextField(
                        value = isfText,
                        onValueChange = { isfText = it },
                        label = { Text(stringResource(R.string.insulin_manual_isf_value_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { isfText.toDoubleOrNull()?.let { viewModel.updateManualIsf(it) } })
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp)

            val tdiDays by viewModel.tdiCalculationDays.collectAsStateWithLifecycle()
            var tdiDaysText by remember(tdiDays) { mutableStateOf(tdiDays.toString()) }

            LaunchedEffect(tdiDaysText) {
                val parsed = tdiDaysText.toIntOrNull()
                if (parsed != null && parsed in 1..365 && parsed != tdiDays) {
                    delay(600)
                    viewModel.updateTdiCalculationDays(parsed)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.settings_tdi_days),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.settings_tdi_days_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1, 7, 14, 30, 90).forEach { presetDays ->
                        FilterChip(
                            selected = tdiDays == presetDays,
                            onClick = {
                                tdiDaysText = presetDays.toString()
                                viewModel.updateTdiCalculationDays(presetDays)
                            },
                            label = {
                                Text(
                                    text = if (presetDays == 14) "14d (ADA)" else "${presetDays}d",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = tdiDaysText,
                    onValueChange = { input ->
                        val digits = input.filter { it.isDigit() }
                        tdiDaysText = digits
                        digits.toIntOrNull()?.let {
                            if (it in 1..365) viewModel.updateTdiCalculationDays(it)
                        }
                    },
                    label = { Text(stringResource(R.string.settings_tdi_days_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        val parsed = tdiDaysText.toIntOrNull()?.coerceIn(1, 365) ?: 30
                        tdiDaysText = parsed.toString()
                        viewModel.updateTdiCalculationDays(parsed)
                    })
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp)

            val bolusTimeProfiles by viewModel.bolusTimeProfiles.collectAsStateWithLifecycle()
            var editingProfile by remember { mutableStateOf<BolusTimeProfile?>(null) }
            var showProfileDialog by remember { mutableStateOf(false) }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.bolus_profiles_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.bolus_profiles_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )

                if (bolusTimeProfiles.isEmpty()) {
                    Text(
                        text = stringResource(R.string.bolus_profile_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    bolusTimeProfiles.forEach { profile ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${profile.name.ifBlank { "${profile.startTime}–${profile.endTime}" }} (${profile.startTime}–${profile.endTime})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    val details = buildList {
                                        profile.icRatioOverride?.let { add("I:HC ${"%.1f".format(Locale.US, it)}") }
                                        profile.isfOverride?.let { add("ISF ${"%.0f".format(Locale.US, it)}") }
                                        profile.targetGlucoseOverride?.let { add("Obj $it") }
                                    }.joinToString(" • ")
                                    if (details.isNotEmpty()) {
                                        Text(
                                            text = details,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Switch(
                                    checked = profile.isEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.addOrUpdateBolusTimeProfile(profile.copy(isEnabled = enabled))
                                    }
                                )
                                IconButton(onClick = {
                                    editingProfile = profile
                                    showProfileDialog = true
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { viewModel.deleteBolusTimeProfile(profile.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        editingProfile = null
                        showProfileDialog = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.bolus_profiles_add))
                }
            }

            if (showProfileDialog) {
                BolusTimeProfileDialog(
                    initialProfile = editingProfile,
                    onDismiss = { showProfileDialog = false },
                    onSave = { saved ->
                        viewModel.addOrUpdateBolusTimeProfile(saved)
                        showProfileDialog = false
                    }
                )
            }
        }
    }
}

@Composable
private fun BolusTimeProfileDialog(
    initialProfile: BolusTimeProfile?,
    onDismiss: () -> Unit,
    onSave: (BolusTimeProfile) -> Unit
) {
    var name by remember { mutableStateOf(initialProfile?.name ?: "") }
    var startTime by remember { mutableStateOf(initialProfile?.startTime ?: "06:00") }
    var endTime by remember { mutableStateOf(initialProfile?.endTime ?: "12:00") }
    var icText by remember { mutableStateOf(initialProfile?.icRatioOverride?.toString() ?: "") }
    var isfText by remember { mutableStateOf(initialProfile?.isfOverride?.toString() ?: "") }
    var targetText by remember { mutableStateOf(initialProfile?.targetGlucoseOverride?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initialProfile == null) R.string.bolus_profiles_add else R.string.bolus_profiles_edit
                )
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.bolus_profile_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { startTime = it },
                        label = { Text(stringResource(R.string.settings_schedule_start)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { endTime = it },
                        label = { Text(stringResource(R.string.settings_schedule_end)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = icText,
                    onValueChange = { icText = it },
                    label = { Text(stringResource(R.string.bolus_profile_ic_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = isfText,
                    onValueChange = { isfText = it },
                    label = { Text(stringResource(R.string.bolus_profile_isf_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.bolus_profile_target_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val profile = BolusTimeProfile(
                        id = initialProfile?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.trim(),
                        startTime = startTime.trim(),
                        endTime = endTime.trim(),
                        isEnabled = initialProfile?.isEnabled ?: true,
                        icRatioOverride = icText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 },
                        isfOverride = isfText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 },
                        targetGlucoseOverride = targetText.toIntOrNull()?.takeIf { it > 0 }
                    )
                    onSave(profile)
                }
            ) {
                Text(stringResource(R.string.settings_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.emergency_btn_cancel))
            }
        }
    )
}

@Composable
fun DoseItem(dose: InsulinDose, onDelete: () -> Unit, onEdit: () -> Unit) {
    val iob = remember(dose) { InsulinProcessor.calculateIOB(dose) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                val typeLabel = if (dose.type == InsulinType.RAPID) stringResource(R.string.insulin_rapid_label) else stringResource(R.string.insulin_slow_label)
                Text(text = "${dose.units} U - $typeLabel" + (if (dose.carbs != null) " (${dose.carbs}g HC)" else ""), fontWeight = FontWeight.Bold)
                Text(text = dose.timestamp, style = MaterialTheme.typography.bodySmall)
                if (iob > 0) {
                    Text(text = String.format(Locale.US, "Active: %.2f U", iob), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            }
            Row {
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
            }
        }
    }
}

@Composable
fun InsulinDoseDialog(
    initialDose: InsulinDose? = null,
    rapidDuration: Int,
    slowDuration: Int,
    suggestedUnits: Double? = null,
    suggestedUnitsCal: Double? = null,
    isf: Double? = null,
    tdi: Double = 0.0,
    icConstant: Int = 450,
    targetGlucose: Int = 100,
    currentGlucose: GlucoseMeasurement? = null,
    capillaryReadings: List<com.tonio.libre2clock.data.model.CapillaryMeasurement> = emptyList(),
    isBasalExpiringSoon: Boolean = false,
    initialBasalBoost: Boolean = isBasalExpiringSoon,
    rapidIOB: Double = 0.0,
    deductIobForBolus: Boolean = false,
    onDeductIobChange: ((Boolean) -> Unit)? = null,
    icRatioOverride: Double? = null,
    glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    onDismiss: () -> Unit,
    onConfirm: (InsulinDose) -> Unit
) {
    var unitsText by remember { mutableStateOf(initialDose?.units?.toString() ?: "") }
    var carbsText by remember { mutableStateOf(initialDose?.carbs?.toString() ?: "") }
    var type by remember { mutableStateOf(initialDose?.type ?: InsulinType.RAPID) }
    var localDeductIob by remember(deductIobForBolus) { mutableStateOf(deductIobForBolus) }
    var applyBasalBoost by remember(initialBasalBoost) { mutableStateOf(initialBasalBoost) }
    var isEditingGlucose by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()

    val latestCapillary = remember(capillaryReadings) { capillaryReadings.firstOrNull() }
    
    // Texto formateado de glucosa sensor original (Dual: raw y calibrada con offset si difieren)
    val sensorGlucoseDisplay = remember(currentGlucose, glucoseUnit) {
        val raw = currentGlucose?.value ?: 0
        val cal = currentGlucose?.calibratedValue ?: raw
        if (raw > 0) GlucoseUnitConverter.formatDualValue(raw, cal, glucoseUnit) else "--"
    }

    val initialGlucoseStr = remember(currentGlucose, glucoseUnit) {
        val real = currentGlucose?.value ?: 0
        val cal = currentGlucose?.calibratedValue ?: 0
        if (currentGlucose != null && GlucoseProcessor.isMeasurementStale(currentGlucose)) ""
        else formatGlucoseInputForUnit(real, cal, glucoseUnit)
    }
    var customGlucoseText by remember(initialGlucoseStr) { mutableStateOf(initialGlucoseStr) }

    val computeSuggestedPair = { boost: Boolean ->
        val carbs = carbsText.toDoubleOrNull() ?: 0.0
        val (realG, calG) = parseGlucoseInputToMgDl(customGlucoseText, glucoseUnit)

        if ((realG > 0 || carbs > 0.0) && isf != null && (tdi > 0 || isf > 0 || (icRatioOverride != null && icRatioOverride > 0.0))) {
            val bReal = InsulinProcessor.getSuggestedBolusDetailed(carbs, realG, targetGlucose, tdi, icConstant, isf, boost, rapidIOB, localDeductIob, icRatioOverride)
            val bCal = if (calG == realG) bReal else InsulinProcessor.getSuggestedBolusDetailed(carbs, calG, targetGlucose, tdi, icConstant, isf, boost, rapidIOB, localDeductIob, icRatioOverride)
            if (bReal.hasValidParams && bCal.hasValidParams) Pair(bReal.total, bCal.total) else null
        } else if (suggestedUnits != null) {
            val factor = when {
                isBasalExpiringSoon && !boost -> 1.0 / 1.20
                !isBasalExpiringSoon && boost -> 1.20
                else -> 1.0
            }
            val baseRaw = suggestedUnits * factor
            val baseCal = (suggestedUnitsCal ?: suggestedUnits) * factor
            val finalRaw = if (localDeductIob && rapidIOB > 0) maxOf(0.0, baseRaw - rapidIOB) else baseRaw
            val finalCal = if (localDeductIob && rapidIOB > 0) maxOf(0.0, baseCal - rapidIOB) else baseCal
            Pair(finalRaw, finalCal)
        } else {
            null
        }
    }

    val computedSuggestedUnits = remember(customGlucoseText, glucoseUnit, carbsText, tdi, icConstant, icRatioOverride, isf, targetGlucose, applyBasalBoost, isBasalExpiringSoon, rapidIOB, localDeductIob, suggestedUnits, suggestedUnitsCal) {
        computeSuggestedPair(applyBasalBoost)
    }

    val baseSuggestedUnits = remember(customGlucoseText, glucoseUnit, carbsText, tdi, icConstant, icRatioOverride, isf, targetGlucose, isBasalExpiringSoon, rapidIOB, localDeductIob, suggestedUnits, suggestedUnitsCal) {
        computeSuggestedPair(false)
    }

    val unitsEntered = unitsText.toDoubleOrNull() ?: 0.0
    val totalRapidUnits = rapidIOB + (if (type == InsulinType.RAPID) unitsEntered else 0.0)

    val projectedGlucoseText = remember(customGlucoseText, glucoseUnit, currentGlucose, totalRapidUnits, isf) {
        val (customRealG, customCalG) = parseGlucoseInputToMgDl(customGlucoseText, glucoseUnit)

        val gRaw = if (customRealG > 0) customRealG else (currentGlucose?.let {
            if (it.value > 0) it.value
            else if (it.valueInMgPerDl > 0) it.valueInMgPerDl
            else it.calibratedValue
        } ?: 0)

        val gCal = if (customRealG > 0) customCalG else (currentGlucose?.let {
            if (it.calibratedValue > 0) it.calibratedValue else gRaw
        } ?: gRaw)

        val effectiveIsf = isf?.takeIf { it > 0.0 }

        if (gRaw > 0 && effectiveIsf != null) {
            val totalDrop = totalRapidUnits * effectiveIsf
            val predRaw = maxOf(0, (gRaw - totalDrop).roundToInt())
            val predCal = maxOf(0, (gCal - totalDrop).roundToInt())
            if (glucoseUnit == GlucoseUnit.MMOL_L) {
                GlucoseUnitConverter.formatDualValue(predRaw, predCal, glucoseUnit)
            } else {
                GlucoseProcessor.formatPredictedDualValue((gRaw - totalDrop).roundToInt(), (gCal - totalDrop).roundToInt())
            }
        } else {
            null
        }
    }
    
    val zone = ZoneId.systemDefault()
    val now = Instant.now().atZone(zone)

    // Parseo de fecha/hora
    val initialDateStr = initialDose?.timestamp?.substringBefore(" ")
    val parsedDate = initialDateStr?.let {
        runCatching { LocalDate.parse(it, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    } ?: now.toLocalDate()
    var doseDate by remember { mutableStateOf(parsedDate) }

    val initialTimeStr = initialDose?.timestamp?.substringAfter(" ", "")
    var doseHour by remember { 
        mutableStateOf(initialTimeStr?.substringBefore(":")?.takeIf { it.isNotBlank() } ?: now.hour.toString().padStart(2, '0')) 
    }
    var doseMinute by remember { 
        mutableStateOf(initialTimeStr?.substringAfter(":")?.takeIf { it.isNotBlank() } ?: now.minute.toString().padStart(2, '0')) 
    }

    val formatValue = { v: Double -> (Math.floor(v * 100) / 100.0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(if (initialDose == null) R.string.add_insulin_dose else R.string.edit_insulin_dose),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
            ) {
                if (type == InsulinType.RAPID) {
                    computedSuggestedUnits?.let { (rawUnits, calUnits) ->
                        val rawVal = maxOf(0.0, rawUnits)
                        val calVal = maxOf(0.0, calUnits)
                        val isDual = rawVal != calVal && (rawVal > 0 || calVal > 0)

                        val unitsStr = if (isDual) {
                            String.format(Locale.US, "%.2f(%.2f)", formatValue(rawVal), formatValue(calVal))
                        } else {
                            String.format(Locale.US, "%.2f", formatValue(rawVal))
                        }

                        val formattedIsf = if (isf != null && isf > 0.0) {
                            if (isf % 1.0 == 0.0) String.format(Locale.US, "%.0f", isf) else String.format(Locale.US, "%.1f", isf)
                        } else {
                            "--"
                        }

                        // CABECERA COMPACTA DE BOLO
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                // Fila 1: Unidades sugeridas + Botón Usar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.calc_suggested_bolus_title),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        AnimatedContent(
                                            targetState = unitsStr,
                                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                                            label = "dialog_suggested_units_anim"
                                        ) { animatedUnits ->
                                            Text(
                                                text = "$animatedUnits U",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val unitsToUse = calVal
                                            unitsText = String.format(Locale.US, "%.2f", formatValue(unitsToUse))
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(stringResource(R.string.insulin_use_suggested), fontWeight = FontWeight.Bold)
                                    }
                                }

                                Spacer(modifier = Modifier.height(2.dp))

                                // Fila 2: Glucosa usada para el cálculo y FS + Botón Editar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val currentDisplay = if (customGlucoseText.isNotBlank()) customGlucoseText else sensorGlucoseDisplay
                                    Text(
                                        text = stringResource(R.string.calc_glucose_compact, currentDisplay) + " · " + stringResource(R.string.dash_fs_label, formattedIsf),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )

                                    TextButton(
                                        onClick = { isEditingGlucose = !isEditingGlucose },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isEditingGlucose) Icons.Default.Close else Icons.Default.Edit,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = if (isEditingGlucose) stringResource(android.R.string.cancel) else stringResource(R.string.edit),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }

                                // Fila 3 (Opcional): Glucosa estimada si tiene valor positivo
                                if (projectedGlucoseText != null && projectedGlucoseText != "--") {
                                    Text(
                                        text = "${stringResource(R.string.predicted_glucose_label)} $projectedGlucoseText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 1.dp)
                                    )
                                }

                                // DESPLEGABLE: Editor de glucosa
                                AnimatedVisibility(visible = isEditingGlucose) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
                                        OutlinedTextField(
                                            value = customGlucoseText,
                                            onValueChange = { customGlucoseText = filterGlucoseInputForUnit(it, glucoseUnit) },
                                            label = {
                                                Text(
                                                    if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.calc_glucose_label)
                                                    else "${stringResource(R.string.calc_glucose_label).substringBefore(" (")} (${GlucoseUnitConverter.unitLabel(glucoseUnit)})"
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            placeholder = { Text(stringResource(R.string.insulin_placeholder_real_offset)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = if (glucoseUnit == GlucoseUnit.MMOL_L) KeyboardType.Decimal else KeyboardType.Number,
                                                imeAction = ImeAction.Done
                                            ),
                                            keyboardActions = KeyboardActions(onDone = {
                                                focusManager.clearFocus()
                                                isEditingGlucose = false
                                            })
                                        )
                                        latestCapillary?.let { cap ->
                                            Spacer(modifier = Modifier.height(4.dp))
                                            AssistChip(
                                                onClick = {
                                                    customGlucoseText = if (glucoseUnit == GlucoseUnit.MMOL_L) {
                                                        GlucoseUnitConverter.formatValue(cap.value, glucoseUnit)
                                                    } else {
                                                        cap.value.toString()
                                                    }
                                                    isEditingGlucose = false
                                                },
                                                label = {
                                                    Text(
                                                        if (glucoseUnit == GlucoseUnit.MG_DL) stringResource(R.string.calc_latest_capillary_chip, cap.value)
                                                        else "🩸 ${GlucoseUnitConverter.formatValue(cap.value, glucoseUnit)} ${GlucoseUnitConverter.unitLabel(glucoseUnit)}"
                                                    )
                                                },
                                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    // CHECKBOX DE +20% POR BASAL TERMINANDO (SIEMPRE VISIBLE EN RÁPIDA, MARCADO AUTO SI BASAL EXPIRA)
                    if (computedSuggestedUnits != null) {
                        val boostedRaw = maxOf(0.0, computedSuggestedUnits.first)
                        val boostedCal = maxOf(0.0, computedSuggestedUnits.second)
                        val baseRaw = maxOf(0.0, baseSuggestedUnits?.first ?: boostedRaw)
                        val baseCal = maxOf(0.0, baseSuggestedUnits?.second ?: boostedCal)
                        val surRaw = maxOf(0.0, boostedRaw - baseRaw)
                        val surCal = maxOf(0.0, boostedCal - baseCal)
                        val isDualBase = baseRaw != baseCal && (baseRaw > 0 || baseCal > 0)
                        val fmt2 = { v: Double -> String.format(Locale.US, "%.2f", formatValue(v)) }
                        val fmtDual = { r: Double, c: Double ->
                            if (isDualBase) "${fmt2(r)}(${fmt2(c)})" else fmt2(r)
                        }

                        BasalBoostCheckboxCard(
                            checked = applyBasalBoost,
                            onCheckedChange = { applyBasalBoost = it },
                            baseUnitsStr = fmtDual(baseRaw, baseCal),
                            surchargeStr = fmtDual(surRaw, surCal)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    // CHECKBOX DE DEDUCIR INSULINA ACTIVA (SIEMPRE DISPONIBLE)
                    if (onDeductIobChange != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    localDeductIob = !localDeductIob
                                    onDeductIobChange(localDeductIob)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                                Checkbox(
                                    checked = localDeductIob,
                                    onCheckedChange = {
                                        localDeductIob = it
                                        onDeductIobChange(it)
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.calc_deduct_iob_label, rapidIOB),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                // Fila de Entrada: Unidades + Carbohidratos (Idéntica al original)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = unitsText,
                        onValueChange = { unitsText = it.filter { char -> char.isDigit() || char == '.' } },
                        label = { Text(stringResource(R.string.insulin_units_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                    )
                    OutlinedTextField(
                        value = carbsText,
                        onValueChange = { carbsText = it.filter { char -> char.isDigit() || char == '.' } },
                        label = { Text(stringResource(R.string.calc_carbs_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Selector de Fecha y Hora (Idéntico al original)
                DateHourMinuteInput(
                    date = doseDate,
                    onDateChange = { doseDate = it },
                    hour = doseHour,
                    onHourChange = { doseHour = it },
                    minute = doseMinute,
                    onMinuteChange = { doseMinute = it },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Selector compacto de Tipo de Insulina
                Text(text = stringResource(R.string.insulin_type_label), style = MaterialTheme.typography.labelSmall)
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { type = InsulinType.RAPID }.padding(vertical = 2.dp)
                    ) {
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                            RadioButton(selected = type == InsulinType.RAPID, onClick = { type = InsulinType.RAPID })
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.insulin_rapid_label), style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { type = InsulinType.SLOW }.padding(vertical = 2.dp)
                    ) {
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                            RadioButton(selected = type == InsulinType.SLOW, onClick = { type = InsulinType.SLOW })
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.insulin_slow_label), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val units = unitsText.toDoubleOrNull() ?: return@TextButton
                val carbs = carbsText.toDoubleOrNull()
                
                val h = doseHour.padStart(2, '0').ifBlank { "00" }
                val m = doseMinute.padStart(2, '0').ifBlank { "00" }
                val timestamp = "${doseDate.format(DateTimeFormatter.ISO_LOCAL_DATE)} $h:$m"
                
                val doseToConfirm = if (initialDose != null) {
                    initialDose.copy(
                        units = units,
                        timestamp = timestamp,
                        type = type,
                        durationMinutes = if (type == InsulinType.RAPID) rapidDuration else slowDuration,
                        carbs = carbs,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    InsulinDose(
                        units = units,
                        timestamp = timestamp,
                        type = type,
                        durationMinutes = if (type == InsulinType.RAPID) rapidDuration else slowDuration,
                        carbs = carbs,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }

                onConfirm(doseToConfirm)
            }) {
                Text(stringResource(if (initialDose == null) android.R.string.ok else R.string.update))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}

@Composable
private fun BasalBoostCheckboxCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    baseUnitsStr: String,
    surchargeStr: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (checked) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(10.dp),
        border = if (checked) BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)) else null,
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = onCheckedChange
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.calc_basal_boost_checkbox_title),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (checked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (checked) {
                        stringResource(R.string.calc_basal_boost_subtitle_active, baseUnitsStr, surchargeStr)
                    } else {
                        stringResource(R.string.calc_basal_boost_subtitle_inactive)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DurationInput(label: String, initialMinutes: Int, onValueChange: (Int) -> Unit) {
    val hours = initialMinutes / 60
    val mins = initialMinutes % 60
    var textValue by remember(initialMinutes) { mutableStateOf(String.format(Locale.US, "%02d:%02d", hours, mins)) }

    OutlinedTextField(
        value = textValue,
        onValueChange = {
            textValue = it
            val parts = it.split(":")
            if (parts.size == 2) {
                val h = parts[0].toIntOrNull() ?: 0
                val m = parts[1].toIntOrNull() ?: 0
                onValueChange(h * 60 + m)
            }
        },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("HH:mm") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}

private fun formatGlucoseInputForUnit(realMgDl: Int, calMgDl: Int, unit: GlucoseUnit): String {
    if (realMgDl <= 0) return ""
    val fmt = { v: Int ->
        if (unit == GlucoseUnit.MMOL_L) GlucoseUnitConverter.formatValue(v, unit) else v.toString()
    }
    return if (calMgDl > 0 && realMgDl != calMgDl) "${fmt(realMgDl)}(${fmt(calMgDl)})" else fmt(realMgDl)
}

private fun filterGlucoseInputForUnit(input: String, unit: GlucoseUnit): String {
    return input.filter { c ->
        c.isDigit() || c == '(' || c == ')' || (unit == GlucoseUnit.MMOL_L && (c == '.' || c == ','))
    }
}

private fun parseGlucoseInputToMgDl(text: String, unit: GlucoseUnit): Pair<Int, Int> {
    val cleanText = text.replace(" ", "").replace(',', '.')
    val parts = cleanText.replace(")", "").split("(")
    val parsePart = { raw: String? ->
        if (raw.isNullOrBlank()) null
        else if (unit == GlucoseUnit.MMOL_L) raw.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }?.let { GlucoseUnitConverter.mmolToMgDl(it) }
        else raw.toIntOrNull()?.takeIf { it > 0 }
    }
    val realG = parsePart(parts.getOrNull(0)) ?: 0
    val calG = parsePart(parts.getOrNull(1)) ?: realG
    return realG to calG
}