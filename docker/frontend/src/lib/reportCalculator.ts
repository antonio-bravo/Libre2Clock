import {
  AgpCurvePoint,
  AgpHourBucket,
  DailyReportRow,
  GlucoseMeasurement,
  GlycemicEpisodesSummary,
  InsulinDose,
  ReportMetrics
} from '../types';
import { getMeasurementEpochMs, getRawGlucoseValue } from './glucoseProcessor';
import { calculateDoseIOB, parseFlexibleTimestamp } from './insulinProcessor';

function percentile(sorted: number[], p: number): number {
  if (sorted.length === 0) return 0;
  const idx = (p / 100) * (sorted.length - 1);
  const lo = Math.floor(idx);
  const hi = Math.ceil(idx);
  if (lo === hi) return sorted[lo];
  return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - lo);
}

function localDateStr(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function getGriZone(gri: number): 'A' | 'B' | 'C' | 'D' | 'E' {
  if (gri <= 20) return 'A';
  if (gri <= 40) return 'B';
  if (gri <= 60) return 'C';
  if (gri <= 80) return 'D';
  return 'E';
}

function detectEpisodes(
  sorted: Array<{ ms: number; val: number }>,
  predicate: (v: number) => boolean
): Array<{ startMs: number; durationMin: number }> {
  const episodes: Array<{ startMs: number; durationMin: number }> = [];
  let startMs: number | null = null;
  let lastMs: number | null = null;
  let count = 0;

  const closeIfValid = () => {
    if (startMs !== null && lastMs !== null) {
      const dur = (lastMs - startMs) / 60000;
      if (dur >= 15 || count >= 2) {
        episodes.push({ startMs, durationMin: Math.max(15, dur) });
      }
    }
    startMs = null;
    lastMs = null;
    count = 0;
  };

  for (const p of sorted) {
    if (predicate(p.val)) {
      if (startMs === null) {
        startMs = p.ms;
        lastMs = p.ms;
        count = 1;
      } else if (lastMs !== null && (p.ms - lastMs) / 60000 > 30) {
        closeIfValid();
        startMs = p.ms;
        lastMs = p.ms;
        count = 1;
      } else {
        lastMs = p.ms;
        count++;
      }
    } else if (startMs !== null) {
      closeIfValid();
    }
  }
  closeIfValid();
  return episodes;
}

function calculateGlycemicEpisodes(
  points: Array<{ ms: number; val: number }>,
  lowThreshold: number = 70,
  highThreshold: number = 180
): GlycemicEpisodesSummary {
  if (points.length === 0) {
    return {
      hypoLevel1Count: 0,
      hypoLevel1AvgMinutes: 0,
      hypoLevel2Count: 0,
      hypoLevel2AvgMinutes: 0,
      hyperCount: 0,
      hyperAvgMinutes: 0,
      hyperSevereCount: 0,
      mostFrequentHypoHour: null
    };
  }

  const sorted = [...points].sort((a, b) => a.ms - b.ms);
  const hypoL1 = detectEpisodes(sorted, (v) => v < lowThreshold);
  const hypoL2 = detectEpisodes(sorted, (v) => v < 54);
  const hyper = detectEpisodes(sorted, (v) => v > highThreshold);
  const hyperSevere = detectEpisodes(sorted, (v) => v > 250);

  const hourCounts = new Map<number, number>();
  for (const ep of hypoL1) {
    const hr = new Date(ep.startMs).getHours();
    hourCounts.set(hr, (hourCounts.get(hr) ?? 0) + 1);
  }
  let mostFrequentHypoHour: number | null = null;
  let maxCount = 0;
  for (const [hr, c] of hourCounts.entries()) {
    if (c > maxCount) {
      maxCount = c;
      mostFrequentHypoHour = hr;
    }
  }

  const avgDur = (arr: Array<{ durationMin: number }>) =>
    arr.length > 0 ? arr.reduce((a, b) => a + b.durationMin, 0) / arr.length : 0;

  return {
    hypoLevel1Count: hypoL1.length,
    hypoLevel1AvgMinutes: avgDur(hypoL1),
    hypoLevel2Count: hypoL2.length,
    hypoLevel2AvgMinutes: avgDur(hypoL2),
    hyperCount: hyper.length,
    hyperAvgMinutes: avgDur(hyper),
    hyperSevereCount: hyperSevere.length,
    mostFrequentHypoHour
  };
}

export function calculateReportMetrics(
  measurements: GlucoseMeasurement[],
  doses: InsulinDose[],
  daysCount: number,
  useCalibrated: boolean = true,
  customRange?: { startMs: number; endMs: number },
  lowThreshold: number = 70,
  highThreshold: number = 180
): ReportMetrics {
  const endMs = customRange ? customRange.endMs : Date.now();
  const cutoffMs = customRange ? customRange.startMs : endMs - daysCount * 86400000;
  const effectiveDays = customRange
    ? Math.max(1, Math.round((endMs - cutoffMs) / 86400000))
    : Math.max(1, daysCount);

  const filtered = measurements
    .map((m) => {
      const ms = getMeasurementEpochMs(m);
      const raw = getRawGlucoseValue(m);
      const cal = m.calibratedValue ?? raw;
      return { ms, raw, cal, val: useCalibrated ? cal : raw };
    })
    .filter((x) => x.ms >= cutoffMs && x.ms <= endMs && x.val > 0);

  const emptyBuckets: AgpHourBucket[] = Array.from({ length: 24 }, (_, hour) => ({
    hour,
    label: `${String(hour).padStart(2, '0')}:00`,
    p5: 0,
    p25: 0,
    p50: 0,
    p75: 0,
    p95: 0,
    avgGlucose: null,
    avgRapidU: 0,
    totalRapidU: 0,
    avgSlowU: 0,
    totalSlowU: 0,
    avgRapidIob: 0,
    avgSlowIob: 0,
    avgSlowRateU: 0,
    avgTotalIob: 0,
    avgCarbsG: 0,
    totalCarbsG: 0,
    count: 0
  }));

  const emptyCurve15m: AgpCurvePoint[] = Array.from({ length: 96 }, (_, slot) => {
    const hour = Math.floor(slot / 4);
    const min = (slot % 4) * 15;
    return {
      slot,
      minuteOfDay: slot * 15,
      label: `${String(hour).padStart(2, '0')}:${String(min).padStart(2, '0')}`,
      p5: null,
      p25: null,
      p50: null,
      p75: null,
      p95: null,
      avgGlucose: null,
      avgRapidU: 0,
      totalRapidU: 0,
      avgRapidIob: 0,
      avgCarbsG: 0
    };
  });

  if (filtered.length === 0) {
    return {
      avgGlucose: 0,
      gmi: 0,
      gmiMmolMol: 0,
      cv: 0,
      stdDev: 0,
      activeSensorPercent: 0,
      tir: 0,
      tarHigh: 0,
      tarVHigh: 0,
      tbrLow: 0,
      tbrVLow: 0,
      tirHours: 0,
      tarHighHours: 0,
      tarVHighHours: 0,
      tbrLowHours: 0,
      tbrVLowHours: 0,
      avgTdi: 0,
      basalPercentage: 0,
      bolusPercentage: 0,
      readingsCount: 0,
      dayAvg: 0,
      dayTir: 0,
      dayTbr: 0,
      dayTar: 0,
      nightAvg: 0,
      nightTir: 0,
      nightTbr: 0,
      nightTar: 0,
      gri: 0,
      griZone: 'A',
      episodes: calculateGlycemicEpisodes([]),
      dailyRows: [],
      targetsStatus: {
        isTirMet: false,
        isTbrMet: true,
        isTbrVLowMet: true,
        isTarMet: true,
        isTarVHighMet: true,
        isCvMet: true
      },
      agpBuckets: emptyBuckets,
      agpCurve15m: emptyCurve15m,
      insulinAnalysis: {
        mealRapidUnits: 0,
        correctionRapidUnits: 0,
        mealRapidPct: 0,
        correctionRapidPct: 0,
        correctionDosesCount: 0,
        correctionDosesPerDay: 0,
        mealDosesCount: 0,
        mealDosesPerDay: 0,
        outOfRangeDaysWithCorrections: [],
        clinicalDoseInsight: 'Sin registros de glucosa o insulina.'
      }
    };
  }

  let sum = 0;
  let sumSq = 0;
  let tir = 0;
  let tarHigh = 0;
  let tarVHigh = 0;
  let tbrLow = 0;
  let tbrVLow = 0;

  let nightSum = 0;
  let nightCount = 0;
  let nightTir = 0;
  let nightTbr = 0;
  let nightTar = 0;

  let daySum = 0;
  let dayCount = 0;
  let dayTir = 0;
  let dayTbr = 0;
  let dayTar = 0;

  const hourlyValues: number[][] = Array.from({ length: 24 }, () => []);
  const quarterValues: number[][] = Array.from({ length: 96 }, () => []);
  const dailyMap = new Map<
    string,
    {
      sumCal: number;
      sumSqCal: number;
      minCal: number;
      maxCal: number;
      tirCal: number;
      tbrCal: number;
      tarCal: number;

      sumRaw: number;
      sumSqRaw: number;
      minRaw: number;
      maxRaw: number;
      tirRaw: number;
      tbrRaw: number;
      tarRaw: number;

      count: number;
      rapid: number;
      slow: number;
      carbs: number;
    }
  >();

  const ensureDay = (date: string) => {
    let row = dailyMap.get(date);
    if (!row) {
      row = {
        sumCal: 0,
        sumSqCal: 0,
        minCal: Number.MAX_VALUE,
        maxCal: 0,
        tirCal: 0,
        tbrCal: 0,
        tarCal: 0,

        sumRaw: 0,
        sumSqRaw: 0,
        minRaw: Number.MAX_VALUE,
        maxRaw: 0,
        tirRaw: 0,
        tbrRaw: 0,
        tarRaw: 0,

        count: 0,
        rapid: 0,
        slow: 0,
        carbs: 0
      };
      dailyMap.set(date, row);
    }
    return row;
  };

  for (const item of filtered) {
    const v = item.val;
    sum += v;
    sumSq += v * v;

    if (v < 54) tbrVLow++;
    else if (v < lowThreshold) tbrLow++;
    else if (v <= highThreshold) tir++;
    else if (v <= 250) tarHigh++;
    else tarVHigh++;

    const itemDate = new Date(item.ms);
    const hour = itemDate.getHours();
    const quarterSlot = hour * 4 + Math.floor(itemDate.getMinutes() / 15);
    hourlyValues[hour].push(v);
    quarterValues[quarterSlot].push(v);

    if (hour >= 0 && hour <= 5) {
      nightSum += v;
      nightCount++;
      if (v >= lowThreshold && v <= highThreshold) nightTir++;
      if (v < lowThreshold) nightTbr++;
      if (v > highThreshold) nightTar++;
    } else {
      daySum += v;
      dayCount++;
      if (v >= lowThreshold && v <= highThreshold) dayTir++;
      if (v < lowThreshold) dayTbr++;
      if (v > highThreshold) dayTar++;
    }

    const dKey = localDateStr(item.ms);
    const dayRow = ensureDay(dKey);
    // Calibrated
    dayRow.sumCal += item.cal;
    dayRow.sumSqCal += item.cal * item.cal;
    if (item.cal < dayRow.minCal) dayRow.minCal = item.cal;
    if (item.cal > dayRow.maxCal) dayRow.maxCal = item.cal;
    if (item.cal >= lowThreshold && item.cal <= highThreshold) dayRow.tirCal++;
    else if (item.cal < lowThreshold) dayRow.tbrCal++;
    else dayRow.tarCal++;

    // Raw
    dayRow.sumRaw += item.raw;
    dayRow.sumSqRaw += item.raw * item.raw;
    if (item.raw < dayRow.minRaw) dayRow.minRaw = item.raw;
    if (item.raw > dayRow.maxRaw) dayRow.maxRaw = item.raw;
    if (item.raw >= lowThreshold && item.raw <= highThreshold) dayRow.tirRaw++;
    else if (item.raw < lowThreshold) dayRow.tbrRaw++;
    else dayRow.tarRaw++;

    dayRow.count++;
  }

  const count = filtered.length;
  const avg = sum / count;
  const variance = Math.max(0, sumSq / count - avg * avg);
  const stdDev = Math.sqrt(variance);
  const cv = avg > 0 ? (stdDev / avg) * 100 : 0;
  const gmi = avg > 0 ? (avg + 46.7) / 28.7 : 0;
  const gmiMmolMol = gmi > 0 ? (gmi - 2.15) * 10.929 : 0;

  const tirPct = (tir / count) * 100;
  const tarHighPct = (tarHigh / count) * 100;
  const tarVHighPct = (tarVHigh / count) * 100;
  const tbrLowPct = (tbrLow / count) * 100;
  const tbrVLowPct = (tbrVLow / count) * 100;

  const maxExpected15Min = effectiveDays * 96;
  const maxExpected1Min = effectiveDays * 1440;
  const expectedReadings = count > maxExpected15Min * 1.2 ? maxExpected1Min : maxExpected15Min;
  const activeSensorPercent = Math.min(100, (count / expectedReadings) * 100);

  let totalInsulin = 0;
  let basal = 0;
  let bolus = 0;
  let mealRapidUnits = 0;
  let correctionRapidUnits = 0;
  let mealDosesCount = 0;
  let correctionDosesCount = 0;
  const dailyCorrectionCounts = new Map<string, number>();

  const hourlyRapid = Array(24).fill(0) as number[];
  const quarterRapid = Array(96).fill(0) as number[];
  const hourlySlow = Array(24).fill(0) as number[];
  const hourlyRapidIob = Array(24).fill(0) as number[];
  const quarterRapidIob = Array(96).fill(0) as number[];
  const hourlySlowIob = Array(24).fill(0) as number[];
  const hourlyCarbs = Array(24).fill(0) as number[];
  const quarterCarbs = Array(96).fill(0) as number[];

  for (const d of doses) {
    if (d.isDeleted) continue;
    const ms = parseFlexibleTimestamp(d.timestamp);
    if (ms === null || ms < cutoffMs || ms > endMs) continue;
    totalInsulin += d.units;
    const doseDate = new Date(ms);
    const hr = doseDate.getHours();
    const doseQSlot = hr * 4 + Math.floor(doseDate.getMinutes() / 15);
    if (d.carbs && d.carbs > 0) {
      hourlyCarbs[hr] += d.carbs;
      quarterCarbs[doseQSlot] += d.carbs;
    }

    if (d.type === 'SLOW') {
      basal += d.units;
      hourlySlow[hr] += d.units;

      // Accumulate linear 24h basal IOB across subsequent hours
      const durHours = Math.ceil((d.durationMinutes > 0 ? d.durationMinutes : 1440) / 60);
      for (let offset = 0; offset <= durHours; offset++) {
        let hourIobSum = 0;
        let samples = 0;
        for (const min of [0, 15, 30, 45]) {
          const checkMs = new Date(
            doseDate.getFullYear(),
            doseDate.getMonth(),
            doseDate.getDate(),
            hr + offset,
            min,
            0,
            0
          ).getTime();
          if (checkMs < ms) continue;
          const iob = calculateDoseIOB(d, checkMs);
          if (iob > 0.01) {
            hourIobSum += iob;
            samples++;
          }
        }
        if (samples > 0) {
          const targetHour = (hr + offset) % 24;
          hourlySlowIob[targetHour] += hourIobSum / 4;
        }
      }
    } else {
      bolus += d.units;
      hourlyRapid[hr] += d.units;
      quarterRapid[doseQSlot] += d.units;

      if (d.carbs && d.carbs > 0) {
        mealRapidUnits += d.units;
        mealDosesCount++;
      } else {
        correctionRapidUnits += d.units;
        correctionDosesCount++;
        const dKey = localDateStr(ms);
        dailyCorrectionCounts.set(dKey, (dailyCorrectionCounts.get(dKey) || 0) + 1);
      }

      // Accumulate active IOB curve across subsequent hours (4-stage decay, 15-min sampling)
      const durHours = Math.ceil((d.durationMinutes > 0 ? d.durationMinutes : 240) / 60);
      for (let offset = 0; offset <= durHours; offset++) {
        let hourIobSum = 0;
        let samples = 0;
        for (const min of [0, 15, 30, 45]) {
          const checkMs = new Date(
            doseDate.getFullYear(),
            doseDate.getMonth(),
            doseDate.getDate(),
            hr + offset,
            min,
            0,
            0
          ).getTime();
          if (checkMs < ms) continue;
          const iob = calculateDoseIOB(d, checkMs);
          if (iob > 0.01) {
            hourIobSum += iob;
            samples++;
            const checkDate = new Date(checkMs);
            const qSlot = checkDate.getHours() * 4 + Math.floor(checkDate.getMinutes() / 15);
            quarterRapidIob[qSlot] += iob;
          }
        }
        if (samples > 0) {
          const targetHour = (hr + offset) % 24;
          hourlyRapidIob[targetHour] += hourIobSum / 4;
        }
      }
    }

    const dKey = localDateStr(ms);
    const dayRow = ensureDay(dKey);
    if (d.type === 'SLOW') dayRow.slow += d.units;
    else dayRow.rapid += d.units;
    if (d.carbs) dayRow.carbs += d.carbs;
  }

  const hypoComp = tbrVLowPct + 0.8 * tbrLowPct;
  const hyperComp = tarVHighPct + 0.5 * tarHighPct;
  const gri = Math.min(100, Math.max(0, 3.0 * hypoComp + 1.6 * hyperComp));
  const griZone = getGriZone(gri);
  const episodes = calculateGlycemicEpisodes(
    filtered.map((f) => ({ ms: f.ms, val: f.val })),
    lowThreshold,
    highThreshold
  );

  const dailyRows: DailyReportRow[] = Array.from(dailyMap.entries())
    .sort((a, b) => b[0].localeCompare(a[0]))
    .map(([date, r]) => {
      const avgC = r.count > 0 ? r.sumCal / r.count : 0;
      const varC = r.count > 0 ? Math.max(0, r.sumSqCal / r.count - avgC * avgC) : 0;
      const cvC = avgC > 0 ? (Math.sqrt(varC) / avgC) * 100 : 0;

      const avgR = r.count > 0 ? r.sumRaw / r.count : 0;
      const varR = r.count > 0 ? Math.max(0, r.sumSqRaw / r.count - avgR * avgR) : 0;
      const cvR = avgR > 0 ? (Math.sqrt(varR) / avgR) * 100 : 0;

      const activeTir = useCalibrated ? r.tirCal : r.tirRaw;
      const activeTbr = useCalibrated ? r.tbrCal : r.tbrRaw;
      const activeTar = useCalibrated ? r.tarCal : r.tarRaw;

      return {
        date,
        avgCal: avgC,
        avgRaw: avgR,
        minCal: r.count > 0 && r.minCal !== Number.MAX_VALUE ? r.minCal : 0,
        maxCal: r.count > 0 ? r.maxCal : 0,
        minRaw: r.count > 0 && r.minRaw !== Number.MAX_VALUE ? r.minRaw : 0,
        maxRaw: r.count > 0 ? r.maxRaw : 0,
        tirPct: r.count > 0 ? (activeTir / r.count) * 100 : 0,
        tbrPct: r.count > 0 ? (activeTbr / r.count) * 100 : 0,
        tarPct: r.count > 0 ? (activeTar / r.count) * 100 : 0,
        cvPct: useCalibrated ? cvC : cvR,
        readingsCount: r.count,
        rapidUnits: r.rapid,
        slowUnits: r.slow,
        totalInsulin: r.rapid + r.slow,
        carbsGrams: r.carbs
      };
    });

  const totalRapidUnits = mealRapidUnits + correctionRapidUnits;
  const mealRapidPct = totalRapidUnits > 0 ? (mealRapidUnits / totalRapidUnits) * 100 : 0;
  const correctionRapidPct = totalRapidUnits > 0 ? (correctionRapidUnits / totalRapidUnits) * 100 : 0;
  const correctionDosesPerDay = correctionDosesCount / effectiveDays;
  const mealDosesPerDay = mealDosesCount / effectiveDays;

  const outOfRangeDaysWithCorrections = dailyRows
    .filter((r) => (r.tirPct < 70 || r.tarPct > 20 || r.tbrPct > 4) && (dailyCorrectionCounts.get(r.date) || 0) >= 1)
    .map((r) => ({
      date: r.date,
      correctionCount: dailyCorrectionCounts.get(r.date) || 0,
      maxGlucose: Math.round(r.maxCal),
      tirPct: Math.round(r.tirPct)
    }));

  let clinicalDoseInsight = '';
  if (totalRapidUnits === 0) {
    clinicalDoseInsight = 'Sin registros suficientes de insulina rápida en este periodo.';
  } else if (correctionRapidPct > 25 || correctionDosesPerDay >= 1.5) {
    clinicalDoseInsight = `⚠️ El ${Math.round(correctionRapidPct)}% de la insulina rápida se emplea en correcciones sin comida (${correctionDosesPerDay.toFixed(1)} re-pinchazos/día). Esto sugiere necesidad de revisar la pauta de Basal o el ISF.`;
  } else {
    clinicalDoseInsight = `✅ Buen equilibrio de dosis: el ${Math.round(mealRapidPct)}% de la insulina rápida está cubierta por ingesta de hidratos de carbono.`;
  }

  const isSingleDay = effectiveDays <= 1 || daysCount === 1;
  const activeDaysForInsulin = isSingleDay ? 1 : Math.max(1, dailyMap.size || effectiveDays);
  const avgSlowRateU = Math.round((basal / activeDaysForInsulin / 24) * 100) / 100;
  const agpBuckets: AgpHourBucket[] = hourlyValues.map((vals, hour) => {
    const sorted = [...vals].sort((a, b) => a - b);
    const avgG = sorted.length > 0 ? sorted.reduce((a, b) => a + b, 0) / sorted.length : null;
    const totRapid = Math.round(hourlyRapid[hour] * 100) / 100;
    const totSlow = Math.round(hourlySlow[hour] * 100) / 100;
    const totCarbs = Math.round(hourlyCarbs[hour] * 10) / 10;

    return {
      hour,
      label: `${String(hour).padStart(2, '0')}:00`,
      p5: Math.round(percentile(sorted, 5)),
      p25: Math.round(percentile(sorted, 25)),
      p50: Math.round(percentile(sorted, 50)),
      p75: Math.round(percentile(sorted, 75)),
      p95: Math.round(percentile(sorted, 95)),
      avgGlucose: avgG !== null ? Math.round(avgG) : null,
      avgRapidU: Math.round((hourlyRapid[hour] / activeDaysForInsulin) * 100) / 100,
      totalRapidU: totRapid,
      avgSlowU: Math.round((hourlySlow[hour] / activeDaysForInsulin) * 100) / 100,
      totalSlowU: totSlow,
      avgRapidIob: Math.round((hourlyRapidIob[hour] / activeDaysForInsulin) * 100) / 100,
      avgSlowIob: Math.round((hourlySlowIob[hour] / activeDaysForInsulin) * 100) / 100,
      avgSlowRateU,
      avgTotalIob:
        Math.round(((hourlyRapidIob[hour] + hourlySlowIob[hour]) / activeDaysForInsulin) * 100) / 100,
      avgCarbsG: Math.round((hourlyCarbs[hour] / activeDaysForInsulin) * 10) / 10,
      totalCarbsG: totCarbs,
      count: sorted.length
    };
  });

  const agpCurve15m: AgpCurvePoint[] = quarterValues.map((vals, slot) => {
    const hour = Math.floor(slot / 4);
    const min = (slot % 4) * 15;
    const sorted = [...vals].sort((a, b) => a - b);
    const hasVals = sorted.length > 0;
    const avgG = hasVals ? sorted.reduce((a, b) => a + b, 0) / sorted.length : null;
    return {
      slot,
      minuteOfDay: slot * 15,
      label: `${String(hour).padStart(2, '0')}:${String(min).padStart(2, '0')}`,
      p5: hasVals ? Math.round(percentile(sorted, 5)) : null,
      p25: hasVals ? Math.round(percentile(sorted, 25)) : null,
      p50: hasVals ? Math.round(percentile(sorted, 50)) : null,
      p75: hasVals ? Math.round(percentile(sorted, 75)) : null,
      p95: hasVals ? Math.round(percentile(sorted, 95)) : null,
      avgGlucose: avgG !== null ? Math.round(avgG) : null,
      avgRapidU: Math.round((quarterRapid[slot] / activeDaysForInsulin) * 100) / 100,
      totalRapidU: Math.round(quarterRapid[slot] * 100) / 100,
      avgRapidIob: Math.round((quarterRapidIob[slot] / activeDaysForInsulin) * 100) / 100,
      avgCarbsG: Math.round((quarterCarbs[slot] / activeDaysForInsulin) * 10) / 10
    };
  });

  return {
    avgGlucose: avg,
    gmi,
    gmiMmolMol,
    cv,
    stdDev,
    activeSensorPercent,
    tir: tirPct,
    tarHigh: tarHighPct,
    tarVHigh: tarVHighPct,
    tbrLow: tbrLowPct,
    tbrVLow: tbrVLowPct,
    tirHours: (tirPct / 100) * 24,
    tarHighHours: (tarHighPct / 100) * 24,
    tarVHighHours: (tarVHighPct / 100) * 24,
    tbrLowHours: (tbrLowPct / 100) * 24,
    tbrVLowHours: (tbrVLowPct / 100) * 24,
    avgTdi: totalInsulin / effectiveDays,
    basalPercentage: totalInsulin > 0 ? (basal / totalInsulin) * 100 : 0,
    bolusPercentage: totalInsulin > 0 ? (bolus / totalInsulin) * 100 : 0,
    readingsCount: count,
    dayAvg: dayCount > 0 ? daySum / dayCount : 0,
    dayTir: dayCount > 0 ? (dayTir / dayCount) * 100 : 0,
    dayTbr: dayCount > 0 ? (dayTbr / dayCount) * 100 : 0,
    dayTar: dayCount > 0 ? (dayTar / dayCount) * 100 : 0,
    nightAvg: nightCount > 0 ? nightSum / nightCount : 0,
    nightTir: nightCount > 0 ? (nightTir / nightCount) * 100 : 0,
    nightTbr: nightCount > 0 ? (nightTbr / nightCount) * 100 : 0,
    nightTar: nightCount > 0 ? (nightTar / nightCount) * 100 : 0,
    gri,
    griZone,
    episodes,
    dailyRows,
    targetsStatus: {
      isTirMet: tirPct >= 70,
      isTbrMet: tbrLowPct + tbrVLowPct <= 4,
      isTbrVLowMet: tbrVLowPct <= 1,
      isTarMet: tarHighPct + tarVHighPct <= 25,
      isTarVHighMet: tarVHighPct <= 5,
      isCvMet: cv <= 36
    },
    agpBuckets,
    agpCurve15m,
    insulinAnalysis: {
      mealRapidUnits,
      correctionRapidUnits,
      mealRapidPct,
      correctionRapidPct,
      correctionDosesCount,
      correctionDosesPerDay,
      mealDosesCount,
      mealDosesPerDay,
      outOfRangeDaysWithCorrections,
      clinicalDoseInsight
    }
  };
}
