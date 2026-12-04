import React, { useMemo, useState } from 'react';
import {
  Area,
  AreaChart,
  CartesianGrid,
  ReferenceArea,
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
  Syringe,
  TrendingUp,
  Zap
} from 'lucide-react';
import { CloudSettings, GlucoseMeasurement, InsulinDose, SensorLog } from '../types';
import {
  getMeasurementEpochMs,
  getRawGlucoseValue,
  getTrendArrowNumber,
  getTrendArrowSymbol
} from '../lib/glucoseProcessor';
import {
  calculateAverageDailyTDI,
  calculateBolusSuggestion,
  calculateSplitForDays,
  calculateTotalIOB
} from '../lib/insulinProcessor';
import { calculateReportMetrics } from '../lib/reportCalculator';
import { formatDateTime } from '../lib/dateFormat';
import { formatGlucose, unitLabel } from '../lib/unitConverter';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  settings: CloudSettings;
  sensorLogs: SensorLog[];
}

export const Dashboard: React.FC<Props> = ({ glucose, doses, settings, sensorLogs }) => {
  const [hoursWindow, setHoursWindow] = useState<3 | 6 | 12 | 24>(6);
  const [insulinSlide, setInsulinSlide] = useState<0 | 1 | 2>(0);
  const [metricsSlide, setMetricsSlide] = useState<0 | 1>(0);

  const latest = glucose[0];
  const prev = glucose[1];
  const latestRaw = latest ? getRawGlucoseValue(latest) : 0;
  const latestCal = latest?.calibratedValue ?? latestRaw;
  const latestMs = latest ? getMeasurementEpochMs(latest) : 0;
  const trendSymbol = latest ? getTrendArrowSymbol(getTrendArrowNumber(latest)) : '→';

  const prevCal = prev ? (prev.calibratedValue ?? getRawGlucoseValue(prev)) : null;
  const delta = prevCal !== null && latestCal > 0 ? latestCal - prevCal : null;

  const lowThresh = settings.lowGlucoseThreshold ?? 70;
  const highThresh = settings.highGlucoseThreshold ?? 180;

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
    val > 0 ? (val % 1 === 0 ? val.toFixed(0) : val.toFixed(1)) : '--';

  const currentTdi = useMemo(() => {
    if (settings.manualTdi && settings.manualTdi > 0) return settings.manualTdi;
    return calculateAverageDailyTDI(doses, tdiDays);
  }, [doses, settings.manualTdi, tdiDays]);

  const isf = computeIsf(currentTdi);
  const formattedIsf = formatIsf(isf);
  const effectiveIsf = isf > 0 ? isf : 40;

  const unit = settings.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);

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

  // Insulin & FS slides data (Ayer, 7d, 14d, 30d, 90d)
  const yesterdaySplit = useMemo(() => calculateSplitForDays(doses, 1, 1), [doses]);
  const weekSplit = useMemo(() => calculateSplitForDays(doses, 6, 0), [doses]);
  const twoWeekSplit = useMemo(() => calculateSplitForDays(doses, 13, 0), [doses]);
  const monthSplit = useMemo(() => calculateSplitForDays(doses, 29, 0), [doses]);
  const quarterSplit = useMemo(() => calculateSplitForDays(doses, 89, 0), [doses]);

  // Glucose stats slides (24h, 7d, 14d, 30d, 90d)
  const metrics24h = useMemo(() => calculateReportMetrics(glucose, doses, 1, true), [glucose, doses]);
  const metrics7d = useMemo(() => calculateReportMetrics(glucose, doses, 7, true), [glucose, doses]);
  const metrics14d = useMemo(() => calculateReportMetrics(glucose, doses, 14, true), [glucose, doses]);
  const metrics30d = useMemo(() => calculateReportMetrics(glucose, doses, 30, true), [glucose, doses]);
  const metrics90dCal = useMemo(() => calculateReportMetrics(glucose, doses, 90, true), [glucose, doses]);
  const metrics90dRaw = useMemo(() => calculateReportMetrics(glucose, doses, 90, false), [glucose, doses]);

  const activeSensor = useMemo(() => {
    const active = sensorLogs.find((s) => !s.endDate && !s.isDeleted) || sensorLogs[0];
    if (!active) return null;
    const expiryMs = Date.parse(active.expiryDate);
    if (Number.isNaN(expiryMs)) return active;
    const daysLeft = Math.max(0, (expiryMs - Date.now()) / 86400000);
    return { ...active, daysLeft };
  }, [sensorLogs]);

  const chartData = useMemo(() => {
    const cutoff = Date.now() - hoursWindow * 3600000;
    return glucose
      .filter((m) => getMeasurementEpochMs(m) >= cutoff)
      .slice()
      .reverse()
      .map((m) => {
        const ms = getMeasurementEpochMs(m);
        const raw = getRawGlucoseValue(m);
        const cal = m.calibratedValue ?? raw;
        const d = new Date(ms);
        return {
          time: `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`,
          raw,
          calibrated: cal
        };
      });
  }, [glucose, hoursWindow]);

  const minsAgo = latestMs ? Math.max(0, Math.floor((Date.now() - latestMs) / 60000)) : null;

  return (
    <div className="space-y-6">
      {/* Hero Glucose Card */}
      <div
        className={`relative overflow-hidden rounded-3xl border bg-gradient-to-br p-6 shadow-xl ${statusColors}`}
      >
        <div className="flex flex-col gap-6 lg:flex-row lg:items-center lg:justify-between">
          <div>
            <div className="mb-2 flex items-center gap-2 text-xs font-medium uppercase tracking-wider text-slate-400">
              <Activity className="h-4 w-4" />
              <span>Glucosa Actual (Real / Calibrada)</span>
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
                    {delta >= 0 ? '+' : '-'}
                    {formatGlucose(Math.abs(delta), unit)} {uLabel}
                  </span>
                )}
              </div>
            ) : (
              <div className="text-2xl font-semibold text-slate-400">Sin lecturas recientes</div>
            )}

            <div className="mt-3 flex flex-wrap items-center gap-4 text-xs text-slate-400">
              <span className="flex items-center gap-1.5">
                <Clock className="h-3.5 w-3.5" />
                {latestMs
                  ? `${formatDateTime(latestMs)} (hace ${minsAgo} min)`
                  : 'Esperando sincronización...'}
              </span>
              {activeSensor && 'daysLeft' in activeSensor && (
                <span className="rounded-full border border-slate-700 bg-slate-950/50 px-2.5 py-0.5 text-slate-300">
                  Sensor {activeSensor.serialNumber}: {activeSensor.daysLeft?.toFixed(1)} días restantes
                </span>
              )}
            </div>
          </div>

          {/* 3-Slide Insulin & FS Carousel (Matches Android HorizontalPager) */}
          <div className="w-full max-w-md rounded-2xl border border-slate-800/80 bg-slate-950/60 p-4 backdrop-blur">
            <div className="mb-2 flex items-center justify-between text-[11px] font-medium text-slate-400">
              <span>
                {insulinSlide === 0
                  ? 'Insulina Activa (IOB) & Predicción'
                  : insulinSlide === 1
                    ? 'Histórico de Insulina (Rápida / Lenta)'
                    : 'Histórico Factor de Sensibilidad (FS)'}
              </span>
              <div className="flex items-center gap-1">
                <button
                  onClick={() => setInsulinSlide(((insulinSlide + 2) % 3) as 0 | 1 | 2)}
                  className="rounded p-1 hover:bg-slate-800 hover:text-white"
                  title="Anterior"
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
                  title="Siguiente"
                >
                  <ChevronRight className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>

            {insulinSlide === 0 && (
              <div className="grid grid-cols-3 gap-2 text-center">
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-cyan-400">
                    <Syringe className="h-3 w-3" /> Rápida
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{rapidIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-cyan-300/80">Pred: {predictedDual}</div>
                </div>
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-violet-400">
                    <Droplets className="h-3 w-3" /> Lenta
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{slowIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-slate-400">
                    Corr: {correctionRaw.suggestedTotal} ({correctionCal.suggestedTotal}) U
                  </div>
                </div>
                <div className="rounded-xl bg-slate-900/80 p-2.5">
                  <div className="flex items-center justify-center gap-1 text-[11px] text-amber-400">
                    <Zap className="h-3 w-3" /> Total / FS
                  </div>
                  <div className="mt-0.5 text-lg font-bold text-white">{totalIob.toFixed(2)} U</div>
                  <div className="text-[10px] text-amber-300">
                    FS: {formattedIsf} {isManualIsf ? '(M)' : '(C)'}
                  </div>
                </div>
              </div>
            )}

            {insulinSlide === 1 && (
              <div className="grid grid-cols-3 gap-2 text-center">
                {[
                  { label: 'Ayer', data: yesterdaySplit },
                  { label: 'Media 7d', data: weekSplit },
                  { label: 'Media 30d', data: monthSplit }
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
                  { label: 'Ayer', val: computeIsf(yesterdaySplit.total) },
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

      {/* 2-Slide Metrics Strip (HbA1c 90d, TIR, CV%, Multi-period summary) */}
      <div className="space-y-2">
        <div className="flex items-center justify-between px-1 text-xs text-slate-400">
          <span>
            {metricsSlide === 0
              ? 'Resumen Glucémico (24h & 90d)'
              : 'Comparativa Multi-Periodo (7d / 14d / 30d / 90d)'}
          </span>
          <div className="flex items-center gap-1">
            <button
              onClick={() => setMetricsSlide(metricsSlide === 0 ? 1 : 0)}
              className="rounded-lg border border-slate-800 bg-slate-900 px-2.5 py-1 text-[11px] text-slate-300 hover:bg-slate-800"
            >
              {metricsSlide === 0 ? 'Ver 7d / 14d / 30d / 90d →' : '← Ver Resumen 24h'}
            </button>
          </div>
        </div>

        {metricsSlide === 0 ? (
          <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
            <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Tiempo en Rango (24h)</div>
              <div className="mt-1 text-2xl font-bold text-emerald-400">
                {metrics24h.tir.toFixed(1)}%
              </div>
              <div className="mt-1 text-[11px] text-slate-500">Objetivo ≥ 70%</div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">HbA1c Estimada (90d)</div>
              <div className="mt-1 text-2xl font-bold text-white">
                {metrics90dRaw.readingsCount >= 10 ? `${metrics90dRaw.gmi.toFixed(1)}%` : '--'}{' '}
                <span className="text-base font-semibold text-cyan-400">
                  {metrics90dCal.readingsCount >= 10 ? `(${metrics90dCal.gmi.toFixed(1)}%)` : ''}
                </span>
              </div>
              <div className="mt-1 text-[11px] text-slate-500">
                Media 24h: {formatGlucose(metrics24h.avgGlucose, unit)} {uLabel}
              </div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Variabilidad (CV% 14d)</div>
              <div
                className={`mt-1 text-2xl font-bold ${
                  metrics14d.cv <= 36 ? 'text-cyan-400' : 'text-amber-400'
                }`}
              >
                {metrics14d.cv.toFixed(1)}%
              </div>
              <div className="mt-1 text-[11px] text-slate-500">Objetivo ≤ 36%</div>
            </div>
            <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Lecturas (24h)</div>
              <div className="mt-1 text-2xl font-bold text-slate-200">{metrics24h.readingsCount}</div>
              <div className="mt-1 text-[11px] text-slate-500">
                Bajo rango: {(metrics24h.tbrLow + metrics24h.tbrVLow).toFixed(1)}%
              </div>
            </div>
          </div>
        ) : (
          <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
            {[
              { label: '7 días', m: metrics7d },
              { label: '14 días', m: metrics14d },
              { label: '30 días', m: metrics30d },
              { label: '90 días', m: metrics90dCal }
            ].map((item) => (
              <div key={item.label} className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
                <div className="text-xs font-semibold text-cyan-400">{item.label}</div>
                <div className="mt-1 text-xl font-bold text-white">
                  {formatGlucose(item.m.avgGlucose, unit)} {uLabel}
                </div>
                <div className="mt-1 flex justify-between text-[11px] text-slate-400">
                  <span>TIR: {item.m.tir.toFixed(0)}%</span>
                  <span>CV: {item.m.cv.toFixed(0)}%</span>
                  <span>A1c: {item.m.gmi.toFixed(1)}%</span>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Trend Graph */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <TrendingUp className="h-5 w-5 text-cyan-400" />
            <h3 className="text-base font-semibold text-white">Tendencia de Glucosa</h3>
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
              <AreaChart data={chartData} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
                <defs>
                  <linearGradient id="calGrad" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#06b6d4" stopOpacity={0.35} />
                    <stop offset="95%" stopColor="#06b6d4" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                <XAxis dataKey="time" stroke="#64748b" fontSize={11} minTickGap={25} />
                <YAxis domain={[40, 320]} stroke="#64748b" fontSize={11} />
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#0f172a',
                    borderColor: '#334155',
                    borderRadius: '12px',
                    fontSize: '12px'
                  }}
                />
                <ReferenceArea y1={lowThresh} y2={highThresh} fill="#10b981" fillOpacity={0.07} />
                <Area
                  type="monotone"
                  dataKey="calibrated"
                  name="Calibrada (mg/dL)"
                  stroke="#06b6d4"
                  strokeWidth={2.5}
                  fill="url(#calGrad)"
                />
                <Area
                  type="monotone"
                  dataKey="raw"
                  name="Sensor Real (mg/dL)"
                  stroke="#94a3b8"
                  strokeWidth={1.5}
                  strokeDasharray="4 4"
                  fill="none"
                />
              </AreaChart>
            </ResponsiveContainer>
          ) : (
            <div className="flex h-full items-center justify-center text-sm text-slate-500">
              No hay datos de glucosa en las últimas {hoursWindow} horas.
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
