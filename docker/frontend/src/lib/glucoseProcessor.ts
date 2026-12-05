import {
  AutoRangeOffsetMode,
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  GlucoseOffsetRange
} from '../types';
import { parseFlexibleTimestamp } from './insulinProcessor';

export function getMeasurementEpochMs(m: GlucoseMeasurement): number {
  if (typeof m.sort_epoch_ms === 'number' && m.sort_epoch_ms > 0) {
    return m.sort_epoch_ms > 1e12 ? m.sort_epoch_ms : m.sort_epoch_ms * 1000;
  }
  if (typeof m.epochSeconds === 'number' && m.epochSeconds > 0) {
    return m.epochSeconds > 1e12 ? m.epochSeconds : m.epochSeconds * 1000;
  }
  const localTs = m.Timestamp || m.timestamp;
  const parsedLocal = parseFlexibleTimestamp(localTs);
  if (parsedLocal) return parsedLocal;

  const factoryTs = m.FactoryTimestamp || m.factoryTimestamp;
  if (factoryTs) {
    const hasTz = /[Zz]|[+-]\d{2}:?\d{2}$/.test(factoryTs.trim());
    const parsedUtc = parseFlexibleTimestamp(hasTz ? factoryTs : `${factoryTs.trim()} UTC`);
    if (parsedUtc) return parsedUtc;
  }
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

export function getCalibratedValue(
  rawValue: number,
  measurementMs: number,
  settings: CloudSettings,
  capillaries: CapillaryMeasurement[]
): number {
  if (rawValue <= 0) return 0;

  const manualOffset = settings.glucoseOffset ?? 0;
  const userRanges: GlucoseOffsetRange[] =
    settings.glucoseOffsetRanges && settings.glucoseOffsetRanges.length > 0
      ? settings.glucoseOffsetRanges
      : [
          { min: 0, max: 70, offset: 0, percentage: 0 },
          { min: 70, max: 180, offset: 0, percentage: 0 },
          { min: 180, max: null, offset: 0, percentage: 0 }
        ];

  const matchingRange = userRanges.find(
    (r) => rawValue >= r.min && (r.max === null || rawValue < r.max)
  );

  const mode: AutoRangeOffsetMode = settings.autoRangeOffsetMode ?? 'OFF';
  let rangeFixedOffset = matchingRange?.offset ?? 0;
  let rangePctOffset = matchingRange?.percentage ?? 0;

  if (mode !== 'OFF' && capillaries.length > 0) {
    const validCaps = capillaries.filter((c) => !c.isDeleted && c.sensorValue && c.sensorValue > 0);
    const filtered =
      mode === 'BY_RANGE' && matchingRange
        ? validCaps.filter(
            (c) =>
              c.sensorValue! >= matchingRange.min &&
              (matchingRange.max === null || c.sensorValue! < matchingRange.max)
          )
        : validCaps;

    if (filtered.length > 0) {
      const avgDelta =
        filtered.reduce((acc, c) => acc + (c.value - (c.sensorValue ?? c.value)), 0) /
        filtered.length;
      rangeFixedOffset = Math.round(avgDelta);
      rangePctOffset = 0;
    }
  }

  let value = rawValue + manualOffset + rangeFixedOffset;
  if (rangePctOffset !== 0) {
    value = Math.round(value * (1 + rangePctOffset / 100));
  }

  // Dynamic capillary adjustment within 6 hours
  if (settings.autoAdjustEnabled && capillaries.length > 0) {
    const sixHoursMs = 6 * 3600 * 1000;
    const recentCaps = capillaries
      .filter((c) => !c.isDeleted && c.delta !== null && c.delta !== undefined)
      .map((c) => ({ c, ms: parseFlexibleTimestamp(c.timestamp) ?? 0 }))
      .filter((x) => x.ms > 0 && measurementMs >= x.ms && measurementMs - x.ms <= sixHoursMs)
      .sort((a, b) => b.ms - a.ms);

    if (recentCaps.length > 0) {
      value += recentCaps[0].c.delta ?? 0;
    }
  }

  return Math.max(20, Math.round(value));
}
