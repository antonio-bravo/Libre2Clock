import {
  AutoRangeOffsetMode,
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  GlucoseOffsetRange,
  SensorLog
} from '../types';
import { parseFlexibleTimestamp } from './insulinProcessor';

export function getMeasurementEpochMs(m: GlucoseMeasurement): number {
  if (typeof m.sort_epoch_ms === 'number' && m.sort_epoch_ms > 0) {
    return m.sort_epoch_ms > 1e12 ? m.sort_epoch_ms : m.sort_epoch_ms * 1000;
  }
  if (typeof m.epochSeconds === 'number' && m.epochSeconds > 0) {
    return m.epochSeconds > 1e12 ? m.epochSeconds : m.epochSeconds * 1000;
  }
  // Match Android TimestampParser.kt: prioritize strict UTC FactoryTimestamp over local Timestamp
  const factoryTs = m.FactoryTimestamp || m.factoryTimestamp;
  if (factoryTs) {
    const hasTz = /[Zz]|[+-]\d{2}:?\d{2}$/.test(factoryTs.trim());
    const parsedUtc = parseFlexibleTimestamp(hasTz ? factoryTs : `${factoryTs.trim()} UTC`);
    if (parsedUtc) return parsedUtc;
  }

  const localTs = m.Timestamp || m.timestamp;
  const parsedLocal = parseFlexibleTimestamp(localTs);
  if (parsedLocal) return parsedLocal;
  if (m.id) {
    const match = /^(\d{9,13})-/.exec(m.id);
    if (match) {
      const n = Number(match[1]);
      return n > 1e12 ? n : n * 1000;
    }
  }
  return 0;
}

export function getRawGlucoseValue(m: GlucoseMeasurement): number {
  const candidates = [m.ValueInMgPerDl, m.valueInMgPerDl, m.Value, m.value];
  for (const v of candidates) {
    if (typeof v === 'number' && v > 0) return v;
  }
  return 0;
}

export function getTrendArrowNumber(m: GlucoseMeasurement): number {
  return m.TrendArrow ?? m.trendArrow ?? 3;
}

export function getTrendArrowSymbol(arrow?: number | null): string {
  switch (arrow) {
    case 1:
      return '↓';
    case 2:
      return '↘';
    case 3:
      return '→';
    case 4:
      return '↗';
    case 5:
      return '↑';
    default:
      return '→';
  }
}

interface RangeOffsetEstimate {
  offset: number;
  percentage: number;
  sampleCount: number;
}

function estimateOffsetsInternal(
  capillaries: CapillaryMeasurement[],
  sensorFilter: (sensorVal: number) => boolean
): RangeOffsetEstimate | null {
  let sumPct = 0;
  let count = 0;
  for (const reading of capillaries) {
    if (reading.isDeleted) continue;
    const sensor = reading.sensorValue;
    if (sensor === null || sensor === undefined || sensor <= 0 || !sensorFilter(sensor)) continue;
    const relativeErrorPct = ((reading.value - sensor) / sensor) * 100.0;
    sumPct += relativeErrorPct;
    count++;
  }
  if (count === 0) return null;
  return {
    offset: 0,
    percentage: sumPct / count,
    sampleCount: count
  };
}

function estimateOffsetsForRange(
  range: GlucoseOffsetRange,
  capillaries: CapillaryMeasurement[],
  activeSensorSn?: string | null,
  minSensorSamples: number = 5
): RangeOffsetEstimate | null {
  const filter = (sensor: number) =>
    sensor >= range.min && (range.max === null || sensor < range.max);
  const fallbackEstimate = estimateOffsetsInternal(capillaries, filter);

  if (activeSensorSn && activeSensorSn.trim().length > 0) {
    const sensorReadings = capillaries.filter((c) => c.sensorSerialNumber === activeSensorSn);
    const sensorEstimate = estimateOffsetsInternal(sensorReadings, filter);
    if (sensorEstimate && sensorEstimate.sampleCount > 0) {
      const n = sensorEstimate.sampleCount;
      const threshold = Math.max(1, minSensorSamples);
      if (!fallbackEstimate || n >= threshold) {
        return sensorEstimate;
      }
      const weightSensor = Math.min(1, Math.max(0, n / threshold));
      const weightFallback = 1 - weightSensor;
      return {
        offset: Math.round(sensorEstimate.offset * weightSensor + fallbackEstimate.offset * weightFallback),
        percentage: sensorEstimate.percentage * weightSensor + fallbackEstimate.percentage * weightFallback,
        sampleCount: n
      };
    }
  }

  return fallbackEstimate;
}

function findSensorSnForTimestamp(ms: number, sensorLogs: SensorLog[]): string | null {
  if (!sensorLogs.length || ms <= 0) return null;
  for (const log of sensorLogs) {
    if (log.isDeleted) continue;
    const start = parseFlexibleTimestamp(log.startDate) ?? 0;
    if (!start) continue;
    const end =
      (log.endDate ? parseFlexibleTimestamp(log.endDate) : null) ??
      parseFlexibleTimestamp(log.expiryDate) ??
      Number.MAX_SAFE_INTEGER;
    if (ms >= start && ms < end) {
      return log.serialNumber;
    }
  }
  return null;
}

export interface CalibrationContext {
  activeRanges: GlucoseOffsetRange[];
  manualOffset: number;
  autoAdjustEnabled: boolean;
  mode: AutoRangeOffsetMode;
  globalEstimate: RangeOffsetEstimate | null;
  rangeEstimates: Map<GlucoseOffsetRange, RangeOffsetEstimate>;
  sensorRangeEstimates: Map<string, Map<GlucoseOffsetRange, RangeOffsetEstimate>>;
  fallbackRangeEstimates: Map<GlucoseOffsetRange, RangeOffsetEstimate>;
  capsByTime: Array<{ c: CapillaryMeasurement; ms: number }>;
  sensorLogs: SensorLog[];
}

export function buildCalibrationContext(
  settings: CloudSettings,
  capillaries: CapillaryMeasurement[],
  sensorLogs: SensorLog[] = [],
  activeSensorSn?: string | null
): CalibrationContext {
  const activeRanges: GlucoseOffsetRange[] =
    settings.glucoseOffsetRanges && settings.glucoseOffsetRanges.length > 0
      ? settings.glucoseOffsetRanges
      : [
          { min: 0, max: 70, offset: 0, percentage: 0 },
          { min: 70, max: 180, offset: 0, percentage: 0 },
          { min: 180, max: null, offset: 0, percentage: 0 }
        ];
  const mode: AutoRangeOffsetMode = settings.autoRangeOffsetMode ?? 'OFF';
  const validCaps = capillaries.filter((c) => !c.isDeleted);
  const globalEstimate =
    mode === 'GLOBAL' ? estimateOffsetsInternal(validCaps, () => true) : null;
  const rangeEstimates = new Map<GlucoseOffsetRange, RangeOffsetEstimate>();
  const sensorRangeEstimates = new Map<string, Map<GlucoseOffsetRange, RangeOffsetEstimate>>();
  const fallbackRangeEstimates = new Map<GlucoseOffsetRange, RangeOffsetEstimate>();

  if (mode === 'BY_RANGE') {
    for (const r of activeRanges) {
      const est = estimateOffsetsForRange(r, validCaps, activeSensorSn);
      if (est) rangeEstimates.set(r, est);
      const fb = estimateOffsetsForRange(r, validCaps, null);
      if (fb) fallbackRangeEstimates.set(r, fb);
    }
    const allSensorSns = new Set<string>();
    if (activeSensorSn && activeSensorSn.trim().length > 0) allSensorSns.add(activeSensorSn);
    for (const log of sensorLogs) {
      if (!log.isDeleted && log.serialNumber) allSensorSns.add(log.serialNumber);
    }
    for (const cap of validCaps) {
      if (cap.sensorSerialNumber) allSensorSns.add(cap.sensorSerialNumber);
    }
    for (const sn of allSensorSns) {
      const perRange = new Map<GlucoseOffsetRange, RangeOffsetEstimate>();
      for (const r of activeRanges) {
        const est = estimateOffsetsForRange(r, validCaps, sn);
        if (est) perRange.set(r, est);
      }
      sensorRangeEstimates.set(sn, perRange);
    }
  }
  const capsByTime = validCaps
    .map((c) => ({ c, ms: parseFlexibleTimestamp(c.timestamp) ?? 0 }))
    .filter((x) => x.ms > 0)
    .sort((a, b) => b.ms - a.ms);

  return {
    activeRanges,
    manualOffset: settings.glucoseOffset ?? 0,
    autoAdjustEnabled: settings.autoAdjustEnabled ?? false,
    mode,
    globalEstimate,
    rangeEstimates,
    sensorRangeEstimates,
    fallbackRangeEstimates,
    capsByTime,
    sensorLogs
  };
}

export function isMeasurementStale(
  measurement?: GlucoseMeasurement | null,
  maxAgeMinutes: number = 15,
  nowMs: number = Date.now()
): boolean {
  if (!measurement) return true;
  const epochMs = getMeasurementEpochMs(measurement);
  if (epochMs <= 0) return true;
  return nowMs - epochMs > maxAgeMinutes * 60_000;
}

export function getCalibratedValue(
  rawValue: number,
  measurementMs: number,
  settings: CloudSettings,
  capillaries: CapillaryMeasurement[],
  context?: CalibrationContext
): number {
  if (rawValue <= 0) return 0;

  const ctx = context ?? buildCalibrationContext(settings, capillaries);
  const matchingRange = ctx.activeRanges.find(
    (r) => rawValue >= r.min && (r.max === null || rawValue < r.max)
  );

  let selectedEstimate: RangeOffsetEstimate | null = null;
  if (ctx.mode === 'GLOBAL') {
    selectedEstimate = ctx.globalEstimate;
  } else if (ctx.mode === 'BY_RANGE' && matchingRange) {
    if (measurementMs > 0 && ctx.sensorLogs.length > 0) {
      const historicalSn = findSensorSnForTimestamp(measurementMs, ctx.sensorLogs);
      if (historicalSn) {
        selectedEstimate =
          ctx.sensorRangeEstimates.get(historicalSn)?.get(matchingRange) ??
          ctx.fallbackRangeEstimates.get(matchingRange) ??
          null;
      } else {
        selectedEstimate = ctx.fallbackRangeEstimates.get(matchingRange) ?? null;
      }
    } else {
      selectedEstimate = ctx.rangeEstimates.get(matchingRange) ?? null;
    }
  }

  const rangeFixedOffset = selectedEstimate ? selectedEstimate.offset : matchingRange?.offset ?? 0;
  const pct = selectedEstimate ? selectedEstimate.percentage : matchingRange?.percentage ?? 0;
  const rangePercentageOffset = Math.round(rawValue * (pct / 100.0));

  let autoAdjustment = 0;
  if (ctx.autoAdjustEnabled && !selectedEstimate && measurementMs > 0 && ctx.capsByTime.length > 0) {
    const sixHoursMs = 6 * 3600 * 1000;
    const targetSensorSn = findSensorSnForTimestamp(measurementMs, ctx.sensorLogs);
    let minDiffMs = Number.MAX_SAFE_INTEGER;
    for (const { c, ms } of ctx.capsByTime) {
      const diffMs = Math.abs(measurementMs - ms);
      if (diffMs > sixHoursMs) continue;
      if (targetSensorSn && c.sensorSerialNumber !== targetSensorSn) continue;
      const adj =
        c.delta ?? (c.sensorValue !== null && c.sensorValue !== undefined ? c.value - c.sensorValue : null);
      if (adj === null) continue;
      if (diffMs < minDiffMs) {
        minDiffMs = diffMs;
        autoAdjustment = adj;
      }
    }
  }

  // Match Android floor of 40 mg/dL
  return Math.max(40, rawValue + rangeFixedOffset + rangePercentageOffset + ctx.manualOffset + autoAdjustment);
}

/**
 * Returns the index of the most recent glucose reading that is not in the future
 * (allowing up to 2 minutes of clock skew). Falls back to 0 if all readings are future-dated.
 */
export function getLatestValidGlucoseIndex(
  glucose: GlucoseMeasurement[],
  nowMs: number = Date.now(),
  maxFutureToleranceMs: number = 2 * 60_000
): number {
  if (glucose.length === 0) return 0;
  const cutoff = nowMs + maxFutureToleranceMs;
  const idx = glucose.findIndex(
    (m) => getRawGlucoseValue(m) > 0 && getMeasurementEpochMs(m) <= cutoff
  );
  return idx >= 0 ? idx : 0;
}
