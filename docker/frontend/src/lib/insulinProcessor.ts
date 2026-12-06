import { BolusTimeProfile, InsulinDose } from '../types';

function parseHHMM(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return (h || 0) * 60 + (m || 0);
}

export function getActiveBolusProfile(
  profiles?: BolusTimeProfile[],
  now: Date = new Date()
): BolusTimeProfile | null {
  if (!profiles || profiles.length === 0) return null;
  const currentMins = now.getHours() * 60 + now.getMinutes();

  for (const p of profiles) {
    if (!p.isEnabled) continue;
    const start = parseHHMM(p.startTime);
    const end = parseHHMM(p.endTime);
    if (start <= end) {
      if (currentMins >= start && currentMins < end) return p;
    } else {
      // Crosses midnight (e.g. 22:00 to 06:00)
      if (currentMins >= start || currentMins < end) return p;
    }
  }
  return null;
}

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

  const durationMinutes =
    dose.durationMinutes > 0 ? dose.durationMinutes : dose.type === 'RAPID' ? 240 : 1440;

  const minutesPassed = Math.floor((atMs - doseMs) / 60000);
  if (minutesPassed <= 0) return dose.units;
  if (minutesPassed >= durationMinutes) return 0;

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
      const remainingWindow = Math.max(1, durationMinutes - 184);
      const progresoFinal = (minutesPassed - 184) / remainingWindow;
      factorRestante = Math.max(0, 0.21053 * (1.0 - progresoFinal));
    }
    return Math.max(0, dose.units * factorRestante);
  } else {
    const timeFraction = minutesPassed / Math.max(1, durationMinutes);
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

export interface SplitTotal {
  rapid: number;
  slow: number;
  total: number;
}

export function calculateSplitForDays(
  doses: InsulinDose[],
  daysBackStart: number,
  daysBackEnd: number = 0
): SplitTotal {
  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const cutoffMs = startOfToday - daysBackStart * 86400000;
  const endMs = startOfToday + (1 - daysBackEnd) * 86400000;

  let rapid = 0;
  let slow = 0;
  let earliestMs: number | null = null;

  for (const dose of doses) {
    if (dose.isDeleted) continue;
    const ms = parseFlexibleTimestamp(dose.timestamp);
    if (ms === null) continue;
    if (ms >= cutoffMs && ms < endMs) {
      if (dose.type === 'RAPID') rapid += dose.units;
      else slow += dose.units;
      if (earliestMs === null || ms < earliestMs) earliestMs = ms;
    }
  }

  const totalDays = Math.max(1, daysBackStart - daysBackEnd + 1);
  if (totalDays === 1 || earliestMs === null) {
    return { rapid, slow, total: rapid + slow };
  }

  const earliestDay = new Date(earliestMs);
  const earliestStart = new Date(
    earliestDay.getFullYear(),
    earliestDay.getMonth(),
    earliestDay.getDate()
  ).getTime();
  const actualDays = Math.min(
    totalDays,
    Math.max(1, Math.floor((endMs - earliestStart) / 86400000))
  );

  return {
    rapid: rapid / actualDays,
    slow: slow / actualDays,
    total: (rapid + slow) / actualDays
  };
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
  targetGlucose: number;
  activeProfileName?: string;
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
  bolusTimeProfiles?: BolusTimeProfile[];
}): BolusSuggestion {
  const computedTdi = calculateAverageDailyTDI(params.doses, params.tdiCalculationDays);
  const tdi = params.manualTdi && params.manualTdi > 0 ? params.manualTdi : computedTdi > 0 ? computedTdi : 35;

  const activeProfile = getActiveBolusProfile(params.bolusTimeProfiles);

  const baseIcRatio = params.icRuleConstant / tdi;
  const baseIsf = params.manualIsf && params.manualIsf > 0 ? params.manualIsf : params.isfRuleConstant / tdi;

  const icRatio =
    activeProfile?.icRatioOverride && activeProfile.icRatioOverride > 0
      ? activeProfile.icRatioOverride
      : baseIcRatio;
  const isf =
    activeProfile?.isfOverride && activeProfile.isfOverride > 0
      ? activeProfile.isfOverride
      : baseIsf;
  const targetGlucose =
    activeProfile?.targetGlucoseOverride && activeProfile.targetGlucoseOverride > 0
      ? activeProfile.targetGlucoseOverride
      : params.targetGlucose;

  const carbBolus = params.carbsGrams > 0 && icRatio > 0 ? params.carbsGrams / icRatio : 0;
  const correctionBolus =
    params.glucoseMgDl > targetGlucose && isf > 0
      ? (params.glucoseMgDl - targetGlucose) / isf
      : 0;

  const iobDeducted = params.deductIob ? params.activeRapidIob : 0;
  const rawTotal = carbBolus + correctionBolus - iobDeducted;
  const basalExpiringWarning = isBasalExpiringSoon(params.doses);
  const adjustedTotal = basalExpiringWarning && rawTotal > 0 ? rawTotal * 1.2 : rawTotal;

  return {
    icRatio,
    isf,
    tdi,
    targetGlucose,
    activeProfileName: activeProfile?.name,
    carbBolus,
    correctionBolus,
    iobDeducted,
    suggestedTotal: Math.max(0, Math.round(adjustedTotal * 10) / 10),
    basalExpiringWarning
  };
}
