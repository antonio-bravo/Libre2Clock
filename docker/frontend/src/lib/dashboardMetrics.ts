import { GlucoseMeasurement, GlucoseUnit } from '../types';
import { getMeasurementEpochMs, getRawGlucoseValue } from './glucoseProcessor';
import { formatGlucose } from './unitConverter';

export interface DisplayMetric {
  primary: string;
  secondary: string;
}

export interface CountMetric {
  count: number;
  offset: number;
}

export interface AndroidDashboardMetrics {
  estimatedA1c: DisplayMetric;
  todayAvg: DisplayMetric;
  yesterdayAvg: DisplayMetric;
  weekAvg: DisplayMetric;
  monthAvg: DisplayMetric;
  quarterAvg: DisplayMetric;
  breakfastMonthAvg: DisplayMetric;
  lunchMonthAvg: DisplayMetric;
  dinnerMonthAvg: DisplayMetric;
  nightMonthAvg: DisplayMetric;
  breakfastHypos: CountMetric;
  lunchHypos: CountMetric;
  dinnerHypos: CountMetric;
  nightHypos: CountMetric;
  cv7d: DisplayMetric;
  cv14d: DisplayMetric;
  cv30d: DisplayMetric;
  cv90d: DisplayMetric;
  tirTbr7d: DisplayMetric;
  tirTbr14d: DisplayMetric;
  tirTbr30d: DisplayMetric;
  tirTbr90d: DisplayMetric;
}

interface DailyStats {
  sumRaw: number;
  sumCal: number;
  count: number;
  maxRaw: number;
  minRaw: number;
  maxCal: number;
  minCal: number;
}

function createDailyStats(): DailyStats {
  return {
    sumRaw: 0,
    sumCal: 0,
    count: 0,
    maxRaw: 0,
    minRaw: Number.MAX_VALUE,
    maxCal: 0,
    minCal: Number.MAX_VALUE
  };
}

function addToStats(s: DailyStats, raw: number, cal: number) {
  s.sumRaw += raw;
  s.sumCal += cal;
  s.count++;
  if (raw > s.maxRaw) s.maxRaw = raw;
  if (raw < s.minRaw) s.minRaw = raw;
  if (cal > s.maxCal) s.maxCal = cal;
  if (cal < s.minCal) s.minCal = cal;
}

function localDateKey(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function daysAgoKey(days: number): string {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  d.setDate(d.getDate() - days);
  return localDateKey(d);
}

export function calculateAndroidDashboardMetrics(
  measurements: GlucoseMeasurement[],
  unit: GlucoseUnit = 'MG_DL',
  lowThreshold: number = 70,
  highThreshold: number = 180
): AndroidDashboardMetrics {
  const empty: DisplayMetric = { primary: '--', secondary: '' };
  if (!measurements.length) {
    return {
      estimatedA1c: empty,
      todayAvg: empty,
      yesterdayAvg: empty,
      weekAvg: empty,
      monthAvg: empty,
      quarterAvg: empty,
      breakfastMonthAvg: empty,
      lunchMonthAvg: empty,
      dinnerMonthAvg: empty,
      nightMonthAvg: empty,
      breakfastHypos: { count: 0, offset: 0 },
      lunchHypos: { count: 0, offset: 0 },
      dinnerHypos: { count: 0, offset: 0 },
      nightHypos: { count: 0, offset: 0 },
      cv7d: empty,
      cv14d: empty,
      cv30d: empty,
      cv90d: empty,
      tirTbr7d: empty,
      tirTbr14d: empty,
      tirTbr30d: empty,
      tirTbr90d: empty
    };
  }

  const todayKey = daysAgoKey(0);
  const yesterdayKey = daysAgoKey(1);
  const weekStartKey = daysAgoKey(6);
  const twoWeeksStartKey = daysAgoKey(13);
  const monthStartKey = daysAgoKey(29);
  const quarterStartKey = daysAgoKey(89);

  const allDailyStats = new Map<string, DailyStats>();
  const breakfastDaily = new Map<string, DailyStats>();
  const lunchDaily = new Map<string, DailyStats>();
  const dinnerDaily = new Map<string, DailyStats>();
  const nightDaily = new Map<string, DailyStats>();

  let breakfastHypoCal = 0, breakfastHypoRaw = 0;
  let lunchHypoCal = 0, lunchHypoRaw = 0;
  let dinnerHypoCal = 0, dinnerHypoRaw = 0;
  let nightHypoCal = 0, nightHypoRaw = 0;

  const parsed: Array<{ dateKey: string; raw: number; cal: number }> = [];

  for (const m of measurements) {
    const raw = getRawGlucoseValue(m);
    if (raw <= 40) continue;
    const ms = getMeasurementEpochMs(m);
    if (!ms) continue;

    const d = new Date(ms);
    const dateKey = localDateKey(d);
    const cal = m.calibratedValue ?? raw;
    parsed.push({ dateKey, raw, cal });

    let dayStats = allDailyStats.get(dateKey);
    if (!dayStats) {
      dayStats = createDailyStats();
      allDailyStats.set(dateKey, dayStats);
    }
    addToStats(dayStats, raw, cal);

    if (dateKey >= monthStartKey) {
      const hour = d.getHours();
      const isHypoCal = cal < lowThreshold;
      const isHypoRaw = raw < lowThreshold;
      let targetMap: Map<string, DailyStats> | null = null;
      if (hour >= 5 && hour <= 11) {
        if (isHypoCal) breakfastHypoCal++;
        if (isHypoRaw) breakfastHypoRaw++;
        targetMap = breakfastDaily;
      } else if (hour >= 12 && hour <= 16) {
        if (isHypoCal) lunchHypoCal++;
        if (isHypoRaw) lunchHypoRaw++;
        targetMap = lunchDaily;
      } else if (hour >= 17 && hour <= 23) {
        if (isHypoCal) dinnerHypoCal++;
        if (isHypoRaw) dinnerHypoRaw++;
        targetMap = dinnerDaily;
      } else {
        if (isHypoCal) nightHypoCal++;
        if (isHypoRaw) nightHypoRaw++;
        targetMap = nightDaily;
      }
      let mealStats = targetMap.get(dateKey);
      if (!mealStats) {
        mealStats = createDailyStats();
        targetMap.set(dateKey, mealStats);
      }
      addToStats(mealStats, raw, cal);
    }
  }

  const buildMetricFromDays = (
    map: Map<string, DailyStats>,
    pred: (dateKey: string) => boolean
  ): DisplayMetric => {
    let sumRaw = 0, sumCal = 0, validDays = 0;
    let maxRaw = 0, minRaw = Number.MAX_VALUE;
    let maxCal = 0, minCal = Number.MAX_VALUE;

    for (const [dateKey, st] of map.entries()) {
      if (pred(dateKey) && st.count > 0) {
        validDays++;
        sumRaw += st.sumRaw / st.count;
        sumCal += st.sumCal / st.count;
        if (st.maxRaw > maxRaw) maxRaw = st.maxRaw;
        if (st.minRaw < minRaw) minRaw = st.minRaw;
        if (st.maxCal > maxCal) maxCal = st.maxCal;
        if (st.minCal < minCal) minCal = st.minCal;
      }
    }

    if (validDays === 0) return empty;
    const avgRaw = Math.round(sumRaw / validDays);
    const avgCal = Math.round(sumCal / validDays);
    const oscRaw = Math.max(0, Math.max(Math.round(maxRaw) - avgRaw, avgRaw - Math.round(minRaw)));
    const oscCal = Math.max(0, Math.max(Math.round(maxCal) - avgCal, avgCal - Math.round(minCal)));

    return {
      primary: `${formatGlucose(avgRaw, unit)} ± ${formatGlucose(oscRaw, unit)}`,
      secondary: `(${formatGlucose(avgCal, unit)} ± ${formatGlucose(oscCal, unit)})`
    };
  };

  // HbA1c 90d (exact Android formula)
  let a1cSumRaw = 0, a1cSumCal = 0, a1cCount = 0;
  for (const [dateKey, st] of allDailyStats.entries()) {
    if (dateKey >= quarterStartKey) {
      a1cSumRaw += st.sumRaw;
      a1cSumCal += st.sumCal;
      a1cCount += st.count;
    }
  }

  let estimatedA1c: DisplayMetric = empty;
  if (a1cCount >= 10) {
    const avgRaw = a1cSumRaw / a1cCount;
    const avgCal = a1cSumCal / a1cCount;
    if (avgCal > 40) {
      const a1cRaw = ((avgRaw + 46.7) / 28.7).toFixed(1);
      const a1cCal = ((avgCal + 46.7) / 28.7).toFixed(1);
      estimatedA1c = { primary: `${a1cRaw}%`, secondary: `(${a1cCal}%)` };
    }
  }

  const buildCv = (pred: (dateKey: string) => boolean): DisplayMetric => {
    let sR = 0, sqR = 0, cR = 0;
    let sC = 0, sqC = 0, cC = 0;
    for (const p of parsed) {
      if (!pred(p.dateKey)) continue;
      sR += p.raw; sqR += p.raw * p.raw; cR++;
      sC += p.cal; sqC += p.cal * p.cal; cC++;
    }
    if (cR < 10) return empty;
    const avgR = sR / cR;
    const cvR = avgR > 0 ? (Math.sqrt(Math.max(0, sqR / cR - avgR * avgR)) / avgR) * 100 : 0;
    const avgC = sC / cC;
    const cvC = avgC > 0 ? (Math.sqrt(Math.max(0, sqC / cC - avgC * avgC)) / avgC) * 100 : 0;
    return { primary: `${cvR.toFixed(1)}%`, secondary: `(${cvC.toFixed(1)}%)` };
  };

  const buildTirTbr = (pred: (dateKey: string) => boolean): DisplayMetric => {
    let n = 0, tirR = 0, tbrR = 0, tarR = 0, tirC = 0, tbrC = 0, tarC = 0;
    for (const p of parsed) {
      if (!pred(p.dateKey)) continue;
      n++;
      if (p.raw >= lowThreshold && p.raw <= highThreshold) tirR++;
      else if (p.raw < lowThreshold) tbrR++;
      else tarR++;
      if (p.cal >= lowThreshold && p.cal <= highThreshold) tirC++;
      else if (p.cal < lowThreshold) tbrC++;
      else tarC++;
    }
    if (n < 10) return empty;
    return {
      primary: `${Math.round((tirR / n) * 100)}% / ${Math.round((tbrR / n) * 100)}% / ${Math.round((tarR / n) * 100)}%`,
      secondary: `(${Math.round((tirC / n) * 100)}% / ${Math.round((tbrC / n) * 100)}% / ${Math.round((tarC / n) * 100)}%)`
    };
  };

  return {
    estimatedA1c,
    todayAvg: buildMetricFromDays(allDailyStats, (d) => d === todayKey),
    yesterdayAvg: buildMetricFromDays(allDailyStats, (d) => d === yesterdayKey),
    weekAvg: buildMetricFromDays(allDailyStats, (d) => d >= weekStartKey),
    monthAvg: buildMetricFromDays(allDailyStats, (d) => d >= monthStartKey),
    quarterAvg: buildMetricFromDays(allDailyStats, (d) => d >= quarterStartKey),
    breakfastMonthAvg: buildMetricFromDays(breakfastDaily, () => true),
    lunchMonthAvg: buildMetricFromDays(lunchDaily, () => true),
    dinnerMonthAvg: buildMetricFromDays(dinnerDaily, () => true),
    nightMonthAvg: buildMetricFromDays(nightDaily, () => true),
    breakfastHypos: { count: breakfastHypoCal, offset: breakfastHypoRaw },
    lunchHypos: { count: lunchHypoCal, offset: lunchHypoRaw },
    dinnerHypos: { count: dinnerHypoCal, offset: dinnerHypoRaw },
    nightHypos: { count: nightHypoCal, offset: nightHypoRaw },
    cv7d: buildCv((d) => d >= weekStartKey),
    cv14d: buildCv((d) => d >= twoWeeksStartKey),
    cv30d: buildCv((d) => d >= monthStartKey),
    cv90d: buildCv((d) => d >= quarterStartKey),
    tirTbr7d: buildTirTbr((d) => d >= weekStartKey),
    tirTbr14d: buildTirTbr((d) => d >= twoWeeksStartKey),
    tirTbr30d: buildTirTbr((d) => d >= monthStartKey),
    tirTbr90d: buildTirTbr((d) => d >= quarterStartKey)
  };
}
