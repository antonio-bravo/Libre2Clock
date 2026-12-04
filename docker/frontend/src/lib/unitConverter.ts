import { GlucoseUnit } from '../types';

const MMOL_FACTOR = 18.0182;

export function formatGlucose(mgDl: number, unit: GlucoseUnit = 'MG_DL'): string {
  if (!mgDl || mgDl <= 0) return '--';
  if (unit === 'MMOL_L') {
    return (mgDl / MMOL_FACTOR).toFixed(1);
  }
  return String(Math.round(mgDl));
}

export function unitLabel(unit: GlucoseUnit = 'MG_DL'): string {
  return unit === 'MMOL_L' ? 'mmol/L' : 'mg/dL';
}
