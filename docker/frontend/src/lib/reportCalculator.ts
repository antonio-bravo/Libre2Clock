import { AgpHourBucket, GlucoseMeasurement, InsulinDose, ReportMetrics } from '../types';
import { getMeasurementEpochMs, getRawGlucoseValue } from './glucoseProcessor';
import { parseFlexibleTimestamp } from './insulinProcessor';

function percentile(sorted: number[], p: number): number {
  if (sorted.length === 0) return 0;
  const idx = (p / 100) * (sorted.length - 1);
  const lo = Math.floor(idx);
  const hi = Math.ceil(idx);
  if (lo === hi) return sorted[lo];
  return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - lo);
}

export function calculateReportMetrics(
  measurements: GlucoseMeasurement[],
  doses: InsulinDose[],
  daysCount: number,
  useCalibrated: boolean = true
): ReportMetrics {
  const cutoffMs = Date.now() - daysCount * 86400000;

  const filtered = measurements
    .map((m) => {
      const ms = getMeasurementEpochMs(m);
      const raw = getRawGlucoseValue(m);
      const cal = m.calibratedValue ?? raw;
      return { ms, val: useCalibrated ? cal : raw };
    })
    .filter((x) => x.ms >= cutoffMs && x.val > 0);

  const emptyBuckets: AgpHourBucket[] = Array.from({ length: 24 }, (_, hour) => ({
    hour,
    label: `${String(hour).padStart(2, '0')}:00`,
    p5: 0,
    p25: 0,
    p50: 0,
    p75: 0,
    p95: 0,
    count: 0
  }));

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
      nightAvg: 0,
      nightTir: 0,
      nightTbr: 0,
      targetsStatus: {
        isTirMet: false,
        isTbrMet: true,
        isTbrVLowMet: true,
        isTarMet: true,
        isTarVHighMet: true,
        isCvMet: true
      },
      agpBuckets: emptyBuckets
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

  let daySum = 0;
  let dayCount = 0;
  let dayTir = 0;
  let dayTbr = 0;

  const hourlyValues: number[][] = Array.from({ length: 24 }, () => []);

  for (const item of filtered) {
    const v = item.val;
    sum += v;
    sumSq += v * v;

    if (v >= 70 && v <= 180) tir++;
    else if (v > 180 && v <= 250) tarHigh++;
    else if (v > 250) tarVHigh++;
    else if (v >= 54 && v < 70) tbrLow++;
    else if (v < 54) tbrVLow++;

    const hour = new Date(item.ms).getHours();
    hourlyValues[hour].push(v);

    if (hour >= 0 && hour <= 5) {
      nightSum += v;
      nightCount++;
      if (v >= 70 && v <= 180) nightTir++;
      if (v < 70) nightTbr++;
    } else {
      daySum += v;
      dayCount++;
      if (v >= 70 && v <= 180) dayTir++;
      if (v < 70) dayTbr++;
    }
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

  const safeDays = Math.max(1, daysCount);
  const maxExpected15Min = safeDays * 96;
  const maxExpected1Min = safeDays * 1440;
  const expectedReadings = count > maxExpected15Min * 1.2 ? maxExpected1Min : maxExpected15Min;
  const activeSensorPercent = Math.min(100, (count / expectedReadings) * 100);

  let totalInsulin = 0;
  let basal = 0;
  let bolus = 0;
  for (const d of doses) {
    if (d.isDeleted) continue;
    const ms = parseFlexibleTimestamp(d.timestamp);
    if (ms === null || ms < cutoffMs) continue;
    totalInsulin += d.units;
    if (d.type === 'SLOW') basal += d.units;
    else bolus += d.units;
  }

  const agpBuckets: AgpHourBucket[] = hourlyValues.map((vals, hour) => {
    const sorted = [...vals].sort((a, b) => a - b);
    return {
      hour,
      label: `${String(hour).padStart(2, '0')}:00`,
      p5: Math.round(percentile(sorted, 5)),
      p25: Math.round(percentile(sorted, 25)),
      p50: Math.round(percentile(sorted, 50)),
      p75: Math.round(percentile(sorted, 75)),
      p95: Math.round(percentile(sorted, 95)),
      count: sorted.length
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
    avgTdi: totalInsulin / safeDays,
    basalPercentage: totalInsulin > 0 ? (basal / totalInsulin) * 100 : 0,
    bolusPercentage: totalInsulin > 0 ? (bolus / totalInsulin) * 100 : 0,
    readingsCount: count,
    dayAvg: dayCount > 0 ? daySum / dayCount : 0,
    dayTir: dayCount > 0 ? (dayTir / dayCount) * 100 : 0,
    dayTbr: dayCount > 0 ? (dayTbr / dayCount) * 100 : 0,
    nightAvg: nightCount > 0 ? nightSum / nightCount : 0,
    nightTir: nightCount > 0 ? (nightTir / nightCount) * 100 : 0,
    nightTbr: nightCount > 0 ? (nightTbr / nightCount) * 100 : 0,
    targetsStatus: {
      isTirMet: tirPct >= 70,
      isTbrMet: tbrLowPct + tbrVLowPct <= 4,
      isTbrVLowMet: tbrVLowPct <= 1,
      isTarMet: tarHighPct + tarVHighPct <= 25,
      isTarVHighMet: tarVHighPct <= 5,
      isCvMet: cv <= 36
    },
    agpBuckets
  };
}
