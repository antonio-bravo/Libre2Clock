import { GlucoseUnit } from '../types';

export const MMOL_FACTOR = 18.0182;

export function formatGlucose(mgDl: number, unit: GlucoseUnit = 'MG_DL'): string {
  if (!mgDl || mgDl <= 0) return '--';
  if (unit === 'MMOL_L') {
    return (mgDl / MMOL_FACTOR).toFixed(1);
  }
  return String(Math.round(mgDl));
}

export function formatGlucoseNumber(
  mgDl: number,
  unit: GlucoseUnit = 'MG_DL',
  decimalsMmol: number = 1,
  decimalsMgDl: number = 0
): string {
  if (!Number.isFinite(mgDl)) return '--';
  if (unit === 'MMOL_L') {
    return (mgDl / MMOL_FACTOR).toFixed(decimalsMmol);
  }
  return decimalsMgDl > 0 ? mgDl.toFixed(decimalsMgDl) : String(Math.round(mgDl));
}

export function formatGlucoseDelta(
  deltaMgDl: number,
  unit: GlucoseUnit = 'MG_DL',
  decimalsMmol: number = 1,
  decimalsMgDl: number = 0
): string {
  if (!Number.isFinite(deltaMgDl)) return '--';
  const sign = deltaMgDl >= 0 ? '+' : '-';
  const abs = Math.abs(deltaMgDl);
  if (unit === 'MMOL_L') {
    return `${sign}${(abs / MMOL_FACTOR).toFixed(decimalsMmol)}`;
  }
  return `${sign}${decimalsMgDl > 0 ? abs.toFixed(decimalsMgDl) : Math.round(abs)}`;
}

export function toDisplayGlucose(mgDl: number, unit: GlucoseUnit = 'MG_DL'): number {
  if (unit === 'MMOL_L') {
    return Number((mgDl / MMOL_FACTOR).toFixed(1));
  }
  return Math.round(mgDl);
}

export function toMgDl(displayValue: number, unit: GlucoseUnit = 'MG_DL'): number {
  if (unit === 'MMOL_L') {
    return Math.round(displayValue * MMOL_FACTOR);
  }
  return Math.round(displayValue);
}

export function formatIsf(isfMgDl: number, unit: GlucoseUnit = 'MG_DL'): string {
  if (!Number.isFinite(isfMgDl)) return '--';
  if (unit === 'MMOL_L') {
    return (isfMgDl / MMOL_FACTOR).toFixed(1);
  }
  return isfMgDl % 1 === 0 ? isfMgDl.toFixed(0) : isfMgDl.toFixed(1);
}

export function unitLabel(unit: GlucoseUnit = 'MG_DL'): string {
  return unit === 'MMOL_L' ? 'mmol/L' : 'mg/dL';
}
