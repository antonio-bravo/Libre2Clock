import { describe, expect, it } from 'vitest';
import {
  calculateDoseIOB,
  calculateBolusSuggestion,
  calculateISF,
  getActiveBolusProfile,
  isBasalExpiringSoon
} from '../insulinProcessor';
import {
  buildCalibrationContext,
  getCalibratedValue,
  getLatestValidGlucoseIndex,
  getMeasurementEpochMs,
  getRawGlucoseValue,
  isMeasurementStale
} from '../glucoseProcessor';
import { calculateAndroidDashboardMetrics } from '../dashboardMetrics';
import { calculateReportMetrics } from '../reportCalculator';
import { computeAuditFromPairs } from '../sensorAudit';
import { decodeGlucoseBucket, encodeGlucoseBucket } from '../glucoseBinaryCodec';
import { formatGlucose, formatGlucoseDelta, formatIsf, toDisplayGlucose, toMgDl } from '../unitConverter';
import { toDateTimeLocalValue } from '../dateFormat';
import type { CapillaryMeasurement, GlucoseMeasurement, InsulinDose } from '../../types';

describe('InsulinProcessor (4-stage IOB & Bolus)', () => {
  it('computes 4-stage rapid IOB decay accurately', () => {
    const baseMs = Date.UTC(2026, 11, 5, 12, 0, 0);
    const dose: InsulinDose = {
      id: 'd1',
      units: 10,
      timestamp: new Date(baseMs).toISOString(),
      type: 'RAPID',
      durationMinutes: 240,
      updatedAtMs: baseMs
    };

    expect(calculateDoseIOB(dose, baseMs)).toBe(10);
    expect(calculateDoseIOB(dose, baseMs + 30 * 60000)).toBeCloseTo(9.01, 2);
    expect(calculateDoseIOB(dose, baseMs + 120 * 60000)).toBeCloseTo(5.32575, 2);
    expect(calculateDoseIOB(dose, baseMs + 182 * 60000)).toBeCloseTo(2.3684, 2);
    expect(calculateDoseIOB(dose, baseMs + 240 * 60000)).toBe(0);
  });

  it('computes slow linear IOB decay', () => {
    const baseMs = Date.UTC(2026, 11, 5, 12, 0, 0);
    const dose: InsulinDose = {
      id: 's1',
      units: 24,
      timestamp: new Date(baseMs).toISOString(),
      type: 'SLOW',
      durationMinutes: 1440,
      updatedAtMs: baseMs
    };

    expect(calculateDoseIOB(dose, baseMs + 720 * 60000)).toBeCloseTo(12, 2);
    expect(calculateDoseIOB(dose, baseMs + 1440 * 60000)).toBe(0);
  });

  it('computes bolus suggestion with Rule 450/1800 and IOB deduction', () => {
    const suggestion = calculateBolusSuggestion({
      glucoseMgDl: 200,
      carbsGrams: 45,
      targetGlucose: 110,
      activeRapidIob: 1.0,
      deductIob: true,
      icRuleConstant: 450,
      isfRuleConstant: 1800,
      doses: [],
      tdiCalculationDays: 7,
      manualTdi: 45
    });

    // TDI = 45 -> I:C = 10, ISF = 40. Carbs = 4.5U, Correction = (200-110)/40 = 2.25U, -1U IOB = 5.75 U (truncated to 0.01 U)
    expect(suggestion.icRatio).toBeCloseTo(10, 2);
    expect(suggestion.isf).toBeCloseTo(40, 2);
    expect(suggestion.suggestedTotal).toBe(5.75);
    expect(suggestion.hasValidParams).toBe(true);
  });

  it('matches Android Phase 2 clinical rules (no TDI, negative correction, basal +20% before IOB, scaled IOB)', () => {
    // 1. Zero TDI without manual ISF -> invalid bolus suggestion
    expect(calculateISF(0, 1800, null)).toBe(0);
    expect(calculateISF(20, 1800, null)).toBe(60); // TDI floor of 30 -> 1800/30 = 60
    expect(calculateISF(300, 1800, null)).toBe(10); // clamp min 10
    const noTdi = calculateBolusSuggestion({
      glucoseMgDl: 150,
      carbsGrams: 40,
      targetGlucose: 80,
      activeRapidIob: 0,
      deductIob: false,
      icRuleConstant: 450,
      isfRuleConstant: 1800,
      doses: [],
      tdiCalculationDays: 30
    });
    expect(noTdi.hasValidParams).toBe(false);
    expect(noTdi.suggestedTotal).toBe(0);

    // 2. Negative correction subtracted from meal bolus
    const negCorr = calculateBolusSuggestion({
      glucoseMgDl: 60,
      carbsGrams: 50,
      targetGlucose: 80,
      activeRapidIob: 0,
      deductIob: false,
      icRuleConstant: 450,
      isfRuleConstant: 1800,
      doses: [],
      tdiCalculationDays: 30,
      manualTdi: 45
    });
    expect(negCorr.correctionBolus).toBeCloseTo(-0.5, 2);
    expect(negCorr.suggestedTotal).toBe(4.5);

    // 3. Basal expiring (+20%) applied BEFORE deducting IOB
    const now = Date.now();
    const slowExpiring: InsulinDose = {
      id: 'b1',
      units: 20,
      timestamp: new Date(now - 23 * 3600000).toISOString(),
      type: 'SLOW',
      durationMinutes: 1440,
      updatedAtMs: now
    };
    expect(isBasalExpiringSoon([slowExpiring], now)).toBe(true);
    const boosted = calculateBolusSuggestion({
      glucoseMgDl: 80,
      carbsGrams: 50,
      targetGlucose: 80,
      activeRapidIob: 1.0,
      deductIob: true,
      icRuleConstant: 450,
      isfRuleConstant: 1800,
      doses: [slowExpiring],
      tdiCalculationDays: 30,
      manualTdi: 45
    });
    // 5.0 * 1.2 - 1.0 = 5.0 (whereas (5.0 - 1.0) * 1.2 would be 4.8)
    expect(boosted.suggestedTotal).toBe(5.0);

    // 4. All 4 rapid IOB phases scale proportionally
    const baseMs = Date.UTC(2026, 11, 26, 12, 0, 0);
    const d240: InsulinDose = { id: 'r1', units: 10, timestamp: new Date(baseMs).toISOString(), type: 'RAPID', durationMinutes: 240, updatedAtMs: baseMs };
    const d300: InsulinDose = { id: 'r2', units: 10, timestamp: new Date(baseMs).toISOString(), type: 'RAPID', durationMinutes: 300, updatedAtMs: baseMs };
    expect(calculateDoseIOB(d300, baseMs + 75 * 60000)).toBeCloseTo(calculateDoseIOB(d240, baseMs + 60 * 60000), 4);

    // 5. Bolus profile with startTime === endTime is always active
    expect(
      getActiveBolusProfile([{ id: 'p1', name: 'All day', startTime: '08:00', endTime: '08:00', isEnabled: true }])
    ).not.toBeNull();

    // 6. Calibration floor 40 mg/dL and stale check > 15 min
    expect(getCalibratedValue(50, baseMs, { glucoseOffset: -30 }, [])).toBe(40);
    expect(isMeasurementStale({ sort_epoch_ms: baseMs - 16 * 60000, value: 120 }, 15, baseMs)).toBe(true);
    expect(isMeasurementStale({ sort_epoch_ms: baseMs - 10 * 60000, value: 120 }, 15, baseMs)).toBe(false);
  });
});

describe('GlucoseProcessor (Epoch seconds/ms & Raw extraction)', () => {
  it('normalizes sort_epoch_ms whether stored in seconds or milliseconds', () => {
    const mSec: GlucoseMeasurement = { sort_epoch_ms: 1796412953, Value: 110 };
    const mMs: GlucoseMeasurement = { sort_epoch_ms: 1796412953000, Value: 110 };
    const mId: GlucoseMeasurement = { id: '1796412953-110', Value: 110 };

    expect(getMeasurementEpochMs(mSec)).toBe(1796412953000);
    expect(getMeasurementEpochMs(mMs)).toBe(1796412953000);
    expect(getMeasurementEpochMs(mId)).toBe(1796412953000);
    expect(
      getMeasurementEpochMs({
        FactoryTimestamp: '12/24/2026 09:05:00 AM',
        Timestamp: '12/24/2026 10:05:00 AM'
      })
    ).toBe(Date.parse('2026-12-24T09:05:00Z'));
  });

  it('skips zero fields when extracting raw glucose value', () => {
    const m: GlucoseMeasurement = { valueInMgPerDl: 0, value: 118 };
    expect(getRawGlucoseValue(m)).toBe(118);
  });

  it('matches Android percentage-based GLOBAL/BY_RANGE calibration without double-applying autoAdjust', () => {
    const caps: CapillaryMeasurement[] = [
      {
        id: 'c1',
        value: 120,
        sensorValue: 100,
        delta: 20,
        sensorSerialNumber: 'SN1',
        timestamp: '2026-12-05T10:00:00Z',
        updatedAtMs: 1
      }
    ];
    const ms = Date.parse('2026-12-05T11:00:00Z');
    const settings = {
      autoRangeOffsetMode: 'GLOBAL' as const,
      autoAdjustEnabled: true,
      glucoseOffset: 5
    };
    const ctx = buildCalibrationContext(settings, caps, [], 'SN1');
    // +20% on 150 = +30, plus manualOffset +5 = 185 (autoAdjust not double-applied)
    expect(getCalibratedValue(150, ms, settings, caps, ctx)).toBe(185);
  });
});

describe('DashboardMetrics, ReportCalculator & SensorAudit', () => {
  it('computes 90d HbA1c and GRI accurately', () => {
    const now = Date.now();
    const readings: GlucoseMeasurement[] = Array.from({ length: 20 }, (_, i) => ({
      sort_epoch_ms: Math.floor((now - i * 3600000) / 1000),
      value: 108,
      calibratedValue: 118
    }));

    const dash = calculateAndroidDashboardMetrics(readings, 'MG_DL');
    // (108 + 46.7) / 28.7 = 5.39 -> 5.4%
    expect(dash.estimatedA1c.primary).toBe('5.4%');
    // (118 + 46.7) / 28.7 = 5.738 -> 5.7%
    expect(dash.estimatedA1c.secondary).toBe('(5.7%)');

    const report = calculateReportMetrics(readings, [], 7, true);
    expect(report.tir).toBe(100);
    expect(report.gri).toBe(0);
    expect(report.griZone).toBe('A');
  });

  it('skips future-timestamped readings when selecting latest current glucose', () => {
    const now = Date.parse('2026-12-19T14:49:00Z');
    const readings: GlucoseMeasurement[] = [
      { sort_epoch_ms: now + 21 * 60_000, value: 68, calibratedValue: 91 }, // 15:10 (future)
      { sort_epoch_ms: now - 2 * 60_000, value: 119, calibratedValue: 149 }, // 14:47 (actual latest)
      { sort_epoch_ms: now - 7 * 60_000, value: 115, calibratedValue: 144 }
    ];
    expect(getLatestValidGlucoseIndex(readings, now)).toBe(1);

    const withZero: GlucoseMeasurement[] = [
      { sort_epoch_ms: now - 30_000, Value: 0, ValueInMgPerDl: 0 },
      { sort_epoch_ms: now - 60_000, Value: 122 }
    ];
    expect(getLatestValidGlucoseIndex(withZero, now)).toBe(1);
  });

  it('encodes and decodes monthly binary GZIP glucose buckets losslessly', async () => {
    const baseMs = Date.parse('2026-12-19T10:00:00Z');
    const readings: GlucoseMeasurement[] = Array.from({ length: 60 }, (_, i) => ({
      sort_epoch_ms: baseMs + i * 60_000,
      Value: 110 + (i % 10) - 5,
      TrendArrow: (i % 5) + 1
    }));
    const encoded = await encodeGlucoseBucket(readings);
    expect(encoded.byteLength).toBeLessThan(350);

    const decoded = await decodeGlucoseBucket(encoded);
    expect(decoded.length).toBe(60);
    expect(decoded[0].Value).toBe(readings[0].Value);
    expect(decoded[59].Value).toBe(readings[59].Value);
    expect(decoded[59].sort_epoch_ms).toBe(readings[59].sort_epoch_ms);
    expect(decoded[59].TrendArrow).toBe(readings[59].TrendArrow);
  });

  it('computes MARD%, Bias% and ISO Accuracy ±15/15%', () => {
    const pairs: CapillaryMeasurement[] = [
      { id: '1', value: 100, sensorValue: 110, timestamp: '2026-12-05T10:00:00Z', updatedAtMs: 1 },
      { id: '2', value: 200, sensorValue: 180, timestamp: '2026-12-05T12:00:00Z', updatedAtMs: 2 }
    ];
    const audit = computeAuditFromPairs('SN1', pairs);
    expect(audit).not.toBeNull();
    expect(audit!.mardPct).toBeCloseTo(10, 1);
    expect(audit!.accuracy15Pct).toBe(100);
    expect(audit!.qualityTier).toBe('EXCELLENT');
  });

  it('formats mg/dL and mmol/L properly', () => {
    expect(formatGlucose(180, 'MG_DL')).toBe('180');
    expect(formatGlucose(180, 'MMOL_L')).toBe('10.0');
    expect(toDisplayGlucose(180, 'MMOL_L')).toBe(10.0);
    expect(toMgDl(10.0, 'MMOL_L')).toBe(180);
    expect(formatGlucoseDelta(-18, 'MMOL_L')).toBe('-1.0');
    expect(formatGlucoseDelta(15, 'MG_DL')).toBe('+15');
    expect(formatIsf(45, 'MMOL_L')).toBe('2.5');
    expect(toDateTimeLocalValue(new Date(2026, 11, 23, 9, 5))).toBe('2026-12-23T09:05');
  });
});
