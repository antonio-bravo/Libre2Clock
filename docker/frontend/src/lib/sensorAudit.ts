import { CapillaryMeasurement, GlucoseMeasurement, GlucoseOffsetRange, SensorLog } from '../types';
import { getMeasurementEpochMs, getRawGlucoseValue } from './glucoseProcessor';

export type SensorQualityTier = 'EXCELLENT' | 'ACCEPTABLE' | 'DEGRADED';

export interface SensorAuditMetrics {
  serialNumber: string;
  samples: number;
  mardPct: number;
  biasPct: number;
  biasMgDl: number;
  maeMgDl: number;
  accuracy15Pct: number;
  qualityTier: SensorQualityTier;
}

export interface RangeErrorAudit {
  label: string;
  min: number;
  max: number | null;
  samples: number;
  mardPct: number;
  biasPct: number;
  maeMgDl: number;
  accuracy15Pct: number;
}

export interface CompressionLowEvent {
  timestampMs: number;
  nadirMgDl: number;
  dropRate: number;
  recoveryRate: number;
}

export function classifyMard(mardPct: number): SensorQualityTier {
  if (mardPct <= 10) return 'EXCELLENT';
  if (mardPct <= 15) return 'ACCEPTABLE';
  return 'DEGRADED';
}

export function computeAuditFromPairs(
  serialNumber: string,
  pairs: CapillaryMeasurement[]
): SensorAuditMetrics | null {
  const valid = pairs.filter((c) => !c.isDeleted && c.sensorValue && c.sensorValue > 0 && c.value > 0);
  if (valid.length === 0) return null;

  let mardSum = 0;
  let biasPctSum = 0;
  let biasMgSum = 0;
  let maeSum = 0;
  let accurateCount = 0;

  for (const c of valid) {
    const sensor = c.sensorValue!;
    const cap = c.value;
    const absDiff = Math.abs(sensor - cap);
    mardSum += (absDiff / cap) * 100;
    biasPctSum += ((cap - sensor) / sensor) * 100;
    biasMgSum += sensor - cap;
    maeSum += absDiff;

    const isAccurate = cap < 100 ? absDiff <= 15 : absDiff / cap <= 0.15;
    if (isAccurate) accurateCount++;
  }

  const n = valid.length;
  const mardPct = mardSum / n;
  return {
    serialNumber,
    samples: n,
    mardPct,
    biasPct: biasPctSum / n,
    biasMgDl: biasMgSum / n,
    maeMgDl: maeSum / n,
    accuracy15Pct: (accurateCount / n) * 100,
    qualityTier: classifyMard(mardPct)
  };
}

export function buildAllSensorAudits(
  sensorLogs: SensorLog[],
  capillaries: CapillaryMeasurement[]
): Map<string, SensorAuditMetrics> {
  const map = new Map<string, SensorAuditMetrics>();
  const serials = new Set<string>();
  for (const s of sensorLogs) if (s.serialNumber) serials.add(s.serialNumber);
  for (const c of capillaries) if (c.sensorSerialNumber) serials.add(c.sensorSerialNumber);

  for (const sn of serials) {
    const relevant = capillaries.filter((c) => c.sensorSerialNumber === sn);
    const audit = computeAuditFromPairs(sn, relevant);
    if (audit) map.set(sn, audit);
  }
  return map;
}

export function buildRangeErrorAudits(
  capillaries: CapillaryMeasurement[],
  ranges: GlucoseOffsetRange[]
): RangeErrorAudit[] {
  const activeRanges: GlucoseOffsetRange[] =
    ranges.length > 0
      ? ranges
      : [
          { min: 0, max: 70, offset: 0, percentage: 0 },
          { min: 70, max: 180, offset: 0, percentage: 0 },
          { min: 180, max: null, offset: 0, percentage: 0 }
        ];

  return activeRanges.map((r) => {
    const matching = capillaries.filter(
      (c) =>
        !c.isDeleted &&
        c.sensorValue &&
        c.sensorValue > 0 &&
        c.value > 0 &&
        c.sensorValue >= r.min &&
        (r.max === null || c.sensorValue < r.max)
    );
    const audit = computeAuditFromPairs('range', matching);
    return {
      label: `${r.min} – ${r.max ?? '∞'} mg/dL`,
      min: r.min,
      max: r.max,
      samples: audit?.samples ?? 0,
      mardPct: audit?.mardPct ?? 0,
      biasPct: audit?.biasPct ?? 0,
      maeMgDl: audit?.maeMgDl ?? 0,
      accuracy15Pct: audit?.accuracy15Pct ?? 0
    };
  });
}

export function detectCompressionLows(measurements: GlucoseMeasurement[]): CompressionLowEvent[] {
  const points = measurements
    .map((m) => ({ ms: getMeasurementEpochMs(m), val: getRawGlucoseValue(m) }))
    .filter((p) => p.ms > 0 && p.val > 0)
    .sort((a, b) => a.ms - b.ms);

  if (points.length < 3) return [];
  const events: CompressionLowEvent[] = [];

  for (let i = 1; i < points.length - 1; i++) {
    const nadir = points[i];
    if (nadir.val >= 75) continue;

    let bestPreRate = 0;
    for (let j = i - 1; j >= 0; j--) {
      const mins = (nadir.ms - points[j].ms) / 60000;
      if (mins > 25) break;
      if (mins >= 3 && points[j].val >= 90) {
        const rate = (nadir.val - points[j].val) / mins;
        if (rate < bestPreRate) bestPreRate = rate;
      }
    }
    if (bestPreRate > -2.5) continue;

    let bestRecRate = 0;
    for (let k = i + 1; k < points.length; k++) {
      const mins = (points[k].ms - nadir.ms) / 60000;
      if (mins > 45) break;
      if (mins >= 3 && points[k].val >= 85) {
        const rate = (points[k].val - nadir.val) / mins;
        if (rate > bestRecRate) bestRecRate = rate;
      }
    }
    if (bestRecRate < 2.5) continue;

    const last = events[events.length - 1];
    if (!last || (nadir.ms - last.timestampMs) / 60000 > 45) {
      events.push({
        timestampMs: nadir.ms,
        nadirMgDl: nadir.val,
        dropRate: bestPreRate,
        recoveryRate: bestRecRate
      });
    }
  }
  return events.reverse();
}
