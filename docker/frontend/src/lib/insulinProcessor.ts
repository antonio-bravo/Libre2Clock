import { InsulinDose } from '../types';

export function parseFlexibleTimestamp(ts?: string | null): number | null {
  if (!ts) return null;
  const parsed = Date.parse(ts);
  if (!Number.isNaN(parsed)) return parsed;
  // Handle LibreLinkUp format like "10/17/2026 12:34:56 PM" or "2026-10-17 12:34"
  const normalized = ts.replace(' ', 'T');
  const parsed2 = Date.parse(normalized);
  return Number.isNaN(parsed2) ? null : parsed2;
}

/**
 * Exact port of InsulinProcessor.kt 4-stage Rapid IOB decay + linear Slow IOB decay.
 */
export function calculateDoseIOB(dose: InsulinDose, atMs: number = Date.now()): number {
  if (dose.isDeleted) return 0;
  const doseMs = parseFlexibleTimestamp(dose.timestamp);
  if (doseMs === null) return 0;

  const minutesPassed = Math.floor((atMs - doseMs) / 60000);
  if (minutesPassed <= 0) return dose.units;
  if (minutesPassed >= dose.durationMinutes) return 0;

  if (dose.type === 'RAPID') {
    let factorRestante = 0;
    if (minutesPassed < 60) {
      factorRestante = 1.0 - 0.0033 * minutesPassed;
    } else if (minutesPassed >= 60 && minutesPassed <= 179) {
      const progreso = (minutesPassed - 60) / 120.0;
      factorRestante = 0.802 - 0.53885 * progreso;
    } else if (minutesPassed >= 180 && minutesPassed <= 184) {
      const minDesde3Horas = minutesPassed - 180;
      factorRestante = 0.26315 - 0.013155 * minDesde3Horas;
    } else {
      const remainingWindow = Math.max(1, dose.durationMinutes - 184);
      const progresoFinal = (minutesPassed - 184) / remainingWindow;
      factorRestante = Math.max(0, 0.21053 * (1.0 - progresoFinal));
    }
    return Math.max(0, dose.units * factorRestante);
  } else {
    const timeFraction = minutesPassed / Math.max(1, dose.durationMinutes);
    return Math.max(0, dose.units * (1.0 - timeFraction));
  }
}

export function calculateTotalIOB(
  doses: InsulinDose[],
  type?: 'RAPID' | 'SLOW',
  atMs: number = Date.now()
): number {
  let total = 0;
  for (const dose of doses) {
    if (dose.isDeleted) continue;
    if (type && dose.type !== type) continue;
    total += calculateDoseIOB(dose, atMs);
  }
  return total;
}

export function calculateAverageDailyTDI(doses: InsulinDose[], days: number = 7): number {
  if (!doses.length || days <= 0) return 0;
  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const cutoffMs = startOfToday - (days - 1) * 86400000;
  const endMs = startOfToday + 86400000;

  let total = 0;
  let earliestMs: number | null = null;

  for (const dose of doses) {
    if (dose.isDeleted) continue;
    const ms = parseFlexibleTimestamp(dose.timestamp);
    if (ms === null) continue;
    if (ms >= cutoffMs && ms < endMs) {
      total += dose.units;
      if (earliestMs === null || ms < earliestMs) {
        earliestMs = ms;
      }
    }
  }

  if (total <= 0 || earliestMs === null) return 0;
  const earliestDay = new Date(earliestMs);
  const earliestStart = new Date(earliestDay.getFullYear(), earliestDay.getMonth(), earliestDay.getDate()).getTime();
  const actualDays = Math.min(days, Math.max(1, Math.floor((startOfToday - earliestStart) / 86400000) + 1));
  return total / actualDays;
}

export function isBasalExpiringSoon(doses: InsulinDose[], atMs: number = Date.now()): boolean {
  const activeSlow = doses
    .filter((d) => !d.isDeleted && d.type === 'SLOW')
    .map((d) => ({ dose: d, ms: parseFlexibleTimestamp(d.timestamp) }))
    .filter((x): x is { dose: InsulinDose; ms: number } => x.ms !== null)
    .sort((a, b) => b.ms - a.ms);

  if (activeSlow.length === 0) return false;
  const latest = activeSlow[0];
  const expiryMs = latest.ms + latest.dose.durationMinutes * 60000;
  const remainingMins = (expiryMs - atMs) / 60000;
  return remainingMins > 0 && remainingMins <= 120;
}

export interface BolusSuggestion {
  icRatio: number;
  isf: number;
  tdi: number;
  carbBolus: number;
  correctionBolus: number;
  iobDeducted: number;
  suggestedTotal: number;
  basalExpiringWarning: boolean;
}

export function calculateBolusSuggestion(params: {
  glucoseMgDl: number;
  carbsGrams: number;
  targetGlucose: number;
  activeRapidIob: number;
  deductIob: boolean;
  icRuleConstant: number;
  isfRuleConstant: number;
  doses: InsulinDose[];
  tdiCalculationDays: number;
  manualTdi?: number | null;
  manualIsf?: number | null;
}): BolusSuggestion {
  const computedTdi = calculateAverageDailyTDI(params.doses, params.tdiCalculationDays);
  const tdi = params.manualTdi && params.manualTdi > 0 ? params.manualTdi : computedTdi > 0 ? computedTdi : 35;

  const icRatio = params.icRuleConstant / tdi;
  const isf = params.manualIsf && params.manualIsf > 0 ? params.manualIsf : params.isfRuleConstant / tdi;

  const carbBolus = params.carbsGrams > 0 && icRatio > 0 ? params.carbsGrams / icRatio : 0;
  const correctionBolus =
    params.glucoseMgDl > params.targetGlucose && isf > 0
      ? (params.glucoseMgDl - params.targetGlucose) / isf
      : 0;

  const iobDeducted = params.deductIob ? params.activeRapidIob : 0;
  const rawTotal = carbBolus + correctionBolus - iobDeducted;
  const basalExpiringWarning = isBasalExpiringSoon(params.doses);
  const adjustedTotal = basalExpiringWarning && rawTotal > 0 ? rawTotal * 1.2 : rawTotal;

  return {
    icRatio,
    isf,
    tdi,
    carbBolus,
    correctionBolus,
    iobDeducted,
    suggestedTotal: Math.max(0, Math.round(adjustedTotal * 10) / 10),
    basalExpiringWarning
  };
}
