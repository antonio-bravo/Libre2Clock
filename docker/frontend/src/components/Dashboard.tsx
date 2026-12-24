import React, { useEffect, useMemo, useState } from 'react';
import {
  ComposedChart,
  Area,
  CartesianGrid,
  Line,
  ReferenceArea,
  ReferenceDot,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import {
  Activity,
  ChevronLeft,
  ChevronRight,
  Clock,
  Droplets,
  Search,
  Syringe,
  TrendingUp,
  Zap
} from 'lucide-react';
import {
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  InsulinDose,
  SensorLog
} from '../types';
import {
  getLatestValidGlucoseIndex,
  getMeasurementEpochMs,
  getRawGlucoseValue,
  getTrendArrowNumber,
  getTrendArrowSymbol
} from '../lib/glucoseProcessor';
import {
  calculateAverageDailyTDI,
  calculateBolusSuggestion,
  calculateSplitForDays,
  calculateTotalIOB,
  parseFlexibleTimestamp
} from '../lib/insulinProcessor';
import { calculateAndroidDashboardMetrics, DisplayMetric } from '../lib/dashboardMetrics';
import { formatDateTime } from '../lib/dateFormat';
import { formatGlucose, formatIsf as formatIsfUnit, unitLabel } from '../lib/unitConverter';
import { useI18n } from '../lib/i18n';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  capillaries: CapillaryMeasurement[];
  settings: CloudSettings;
  sensorLogs: SensorLog[];
}

type SummaryTab = 0 | 1 | 2 | 3 | 4;

const MetricCell: React.FC<{ label: string; metric: DisplayMetric }> = ({ label, metric }) => (
  <div className="rounded-2xl border border-slate-800/90 bg-slate-950/60 p-3.5 text-center">
    <div className="text-[11px] font-medium text-slate-400">{label}</div>
    <div className="mt-1 text-lg font-bold text-white">{metric.primary}</div>
    {metric.secondary ? (
      <div className="text-xs font-semibold text-cyan-400">{metric.secondary}</div>
    ) : (
      <div className="text-xs text-slate-600">&nbsp;</div>
    )}
  </div>
);

const TirTbrTarCell: React.FC<{ label: string; metric: DisplayMetric }> = ({ label, metric }) => {
  const parseTriple = (text: string): [number, number, number] | null => {
    const matches = [...text.matchAll(/(\d+(?:\.\d+)?)%/g)].map((m) => Number(m[1]));
    return matches.length >= 3 ? [matches[0], matches[1], matches[2]] : null;
  };
  const raw = parseTriple(metric.primary);
  const cal = parseTriple(metric.secondary);
  const bar = cal ?? raw;
  const total = bar ? Math.max(1, bar[0] + bar[1] + bar[2]) : 1;

  return (
    <div className="rounded-2xl border border-slate-800/90 bg-slate-950/60 p-3.5 text-center">
      <div className="text-[11px] font-medium text-slate-400">{label}</div>
      {raw ? (
        <>
          <div className="mt-2 flex h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
            {bar && bar[1] > 0 && (
              <div style={{ width: `${(bar[1] / total) * 100}%` }} className="bg-rose-500" />
            )}
            {bar && bar[0] > 0 && (
              <div style={{ width: `${(bar[0] / total) * 100}%` }} className="bg-emerald-500" />
            )}
            {bar && bar[2] > 0 && (
              <div style={{ width: `${(bar[2] / total) * 100}%` }} className="bg-amber-500" />
            )}
          </div>
          <div className="mt-2 flex items-center justify-center gap-2 text-base font-extrabold">
            <span className="text-emerald-400">{Math.round(raw[0])}%</span>
            <span className="text-slate-600">/</span>
            <span className="text-rose-400">{Math.round(raw[1])}%</span>
            <span className="text-slate-600">/</span>
            <span className="text-amber-400">{Math.round(raw[2])}%</span>
          </div>
          {cal ? (
            <div className="mt-0.5 text-xs font-semibold text-cyan-400">
              Cal: {Math.round(cal[0])}% / {Math.round(cal[1])}% / {Math.round(cal[2])}%
            </div>
          ) : (
            <div className="text-xs text-slate-600">&nbsp;</div>
          )}
        </>
      ) : (
        <>
          <div className="mt-1 text-lg font-bold text-white">{metric.primary}</div>
          <div className="text-xs text-slate-600">&nbsp;</div>
        </>
      )}
    </div>
  );
};

export const Dashboard: React.FC<Props> = ({
  glucose,
  doses,
  capillaries,
  settings,
  sensorLogs
}) => {
  const [hoursWindow, setHoursWindow] = useState<3 | 6 | 12 | 24>(6);
  const [insulinSlide, setInsulinSlide] = useState<0 | 1 | 2>(0);
  const { t } = useI18n();
  const [summaryTab, setSummaryTab] = useState<SummaryTab>(0);
  const [lookupDateTime, setLookupDateTime] = useState(() => {
    const d = new Date();
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  });

  const [nowMs, setNowMs] = useState(() => Date.now());
  const latestIdx = useMemo(
    () => getLatestValidGlucoseIndex(glucose, Math.max(nowMs, Date.now())),
    [glucose, nowMs]
  );
  const latest = glucose[latestIdx];
  const prev = glucose[latestIdx + 1];
  const latestRaw = latest ? getRawGlucoseValue(latest) : 0;
  const latestCal = latest?.calibratedValue ?? latestRaw;
  const latestMs = latest ? getMeasurementEpochMs(latest) : 0;
  const trendSymbol = latest ? getTrendArrowSymbol(getTrendArrowNumber(latest)) : '→';

  const prevCal = prev ? (prev.calibratedValue ?? getRawGlucoseValue(prev)) : null;
  const delta = prevCal !== null && latestCal > 0 ? latestCal - prevCal : null;

  const lowThresh = settings.lowGlucoseThreshold ?? 70;
  const highThresh = settings.highGlucoseThreshold ?? 180;
  const unit = settings.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);

  const statusColors = useMemo(() => {
    if (!latestCal) return 'from-slate-800/80 to-slate-900 border-slate-700 text-slate-200';
    if (latestCal < lowThresh)
      return 'from-rose-950/80 to-slate-900 border-rose-500/60 text-rose-400';
    if (latestCal > highThresh)
      return 'from-amber-950/80 to-slate-900 border-amber-500/60 text-amber-400';
    return 'from-emerald-950/70 to-slate-900 border-emerald-500/50 text-emerald-400';
  }, [latestCal, lowThresh, highThresh]);

  const rapidIob = useMemo(() => calculateTotalIOB(doses, 'RAPID'), [doses]);
  const slowIob = useMemo(() => calculateTotalIOB(doses, 'SLOW'), [doses]);
  const totalIob = rapidIob + slowIob;

  const isManualIsf = Boolean(settings.manualIsf && settings.manualIsf > 0);
  const tdiDays = settings.tdiCalculationDays ?? 7;
  const isfRule = settings.isfRuleConstant ?? 1800;
  const icRule = settings.icRuleConstant ?? 450;

  const computeIsf = (tdiVal: number) => {
    if (isManualIsf) return settings.manualIsf!;
    return tdiVal > 0 ? isfRule / tdiVal : 0;
  };

  const formatIsf = (val: number) =>
    val > 0 ? formatIsfUnit(val, unit) : '--';

  const currentTdi = useMemo(() => {
    if (settings.manualTdi && settings.manualTdi > 0) return settings.manualTdi;
    return calculateAverageDailyTDI(doses, tdiDays);
  }, [doses, settings.manualTdi, tdiDays]);

  const isf = computeIsf(currentTdi);
  const formattedIsf = formatIsf(isf);
  const effectiveIsf = isf > 0 ? isf : 40;

  const predictedDual = useMemo(() => {
    if (!latestRaw) return '--';
    const drop = rapidIob * effectiveIsf;
    const predRaw = Math.round(latestRaw - drop);
    const predCal = Math.round(latestCal - drop);
    return predRaw === predCal
      ? formatGlucose(predRaw, unit)
      : `${formatGlucose(predRaw, unit)} (${formatGlucose(predCal, unit)})`;
  }, [latestRaw, latestCal, rapidIob, effectiveIsf, unit]);

  const targetGlucose = settings.targetGlucose ?? 110;
  const deductIob = settings.deductIobForBolus ?? true;

  const correctionRaw = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: latestRaw || targetGlucose,
        carbsGrams: 0,
        targetGlucose,
        activeRapidIob: rapidIob,
        deductIob,
        icRuleConstant: icRule,
        isfRuleConstant: isfRule,
        doses,
        tdiCalculationDays: tdiDays,
        manualTdi: settings.manualTdi,
        manualIsf: settings.manualIsf,
        bolusTimeProfiles: settings.bolusTimeProfiles
      }),
    [latestRaw, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const correctionCal = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: latestCal || targetGlucose,
        carbsGrams: 0,
        targetGlucose,
        activeRapidIob: rapidIob,
        deductIob,
        icRuleConstant: icRule,
        isfRuleConstant: isfRule,
        doses,
        tdiCalculationDays: tdiDays,
        manualTdi: settings.manualTdi,
        manualIsf: settings.manualIsf,
        bolusTimeProfiles: settings.bolusTimeProfiles
      }),
    [latestCal, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const yesterdaySplit = useMemo(() => calculateSplitForDays(doses, 1, 1), [doses]);
  const weekSplit = useMemo(() => calculateSplitForDays(doses, 6, 0), [doses]);
  const twoWeekSplit = useMemo(() => calculateSplitForDays(doses, 13, 0), [doses]);
  const monthSplit = useMemo(() => calculateSplitForDays(doses, 29, 0), [doses]);
  const quarterSplit = useMemo(() => calculateSplitForDays(doses, 89, 0), [doses]);

  const metrics = useMemo(
    () => calculateAndroidDashboardMetrics(glucose, unit, lowThresh, highThresh),
    [glucose, unit, lowThresh, highThresh]
  );

  useEffect(() => {
    setNowMs(Date.now());
  }, [glucose]);

  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 30000);
    return () => window.clearInterval(id);
  }, []);

  const activeSensor = useMemo(() => {
    const active = sensorLogs.find((s) => !s.endDate && !s.isDeleted) || sensorLogs[0];
    if (!active) return null;
    const expiryMs = Date.parse(active.expiryDate);
    if (Number.isNaN(expiryMs)) return active;
    const remainingMs = Math.max(0, expiryMs - nowMs);
    return { ...active, remainingMs };
  }, [sensorLogs, nowMs]);

  const chartData = useMemo(() => {
    const cutoff = Date.now() - hoursWindow * 3600000;
    const points = glucose
      .filter((m) => getMeasurementEpochMs(m) >= cutoff)
      .slice()
      .reverse()
      .map((m) => {
        const ms = getMeasurementEpochMs(m);
        const raw = getRawGlucoseValue(m);
        const cal = m.calibratedValue ?? raw;
        const d = new Date(ms);
        return {
          ms,
          time: `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`,
          raw: raw as number | null,
          calibrated: cal as number | null,
          projected: null as number | null
        };
      });

    // Add 30m and 60m projection based on recent slope + active IOB effect
    if (points.length >= 2) {
      const last = points[points.length - 1];
      const prevPt = points[Math.max(0, points.length - 4)];
      const dtMins = Math.max(1, (last.ms - prevPt.ms) / 60000);
      const slopePerMin = ((last.calibrated ?? 0) - (prevPt.calibrated ?? 0)) / dtMins;
      const clampedSlope = Math.max(-3, Math.min(3, slopePerMin));
      const iob30 = calculateTotalIOB(doses, 'RAPID', last.ms + 30 * 60000);
      const iob60 = calculateTotalIOB(doses, 'RAPID', last.ms + 60 * 60000);
      const drop30 = Math.max(0, rapidIob - iob30) * effectiveIsf;
      const drop60 = Math.max(0, rapidIob - iob60) * effectiveIsf;

      last.projected = last.calibrated;
      const d30 = new Date(last.ms + 30 * 60000);
      const d60 = new Date(last.ms + 60 * 60000);
      points.push({
        ms: last.ms + 30 * 60000,
        time: `${String(d30.getHours()).padStart(2, '0')}:${String(d30.getMinutes()).padStart(2, '0')}`,
        raw: null,
        calibrated: null,
        projected: Math.max(40, Math.min(350, Math.round((last.calibrated ?? 100) + clampedSlope * 30 - drop30)))
      });
      points.push({
        ms: last.ms + 60 * 60000,
        time: `${String(d60.getHours()).padStart(2, '0')}:${String(d60.getMinutes()).padStart(2, '0')}`,
        raw: null,
        calibrated: null,
        projected: Math.max(40, Math.min(350, Math.round((last.calibrated ?? 100) + clampedSlope * 60 - drop60)))
      });
    }
    return points;
  }, [glucose, hoursWindow, doses, rapidIob, effectiveIsf]);

  const eventMarkers = useMemo(() => {
    const cutoff = Date.now() - hoursWindow * 3600000;
    const realPts = chartData.filter((p) => p.calibrated !== null);
    if (realPts.length === 0) return { rapid: [], slow: [], caps: [] };

    const findNearestTime = (targetMs: number) => {
      let best = realPts[0];
      let bestDiff = Math.abs(realPts[0].ms - targetMs);
      for (const p of realPts) {
        const diff = Math.abs(p.ms - targetMs);
        if (diff < bestDiff) {
          best = p;
          bestDiff = diff;
        }
      }
      return bestDiff <= 25 * 60000 ? best : null;
    };

    const rapid: Array<{ time: string; y: number; label: string }> = [];
    const slow: Array<{ time: string; y: number; label: string }> = [];
    for (const d of doses) {
      if (d.isDeleted) continue;
      const ms = parseFlexibleTimestamp(d.timestamp);
      if (!ms || ms < cutoff) continue;
      const nearest = findNearestTime(ms);
      if (!nearest || nearest.calibrated === null) continue;
      const item = { time: nearest.time, y: nearest.calibrated, label: `${d.units}U` };
      if (d.type === 'RAPID') rapid.push(item);
      else slow.push(item);
    }

    const caps: Array<{ time: string; y: number; label: string }> = [];
    for (const c of capillaries) {
      if (c.isDeleted) continue;
      const ms = parseFlexibleTimestamp(c.timestamp);
      if (!ms || ms < cutoff) continue;
      const nearest = findNearestTime(ms);
      if (!nearest) continue;
      caps.push({ time: nearest.time, y: c.value, label: `${c.value}` });
    }

    return { rapid, slow, caps };
  }, [chartData, doses, capillaries, hoursWindow]);

  const minsAgo = latestMs ? Math.max(0, Math.floor((nowMs - latestMs) / 60000)) : null;

  const lookupResult = useMemo(() => {
    if (!lookupDateTime || glucose.length === 0) return null;
    const targetMs = new Date(lookupDateTime).getTime();
    if (Number.isNaN(targetMs)) return null;

    const maxAllowedMs = nowMs + 2 * 60_000;
    const candidates =
      targetMs <= maxAllowedMs
        ? glucose.filter((m) => getMeasurementEpochMs(m) <= maxAllowedMs)
        : glucose;
    const pool = candidates.length > 0 ? candidates : glucose;

    let closest = pool[0];
    let bestDiff = Math.abs(getMeasurementEpochMs(pool[0]) - targetMs);
    for (const m of pool) {
      const diff = Math.abs(getMeasurementEpochMs(m) - targetMs);
      if (diff < bestDiff) {
        closest = m;
        bestDiff = diff;
      }
    }

    const closestMs = getMeasurementEpochMs(closest);
    const raw = getRawGlucoseValue(closest);
    const cal = closest.calibratedValue ?? raw;
    const arrow = getTrendArrowSymbol(getTrendArrowNumber(closest));
    const rapidAtTime = calculateTotalIOB(doses, 'RAPID', targetMs);
    const slowAtTime = calculateTotalIOB(doses, 'SLOW', targetMs);

    return {
      closestMs,
      diffMins: Math.round(bestDiff / 60000),
      raw,
      cal,
      arrow,
      rapidAtTime,
      slowAtTime
    };
  }, [lookupDateTime, glucose, doses]);

  return (
    <div className="space-y-6">
      {/* Hero Glucose Card (Android-style CornerMetrics + Center Glucose + Insulin Carousel) */}
      <div
        className={`relative overflow-hidden rounded-3xl border bg-gradient-to-br p-6 shadow-xl ${statusColors}`}
      >
        {/* Top Corner Metrics: HbA1c 90d & Today Avg */}
        <div className="mb-4 flex flex-wrap items-start justify-between gap-4 border-b border-white/10 pb-3">
          <div>
            <div className="text-[11px] font-medium uppercase tracking-wider text-slate-400">
              {t('HbA1c Estimada (90d)', 'Estimated HbA1c (90d)')}
            </div>
            <div className="mt-0.5 flex items-baseline gap-1.5">
              <span className="text-lg font-bold text-white">{metrics.estimatedA1c.primary}</span>
              {metrics.estimatedA1c.secondary && (
                <span className="text-sm font-semibold text-cyan-300">
                  {metrics.estimatedA1c.secondary}
                </span>
              )}
            </div>
          </div>
          <div className="text-right">
            <div className="text-[11px] font-medium uppercase tracking-wider text-slate-400">
              {t('Media Hoy', 'Today Avg')}
            </div>
            <div className="mt-0.5 flex items-baseline justify-end gap-1.5">
              <span className="text-lg font-bold text-white">{metrics.todayAvg.primary}</span>
              {metrics.todayAvg.secondary && (
                <span className="text-sm font-semibold text-cyan-300">
                  {metrics.todayAvg.secondary}
                </span>
              )}
            </div>
          </div>
        </div>

        <div className="flex flex-col gap-6 lg:flex-row lg:items-center lg:justify-between">
          <div>
            <div className="mb-2 flex items-center gap-2 text-xs font-medium uppercase tracking-wider text-slate-400">
              <Activity className="h-4 w-4" />
              <span>{t('Glucosa Actual (Real / Calibrada)', 'Current Glucose (Raw / Calibrated)')}</span>
            </div>
            {latest ? (
              <div className="flex items-baseline gap-3">
                <span className="text-5xl font-bold tracking-tight text-white md:text-6xl">
                  {formatGlucose(latestRaw, unit)}
                </span>
                <span className="text-2xl font-semibold text-slate-300 md:text-3xl">
                  ({formatGlucose(latestCal, unit)})
                </span>
                <span className="text-sm font-medium text-slate-400">{uLabel}</span>
                <span className="text-4xl font-bold">{trendSymbol}</span>
                {delta !== null && (
                  <span className="rounded-full bg-slate-950/60 px-2.5 py-1 text-xs font-semibold text-slate-200">
                    {delta === 0
                      ? `0 ${uLabel}`
                      : `${delta > 0 ? '+' : '-'}${formatGlucose(Math.abs(delta), unit)} ${uLabel}`}
                  </span>
                )}
              </div>
            ) : (
              <div className="text-2xl font-semibold text-slate-400">
                {t('Sin lecturas recientes', 'No recent readings')}
              </div>
            )}

            <div className="mt-3 flex flex-wrap items-center gap-4 text-xs text-slate-400">
              <span className="flex items-center gap-1.5">
                <Clock className="h-3.5 w-3.5" />
                {latestMs
                  ? `${formatDateTime(latestMs)} (${t(`hace ${minsAgo} min`, `${minsAgo} min ago`)})`
                  : t('Esperando sincronización...', 'Waiting for sync...')}
              </span>
              {activeSensor && 'remainingMs' in activeSensor && typeof activeSensor.remainingMs === 'number' && (() => {
                const totalMins = Math.max(0, Math.floor(activeSensor.remainingMs / 60000));
                const d = Math.floor(totalMins / 1440);
                const h = Math.floor((totalMins % 1440) / 60);
                const m = totalMins % 60;
                return (
                  <span
                    className="rounded-full border border-slate-700 bg-slate-950/50 px-2.5 py-0.5 text-slate-300"
                    title={t(`${d} días, ${h} horas, ${m} minutos restantes`, `${d} days, ${h} hours, ${m} minutes remaining`)}
                  >
                    Sensor {activeSensor.serialNumber}: {d}d {h}h {m}m {t('restantes', 'remaining')}
                  </span>
                );
              })()}
            </div>
          </div>

          {/* 3-Slide Insulin & FS Carousel */}
          <div className="w-full max-w-md rounded-2xl border border-slate-800/80 bg-slate-950/60 p-4 backdrop-blur">
            <div className="mb-2 flex items-center justify-between text-[11px] font-medium text-slate-400">
              <span>
                {insulinSlide === 0
                  ? t('Insulina Activa (IOB) & Predicción', 'Active Insulin (IOB) & Prediction')
                  : insulinSlide === 1
                    ? t('Histórico de Insulina (Rápida / Lenta)', 'Insulin History (Rapid / Slow)')
                    : t('Histórico Factor de Sensibilidad (FS)', 'Sensitivity Factor (ISF) History')}
              </span>
              <div className="flex items-center gap-1">
                <button
                  onClick={() => setInsulinSlide(((insulinSlide + 2) % 3) as 0 | 1 | 2)}
                  className="rounded p-1 hover:bg-slate-800 hover:text-white"
                >
                  <ChevronLeft className="h-3.5 w-3.5" />
                </button>
                <div className="flex gap-1 px-1">
                  {[0, 1, 2].map((idx) => (
                    <button
                      key={idx}
                      onClick={() => setInsulinSlide(idx as 0 | 1 | 2)}
                      className={`h-1.5 rounded-full transition-all ${
                        insulinSlide === idx ? 'w-4 bg-cyan-400' : 'w-1.5 bg-slate-600'
                      }`}
                    />
                  ))}
                </div>
                <button
                  onClick={() => setInsulinSlide(((insulinSlide + 1) % 3) as 0 | 1 | 2)}
                  className="rounded p-1 hover:bg-slate-800 hover:text-white"
                >
                  <ChevronRight className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>

            {insulinSlide === 0 && (
              <div className="grid grid-cols-3 gap-2 text-center">
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-cyan-400">
                    <Syringe className="h-3 w-3" /> {t('Rápida', 'Rapid')}
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{rapidIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-cyan-300/80">Pred: {predictedDual}</div>
                </div>
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-violet-400">
                    <Droplets className="h-3 w-3" /> {t('Lenta', 'Slow')}
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{slowIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-slate-400">
                    Corr: {correctionRaw.suggestedTotal} ({correctionCal.suggestedTotal}) U
                  </div>
                </div>
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-amber-400">
                    <Zap className="h-3 w-3" /> {t('Total / FS', 'Total / ISF')}
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{totalIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-amber-300">
                    {t('FS', 'ISF')}: {formattedIsf} {isManualIsf ? '(M)' : '(C)'}
                  </div>
                </div>
              </div>
            )}

            {insulinSlide === 1 && (
              <div className="grid grid-cols-3 gap-2 text-center">
                {[
                  { label: t('Ayer', 'Yesterday'), data: yesterdaySplit },
                  { label: t('Media 7d', '7d Avg'), data: weekSplit },
                  { label: t('Media 30d', '30d Avg'), data: monthSplit }
                ].map((item) => (
                  <div key={item.label} className="rounded-xl bg-slate-900/80 p-2.5">
                    <div className="text-base font-bold text-white">{item.data.total.toFixed(1)} U</div>
                    <div className="text-[10px] text-cyan-300">
                      {item.data.rapid.toFixed(1)}R / {item.data.slow.toFixed(1)}L
                    </div>
                    <div className="mt-0.5 text-[10px] text-slate-400">{item.label}</div>
                  </div>
                ))}
              </div>
            )}

            {insulinSlide === 2 && (
              <div className="grid grid-cols-5 gap-1.5 text-center">
                {[
                  { label: t('Ayer', 'Yesterday'), val: computeIsf(yesterdaySplit.total) },
                  { label: '7d', val: computeIsf(weekSplit.total) },
                  { label: '14d', val: computeIsf(twoWeekSplit.total) },
                  { label: '30d', val: computeIsf(monthSplit.total) },
                  { label: '90d', val: computeIsf(quarterSplit.total) }
                ].map((item) => (
                  <div key={item.label} className="rounded-xl bg-slate-900/80 p-2">
                    <div className="text-sm font-bold text-amber-300">{formatIsf(item.val)}</div>
                    <div className="text-[10px] text-slate-400">{item.label}</div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Resumen Glucémico (5-Tab Card matching Android DashboardScreen) */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h3 className="text-base font-semibold text-white">
            {t('Resumen Glucémico', 'Glycemic Summary')}
          </h3>
          <div className="flex flex-wrap gap-1 rounded-xl bg-slate-950 p-1">
            {[
              t('Promedios', 'Averages'),
              t('Por Comidas', 'By Meals'),
              t('Hipos (30d)', 'Hypos (30d)'),
              t('Variabilidad CV%', 'Variability CV%'),
              'TIR / TBR / TAR'
            ].map((title, idx) => (
              <button
                key={idx}
                onClick={() => setSummaryTab(idx as SummaryTab)}
                className={`rounded-lg px-3 py-1 text-xs font-medium transition ${
                  summaryTab === idx
                    ? 'bg-cyan-500 text-slate-950'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                {title}
              </button>
            ))}
          </div>
        </div>

        {summaryTab === 0 && (
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <MetricCell label={t('Ayer', 'Yesterday')} metric={metrics.yesterdayAvg} />
            <MetricCell label={t('Semana (7d)', 'Week (7d)')} metric={metrics.weekAvg} />
            <MetricCell label={t('Mes (30d)', 'Month (30d)')} metric={metrics.monthAvg} />
          </div>
        )}

        {summaryTab === 1 && (
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            <MetricCell label={t('Desayuno (05–12h)', 'Breakfast (05–12h)')} metric={metrics.breakfastMonthAvg} />
            <MetricCell label={t('Comida (12–17h)', 'Lunch (12–17h)')} metric={metrics.lunchMonthAvg} />
            <MetricCell label={t('Cena (17–00h)', 'Dinner (17–00h)')} metric={metrics.dinnerMonthAvg} />
            <MetricCell label={t('Noche (00–05h)', 'Night (00–05h)')} metric={metrics.nightMonthAvg} />
          </div>
        )}

        {summaryTab === 2 && (
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            {[
              { label: t('Desayuno', 'Breakfast'), data: metrics.breakfastHypos },
              { label: t('Comida', 'Lunch'), data: metrics.lunchHypos },
              { label: t('Cena', 'Dinner'), data: metrics.dinnerHypos },
              { label: t('Noche', 'Night'), data: metrics.nightHypos }
            ].map((item) => (
              <div
                key={item.label}
                className="rounded-2xl border border-slate-800/90 bg-slate-950/60 p-3.5 text-center"
              >
                <div className="text-[11px] font-medium text-slate-400">{item.label}</div>
                <div className="mt-1 text-lg font-bold text-rose-400">{item.data.offset}</div>
                <div className="text-xs font-semibold text-slate-300">
                  ({item.data.count} cal.)
                </div>
              </div>
            ))}
          </div>
        )}

        {summaryTab === 3 && (
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            <MetricCell label={t('CV% 7 días', 'CV% 7 days')} metric={metrics.cv7d} />
            <MetricCell label={t('CV% 14 días', 'CV% 14 days')} metric={metrics.cv14d} />
            <MetricCell label={t('CV% 30 días', 'CV% 30 days')} metric={metrics.cv30d} />
            <MetricCell label={t('CV% 90 días', 'CV% 90 days')} metric={metrics.cv90d} />
          </div>
        )}

        {summaryTab === 4 && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center justify-center gap-x-5 gap-y-1.5 rounded-xl border border-slate-800/80 bg-slate-950/50 px-3 py-2 text-xs text-slate-300">
              <span className="inline-flex items-center gap-1.5">
                <span className="h-2 w-2 rounded-full bg-emerald-400" />
                <span>TIR ({formatGlucose(lowThresh, unit)}–{formatGlucose(highThresh, unit)} {uLabel}): <b className="text-emerald-400">≥ 70%</b></span>
              </span>
              <span className="inline-flex items-center gap-1.5">
                <span className="h-2 w-2 rounded-full bg-rose-400" />
                <span>TBR (&lt; {formatGlucose(lowThresh, unit)} {uLabel}): <b className="text-rose-400">≤ 4%</b></span>
              </span>
              <span className="inline-flex items-center gap-1.5">
                <span className="h-2 w-2 rounded-full bg-amber-400" />
                <span>TAR (&gt; {formatGlucose(highThresh, unit)} {uLabel}): <b className="text-amber-400">≤ 25%</b></span>
              </span>
            </div>
            <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
              <TirTbrTarCell label={t('7 días', '7 days')} metric={metrics.tirTbr7d} />
              <TirTbrTarCell label={t('14 días', '14 days')} metric={metrics.tirTbr14d} />
              <TirTbrTarCell label={t('30 días', '30 days')} metric={metrics.tirTbr30d} />
              <TirTbrTarCell label={t('90 días', '90 days')} metric={metrics.tirTbr90d} />
            </div>
          </div>
        )}
      </div>

      {/* Trend Graph */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <TrendingUp className="h-5 w-5 text-cyan-400" />
            <h3 className="text-base font-semibold text-white">
              {t('Tendencia de Glucosa', 'Glucose Trend')}
            </h3>
          </div>
          <div className="flex gap-1 rounded-xl bg-slate-950 p-1">
            {([3, 6, 12, 24] as const).map((h) => (
              <button
                key={h}
                onClick={() => setHoursWindow(h)}
                className={`rounded-lg px-3 py-1 text-xs font-medium transition ${
                  hoursWindow === h
                    ? 'bg-cyan-500 text-slate-950'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                {h}h
              </button>
            ))}
          </div>
        </div>

        <div className="h-72 w-full">
          {chartData.length > 0 ? (
            <ResponsiveContainer width="100%" height="100%">
              <ComposedChart data={chartData} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
                <defs>
                  <linearGradient id="calGrad" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#06b6d4" stopOpacity={0.35} />
                    <stop offset="95%" stopColor="#06b6d4" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                <XAxis dataKey="time" stroke="#64748b" fontSize={11} minTickGap={25} />
                <YAxis
                  domain={[40, 320]}
                  stroke="#64748b"
                  fontSize={11}
                  tickFormatter={(v) => formatGlucose(v, unit)}
                />
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#0f172a',
                    borderColor: '#334155',
                    borderRadius: '12px',
                    fontSize: '12px'
                  }}
                  formatter={(value: unknown, name: unknown) => [
                    typeof value === 'number' ? `${formatGlucose(value, unit)} ${uLabel}` : String(value ?? ''),
                    String(name ?? '')
                  ]}
                />
                <ReferenceArea y1={lowThresh} y2={highThresh} fill="#10b981" fillOpacity={0.07} />
                <Area
                  type="monotone"
                  dataKey="calibrated"
                  name={`${t('Calibrada', 'Calibrated')} (${uLabel})`}
                  stroke="#06b6d4"
                  strokeWidth={2.5}
                  fill="url(#calGrad)"
                />
                <Line
                  type="monotone"
                  dataKey="raw"
                  name={`${t('Sensor Real', 'Raw Sensor')} (${uLabel})`}
                  stroke="#94a3b8"
                  strokeWidth={1.5}
                  strokeDasharray="4 4"
                  dot={false}
                />
                <Line
                  type="monotone"
                  dataKey="projected"
                  name={`${t('Proyección 30–60m', 'Projection 30–60m')} (${uLabel})`}
                  stroke="#f59e0b"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={{ r: 3, fill: '#f59e0b' }}
                />
                {eventMarkers.rapid.map((m, idx) => (
                  <ReferenceDot
                    key={`r-${idx}`}
                    x={m.time}
                    y={m.y}
                    r={5}
                    fill="#22d3ee"
                    stroke="#0f172a"
                    strokeWidth={1.5}
                    label={{ value: m.label, position: 'top', fill: '#22d3ee', fontSize: 10 }}
                  />
                ))}
                {eventMarkers.slow.map((m, idx) => (
                  <ReferenceDot
                    key={`s-${idx}`}
                    x={m.time}
                    y={m.y}
                    r={5}
                    fill="#8b5cf6"
                    stroke="#0f172a"
                    strokeWidth={1.5}
                    label={{ value: m.label, position: 'bottom', fill: '#a78bfa', fontSize: 10 }}
                  />
                ))}
                {eventMarkers.caps.map((m, idx) => (
                  <ReferenceDot
                    key={`c-${idx}`}
                    x={m.time}
                    y={m.y}
                    r={5}
                    fill="#f43f5e"
                    stroke="#ffffff"
                    strokeWidth={1.5}
                  />
                ))}
              </ComposedChart>
            </ResponsiveContainer>
          ) : (
            <div className="flex h-full items-center justify-center text-sm text-slate-500">
              {t(
                `No hay datos de glucosa en las últimas ${hoursWindow} horas.`,
                `No glucose data in the last ${hoursWindow} hours.`
              )}
            </div>
          )}
        </div>
      </div>

      {/* Point-in-Time Glucose & IOB Lookup */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="flex flex-col gap-4 md:flex-row md:items-center md:justify-between">
          <div>
            <div className="flex items-center gap-2">
              <Search className="h-4 w-4 text-cyan-400" />
              <h3 className="text-sm font-semibold text-white">
                {t('Consultar Glucosa en Fecha y Hora Concreta', 'Point-in-Time Glucose Lookup')}
              </h3>
            </div>
            <p className="mt-1 text-xs text-slate-400">
              {t(
                'Elige cualquier día y hora de los últimos 90 días para ver la lectura más cercana y la insulina activa en ese instante.',
                'Pick any date and time from the last 90 days to see the closest reading and active insulin at that moment.'
              )}
            </p>
          </div>

          <input
            type="datetime-local"
            value={lookupDateTime}
            onChange={(e) => setLookupDateTime(e.target.value)}
            className="rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-white focus:border-cyan-500 focus:outline-none"
          />
        </div>

        {lookupResult ? (
          <div className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
            <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-3.5">
              <div className="text-[11px] text-slate-400">
                {t('Glucosa (Real / Calibrada)', 'Glucose (Raw / Calibrated)')}
              </div>
              <div className="mt-1 text-xl font-bold text-white">
                {formatGlucose(lookupResult.raw, unit)}{' '}
                <span className="text-sm font-semibold text-cyan-400">
                  ({formatGlucose(lookupResult.cal, unit)})
                </span>{' '}
                <span>{lookupResult.arrow}</span>
              </div>
              <div className="text-[10px] text-slate-500">{uLabel}</div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-3.5">
              <div className="text-[11px] text-slate-400">
                {t('Hora exacta de lectura', 'Exact reading time')}
              </div>
              <div className="mt-1 font-mono text-xs font-semibold text-white">
                {formatDateTime(lookupResult.closestMs)}
              </div>
              <div className="mt-1 text-[10px] text-slate-500">
                {t('Diferencia', 'Difference')}: {lookupResult.diffMins} min
              </div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-3.5">
              <div className="text-[11px] text-slate-400">
                {t('IOB Rápida en ese momento', 'Rapid IOB at that time')}
              </div>
              <div className="mt-1 text-xl font-bold text-cyan-300">
                {lookupResult.rapidAtTime.toFixed(2)} U
              </div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-3.5">
              <div className="text-[11px] text-slate-400">
                {t('IOB Lenta en ese momento', 'Slow IOB at that time')}
              </div>
              <div className="mt-1 text-xl font-bold text-violet-300">
                {lookupResult.slowAtTime.toFixed(2)} U
              </div>
            </div>
          </div>
        ) : (
          <div className="mt-3 text-xs text-slate-500">
            {t('No hay lecturas cargadas para consultar.', 'No readings loaded to query.')}
          </div>
        )}
      </div>
    </div>
  );
};
