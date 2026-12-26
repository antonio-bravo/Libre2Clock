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
    if (start === end) return p;
    if (start < end) {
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

  const durationMinutes = dose.durationMinutes;
  if (!durationMinutes || durationMinutes <= 0) return 0;

  const minutesPassed = Math.floor((atMs - doseMs) / 60000);
  if (minutesPassed <= 0) return dose.units;
  if (minutesPassed >= durationMinutes) return 0;

  if (dose.type === 'RAPID') {
    // Scale all 4 phases proportionally to the 240-min reference curve (matches Android InsulinProcessor.kt)
    const scaledMinutes = minutesPassed * (240.0 / durationMinutes);
    let factorRestante = 0;
    if (scaledMinutes < 60) {
      factorRestante = 1.0 - 0.0033 * scaledMinutes;
    } else if (scaledMinutes < 180) {
      const progreso = (scaledMinutes - 60) / 120.0;
      factorRestante = 0.802 - 0.53885 * progreso;
    } else if (scaledMinutes < 184) {
      const minDesde3Horas = scaledMinutes - 180;
      factorRestante = 0.26315 - 0.013155 * minDesde3Horas;
    } else {
      const progresoFinal = (scaledMinutes - 184) / (240.0 - 184.0);
      factorRestante = Math.max(0, 0.21053 * (1.0 - progresoFinal));
    }
    return Math.max(0, dose.units * factorRestante);
  } else {
    const timeFraction = minutesPassed / durationMinutes;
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
  if (!latest.dose.durationMinutes || latest.dose.durationMinutes <= 0) return false;
  const expiryMs = latest.ms + latest.dose.durationMinutes * 60000;
  const remainingMins = Math.floor((expiryMs - atMs) / 60000);
  return remainingMins >= 1 && remainingMins <= 120;
}

export function calculateISF(
  tdi: number,
  isfRuleConstant: number,
  manualIsf?: number | null
): number {
  if (manualIsf && manualIsf > 0) return manualIsf;
  if (tdi <= 0) return 0;
  const effectiveTdi = Math.max(tdi, 30);
  const calculated = isfRuleConstant / effectiveTdi;
  return Math.min(150, Math.max(10, calculated));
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
  hasValidParams: boolean;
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
  const tdi = params.manualTdi && params.manualTdi > 0 ? params.manualTdi : computedTdi;

  const activeProfile = getActiveBolusProfile(params.bolusTimeProfiles);

  const baseIcRatio = tdi > 0 ? params.icRuleConstant / tdi : 0;
  const baseIsf = calculateISF(tdi, params.isfRuleConstant, params.manualIsf);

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

  const hasValidIc = icRatio > 0;
  const hasValidIsf = isf > 0;
  const hasValidParams =
    (hasValidIc || hasValidIsf) &&
    (params.carbsGrams <= 0 || hasValidIc) &&
    (params.glucoseMgDl <= 0 || params.glucoseMgDl === targetGlucose || hasValidIsf);

  const basalExpiringWarning = isBasalExpiringSoon(params.doses);
  if (!hasValidParams) {
    return {
      icRatio,
      isf,
      tdi,
      targetGlucose,
      activeProfileName: activeProfile?.name,
      carbBolus: 0,
      correctionBolus: 0,
      iobDeducted: 0,
      suggestedTotal: 0,
      basalExpiringWarning,
      hasValidParams: false
    };
  }

  const carbBolus = hasValidIc && params.carbsGrams > 0 ? params.carbsGrams / icRatio : 0;
  // Match Android: negative correction (glucose below target) is subtracted from meal bolus
  const correctionBolus =
    hasValidIsf && params.glucoseMgDl > 0
      ? (params.glucoseMgDl - targetGlucose) / isf
      : 0;

  // Match Android: +20% basal expiry surcharge is applied BEFORE deducting IOB
  let subtotal = Math.max(0, carbBolus + correctionBolus);
  if (basalExpiringWarning) {
    subtotal *= 1.2;
  }

  const iobDeducted = params.deductIob ? Math.min(subtotal, Math.max(0, params.activeRapidIob)) : 0;
  const total = Math.max(0, subtotal - iobDeducted);
  // Truncate to 0.01 U (matches Android)
  const truncatedTotal = Math.floor(total * 100) / 100;

  return {
    icRatio,
    isf,
    tdi,
    targetGlucose,
    activeProfileName: activeProfile?.name,
    carbBolus,
    correctionBolus,
    iobDeducted,
    suggestedTotal: truncatedTotal,
    basalExpiringWarning,
    hasValidParams: true
  };
}
