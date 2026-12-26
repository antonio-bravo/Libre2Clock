import React, { useMemo, useState } from 'react';
import {
  Area,
  Bar,
  CartesianGrid,
  ComposedChart,
  Legend,
  Line,
  ReferenceArea,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import {
  Activity,
  AlertTriangle,
  Calendar,
  CheckCircle2,
  ChevronRight,
  FileBarChart,
  Moon,
  Printer,
  ShieldAlert,
  Sun,
  Syringe,
  Utensils,
  X,
  XCircle
} from 'lucide-react';
import { CloudSettings, GlucoseMeasurement, InsulinDose, ReportLayout } from '../types';
import { calculateReportMetrics } from '../lib/reportCalculator';
import { formatDateTime } from '../lib/dateFormat';
import { getMeasurementEpochMs, getRawGlucoseValue } from '../lib/glucoseProcessor';
import { calculateDoseIOB, parseFlexibleTimestamp } from '../lib/insulinProcessor';
import { formatGlucose, formatGlucoseDelta, formatGlucoseNumber, unitLabel } from '../lib/unitConverter';
import { useI18n } from '../lib/i18n';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  settings?: CloudSettings;
}

const LAYOUT_OPTIONS: Array<{ id: ReportLayout; label: string }> = [
  { id: 'SNAPSHOT', label: 'Instantánea' },
  { id: 'DAILY_LOG', label: 'Registro Diario' },
  { id: 'FULL', label: 'Completo' },
  { id: 'AGP_COMPLETE', label: 'AGP Completo' }
];

const HOURLY_TICKS = Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, '0')}:00`);

function griBadgeColor(zone: string) {
  switch (zone) {
    case 'A':
      return 'bg-emerald-500/15 text-emerald-400 border-emerald-500/40';
    case 'B':
      return 'bg-cyan-500/15 text-cyan-400 border-cyan-500/40';
    case 'C':
      return 'bg-amber-500/15 text-amber-400 border-amber-500/40';
    case 'D':
      return 'bg-orange-500/15 text-orange-400 border-orange-500/40';
    default:
      return 'bg-rose-500/15 text-rose-400 border-rose-500/40';
  }
}

function formatInputDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export const AgpReportScreen: React.FC<Props> = ({ glucose, doses, settings }) => {
  const { t } = useI18n();
  const unit = settings?.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);
  const lowThresh = settings?.lowGlucoseThreshold ?? 70;
  const highThresh = settings?.highGlucoseThreshold ?? 180;
  const [layout, setLayout] = useState<ReportLayout>('AGP_COMPLETE');
  const [days, setDays] = useState<1 | 7 | 14 | 30 | 90>(14);
  const [useCustomRange, setUseCustomRange] = useState(false);
  const [startDate, setStartDate] = useState(() => formatInputDate(new Date(Date.now() - 14 * 86400000)));
  const [endDate, setEndDate] = useState(() => formatInputDate(new Date()));
  const [useCalibrated, setUseCalibrated] = useState(true);
  const [showInsulinOnAgp, setShowInsulinOnAgp] = useState(true);
  const [agpVisible, setAgpVisible] = useState({
    p50: true,
    p25_75: true,
    p5_95: true,
    target: true
  });
  const [selectedDetailDay, setSelectedDetailDay] = useState<string | null>(null);

  const customRange = useMemo(() => {
    if (!useCustomRange) return undefined;
    const s = new Date(`${startDate}T00:00:00`).getTime();
    const e = new Date(`${endDate}T23:59:59`).getTime();
    if (Number.isNaN(s) || Number.isNaN(e) || s > e) return undefined;
    return { startMs: s, endMs: e };
  }, [useCustomRange, startDate, endDate]);

  const calMetrics = useMemo(
    () => calculateReportMetrics(glucose, doses, days, true, customRange, lowThresh, highThresh),
    [glucose, doses, days, customRange, lowThresh, highThresh]
  );
  const rawMetrics = useMemo(
    () => calculateReportMetrics(glucose, doses, days, false, customRange, lowThresh, highThresh),
    [glucose, doses, days, customRange, lowThresh, highThresh]
  );

  // Multi-period CV% (7d, 14d, 30d, 90d) computed in a single lightweight pass instead of 8 full reports
  const cvMulti = useMemo(() => {
    const now = Date.now();
    const cutoffs = [7, 14, 30, 90].map((d) => now - d * 86400000);
    const sumsCal = [0, 0, 0, 0];
    const sqCal = [0, 0, 0, 0];
    const cntCal = [0, 0, 0, 0];
    const sumsRaw = [0, 0, 0, 0];
    const sqRaw = [0, 0, 0, 0];
    const cntRaw = [0, 0, 0, 0];

    for (const m of glucose) {
      const ms = getMeasurementEpochMs(m);
      if (ms <= 0 || ms > now) continue;
      const raw = getRawGlucoseValue(m);
      const cal = m.calibratedValue ?? raw;
      for (let i = 0; i < 4; i++) {
        if (ms < cutoffs[i]) continue;
        if (cal > 0) {
          sumsCal[i] += cal;
          sqCal[i] += cal * cal;
          cntCal[i]++;
        }
        if (raw > 0) {
          sumsRaw[i] += raw;
          sqRaw[i] += raw * raw;
          cntRaw[i]++;
        }
      }
    }

    const cvFrom = (sum: number, sq: number, n: number) => {
      if (n < 2) return 0;
      const mean = sum / n;
      if (mean <= 0) return 0;
      const variance = Math.max(0, sq / n - mean * mean);
      return (Math.sqrt(variance) / mean) * 100;
    };

    const labels = ['7 días', '14 días', '30 días', '90 días'];
    return labels.map((label, i) => ({
      label,
      cal: cvFrom(sumsCal[i], sqCal[i], cntCal[i]),
      raw: cvFrom(sumsRaw[i], sqRaw[i], cntRaw[i])
    }));
  }, [glucose]);

  const metrics = useCalibrated ? calMetrics : rawMetrics;

  const targets = [
    { label: `TIR (${lowThresh}–${highThresh}) ≥ 70%`, value: `${metrics.tir.toFixed(1)}%`, met: metrics.targetsStatus.isTirMet },
    {
      label: `TBR (< ${lowThresh}) ≤ 4%`,
      value: `${(metrics.tbrLow + metrics.tbrVLow).toFixed(1)}%`,
      met: metrics.targetsStatus.isTbrMet
    },
    { label: 'TBR Muy Bajo (< 54) ≤ 1%', value: `${metrics.tbrVLow.toFixed(1)}%`, met: metrics.targetsStatus.isTbrVLowMet },
    {
      label: `TAR (> ${highThresh}) ≤ 25%`,
      value: `${(metrics.tarHigh + metrics.tarVHigh).toFixed(1)}%`,
      met: metrics.targetsStatus.isTarMet
    },
    { label: 'TAR Muy Alto (> 250) ≤ 5%', value: `${metrics.tarVHigh.toFixed(1)}%`, met: metrics.targetsStatus.isTarVHighMet },
    { label: 'CV% ≤ 36%', value: `${metrics.cv.toFixed(1)}%`, met: metrics.targetsStatus.isCvMet }
  ];

  // Specific Day Detail Data for Modal Chart
  const dayDetailData = useMemo(() => {
    if (!selectedDetailDay) return null;
    const dayStartMs = new Date(`${selectedDetailDay}T00:00:00`).getTime();
    const dayEndMs = new Date(`${selectedDetailDay}T23:59:59`).getTime();

    // Hourly buckets (00:00 to 23:00)
    const buckets = Array.from({ length: 24 }, (_, hr) => ({
      label: `${String(hr).padStart(2, '0')}:00`,
      glucose: null as number | null,
      rapidU: 0,
      slowU: 0,
      iobU: 0,
      slowIobU: 0,
      carbsG: 0,
      isCorrectionOnly: false,
      notes: [] as string[]
    }));

    const dayGlucose = glucose.filter((g) => {
      const ms = getMeasurementEpochMs(g);
      return ms >= dayStartMs && ms <= dayEndMs;
    });

    const dayDoses = doses.filter((d) => {
      if (d.isDeleted) return false;
      const ms = parseFlexibleTimestamp(d.timestamp);
      return ms !== null && ms >= dayStartMs && ms <= dayEndMs;
    });

    // Average glucose per hour for this day
    for (let hr = 0; hr < 24; hr++) {
      const hrStart = dayStartMs + hr * 3600000;
      const hrEnd = hrStart + 3600000;
      const matchG = dayGlucose.filter((g) => {
        const ms = getMeasurementEpochMs(g);
        return ms >= hrStart && ms < hrEnd;
      });
      if (matchG.length > 0) {
        const avgVal =
          matchG.reduce((acc, g) => {
            const raw = getRawGlucoseValue(g);
            const cal = g.calibratedValue ?? raw;
            return acc + (useCalibrated ? cal : raw);
          }, 0) / matchG.length;
        buckets[hr].glucose = Math.round(avgVal);
      }
    }

    let dayRapidTotal = 0;
    let daySlowTotal = 0;
    let dayCarbsTotal = 0;
    let dayCorrectionCount = 0;

    for (const d of dayDoses) {
      const ms = parseFlexibleTimestamp(d.timestamp)!;
      const hr = new Date(ms).getHours();
      if (d.type === 'SLOW') {
        buckets[hr].slowU += d.units;
        daySlowTotal += d.units;
      } else {
        buckets[hr].rapidU += d.units;
        dayRapidTotal += d.units;
        if (d.carbs && d.carbs > 0) {
          buckets[hr].carbsG += d.carbs;
          dayCarbsTotal += d.carbs;
        } else {
          buckets[hr].isCorrectionOnly = true;
          dayCorrectionCount++;
        }
      }
    }

    // Active IOB curves (including carryover from previous 24h for basal and 4h for rapid)
    const lookbackStartMs = dayStartMs - 24 * 3600000;
    const activeWindowDoses = doses.filter((d) => {
      if (d.isDeleted) return false;
      const ms = parseFlexibleTimestamp(d.timestamp);
      return ms !== null && ms >= lookbackStartMs && ms <= dayEndMs;
    });

    for (let hr = 0; hr < 24; hr++) {
      let rapidHourSum = 0;
      let slowHourSum = 0;
      for (const min of [0, 15, 30, 45]) {
        const checkMs = dayStartMs + hr * 3600000 + min * 60000;
        for (const d of activeWindowDoses) {
          const dMs = parseFlexibleTimestamp(d.timestamp)!;
          if (checkMs < dMs) continue;
          const iob = calculateDoseIOB(d, checkMs);
          if (iob > 0.01) {
            if (d.type === 'SLOW') slowHourSum += iob;
            else rapidHourSum += iob;
          }
        }
      }
      buckets[hr].iobU = Math.round((rapidHourSum / 4) * 100) / 100;
      buckets[hr].slowIobU = Math.round((daySlowTotal / 24) * 100) / 100;
    }

    const validGluc = buckets.map((b) => b.glucose).filter((g): g is number => g !== null);
    const dayAvgG = validGluc.length > 0 ? Math.round(validGluc.reduce((a, b) => a + b, 0) / validGluc.length) : 0;
    const tirCount = validGluc.filter((g) => g >= lowThresh && g <= highThresh).length;
    const dayTirPct = validGluc.length > 0 ? Math.round((tirCount / validGluc.length) * 100) : 0;

    return {
      date: selectedDetailDay,
      buckets,
      dayAvgG,
      dayTirPct,
      dayRapidTotal,
      daySlowTotal,
      dayCarbsTotal,
      dayCorrectionCount,
      doses: dayDoses
    };
  }, [selectedDetailDay, glucose, doses, useCalibrated]);

  const showSummary = layout === 'SNAPSHOT' || layout === 'FULL' || layout === 'AGP_COMPLETE';
  const showEpisodesAndDetails = layout === 'FULL' || layout === 'AGP_COMPLETE';
  const showAgpChart = layout === 'AGP_COMPLETE';
  const showDailyLog = layout === 'DAILY_LOG' || layout === 'FULL' || layout === 'AGP_COMPLETE';

  return (
    <div className="space-y-6">
      {/* Clinical Print Header (only visible when printing / exporting PDF) */}
      <div className="print-only border-b-2 border-slate-300 pb-3 mb-4">
        <div className="flex items-baseline justify-between">
          <div>
            <h1 className="text-xl font-bold text-slate-900">
              Libre2Clock — Informe Clínico ({LAYOUT_OPTIONS.find((o) => o.id === layout)?.label})
            </h1>
            <p className="text-xs text-slate-600">
              Periodo:{' '}
              {useCustomRange
                ? `${startDate} a ${endDate}`
                : days === 1
                  ? 'Últimas 24 horas'
                  : `Últimos ${days} días`}{' '}
              • Datos: {useCalibrated ? 'Glucosa Calibrada' : 'Sensor Real'}
            </p>
          </div>
          <div className="text-right text-xs text-slate-600">
            Generado: {formatDateTime(Date.now())}
          </div>
        </div>
      </div>

      {/* Report Controls (Sticky Top Header) */}
      <div className="no-print sticky top-0 z-30 space-y-2.5 rounded-3xl border border-slate-800/90 bg-slate-900/90 p-3.5 backdrop-blur-md shadow-2xl transition-all">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <FileBarChart className="h-5 w-5 text-cyan-400" />
            <span className="font-semibold text-white">
              {t('Centro de Informes Clínicos', 'Clinical Reports Center')}
            </span>
          </div>

          {/* 4 Report Layout Selector */}
          <div className="flex flex-wrap gap-1 rounded-xl bg-slate-950 p-1">
            {[
              { id: 'SNAPSHOT' as ReportLayout, label: t('Instantánea', 'Snapshot') },
              { id: 'DAILY_LOG' as ReportLayout, label: t('Registro Diario', 'Daily Log') },
              { id: 'FULL' as ReportLayout, label: t('Completo', 'Full') },
              { id: 'AGP_COMPLETE' as ReportLayout, label: t('AGP Completo', 'Complete AGP') }
            ].map((opt) => (
              <button
                key={opt.id}
                onClick={() => setLayout(opt.id)}
                className={`rounded-lg px-3 py-1 text-xs font-semibold transition ${
                  layout === opt.id
                    ? 'bg-cyan-500 text-slate-950'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-800/80 pt-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="flex gap-1 rounded-xl bg-slate-950 p-1">
              {([1, 7, 14, 30, 90] as const).map((d) => (
                <button
                  key={d}
                  onClick={() => {
                    const now = new Date();
                    const start = new Date(now.getTime() - d * 86400000);
                    setUseCustomRange(false);
                    setDays(d);
                    setStartDate(formatInputDate(start));
                    setEndDate(formatInputDate(now));
                  }}
                  className={`rounded-lg px-2.5 py-1 text-xs font-medium ${
                    !useCustomRange && days === d
                      ? 'bg-slate-800 text-cyan-300'
                      : 'text-slate-400 hover:text-white'
                  }`}
                >
                  {d === 1 ? '24h' : `${d}d`}
                </button>
              ))}
            </div>

            <div className="flex items-center gap-1.5 rounded-xl border border-slate-800 bg-slate-950 px-2.5 py-1 text-xs">
              <Calendar className="h-3.5 w-3.5 text-slate-400" />
              <input
                type="date"
                value={startDate}
                onChange={(e) => {
                  setStartDate(e.target.value);
                  setUseCustomRange(true);
                }}
                className="bg-transparent text-slate-200 focus:outline-none"
              />
              <span className="text-slate-500">→</span>
              <input
                type="date"
                value={endDate}
                onChange={(e) => {
                  setEndDate(e.target.value);
                  setUseCustomRange(true);
                }}
                className="bg-transparent text-slate-200 focus:outline-none"
              />
            </div>
          </div>

          <div className="flex items-center gap-3">
            {/* Visual Segmented Toggle: Glucosa Calibrada (Offset) vs Sensor Real */}
            <div className="flex items-center gap-1 rounded-xl bg-slate-950 p-1 border border-slate-800">
              <button
                type="button"
                onClick={() => setUseCalibrated(true)}
                className={`flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                  useCalibrated
                    ? 'bg-cyan-500 text-slate-950 shadow-md shadow-cyan-500/20'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                <CheckCircle2 className={`h-3.5 w-3.5 ${useCalibrated ? 'text-slate-950' : 'text-slate-500'}`} />
                <span>{t('Glucosa Calibrada', 'Calibrated Glucose')}</span>
              </button>

              <button
                type="button"
                onClick={() => setUseCalibrated(false)}
                className={`flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                  !useCalibrated
                    ? 'bg-amber-500 text-slate-950 shadow-md shadow-amber-500/20'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                <Activity className={`h-3.5 w-3.5 ${!useCalibrated ? 'text-slate-950' : 'text-slate-500'}`} />
                <span>{t('Sensor Real', 'Raw Sensor')}</span>
              </button>
            </div>

            <button
              onClick={() => window.print()}
              className="flex items-center gap-1.5 rounded-xl bg-slate-800 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-700"
            >
              <Printer className="h-3.5 w-3.5" />
              {t('Imprimir / PDF', 'Print / PDF')}
            </button>
          </div>
        </div>
      </div>

      {/* BLOQUE 1: CABECERA CLÍNICA Y MÉTRICAS */}
      {showSummary && (
        <div className="space-y-6">
          {/* Summary KPIs */}
          <div className="grid grid-cols-2 gap-4 md:grid-cols-6">
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs font-medium text-slate-400">{t('Glucosa Media', 'Mean Glucose')}</div>
              <div className="mt-1 flex items-baseline gap-1">
                <span className="text-3xl font-extrabold text-white">{formatGlucose(metrics.avgGlucose, unit)}</span>
                <span className="text-xs font-semibold text-slate-400">{uLabel}</span>
              </div>
              <div className="mt-1 text-[11px] text-slate-500">
                {t('DE', 'SD')}: {formatGlucoseNumber(metrics.stdDev, unit, 2, 1)} {uLabel}
              </div>
            </div>

            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs font-medium text-slate-400">GMI (HbA1c est.)</div>
              <div className="mt-1 flex items-baseline gap-1">
                <span className="text-3xl font-extrabold text-cyan-400">{metrics.gmi.toFixed(1)}</span>
                <span className="text-xs font-semibold text-cyan-400/80">%</span>
              </div>
              <div className="mt-1 text-[11px] text-slate-500">{Math.round(metrics.gmiMmolMol)} mmol/mol</div>
            </div>

            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs font-medium text-slate-400">Variabilidad (CV%)</div>
              <div className="mt-1 flex items-baseline gap-1">
                <span className={`text-3xl font-extrabold ${metrics.cv <= 36 ? 'text-emerald-400' : 'text-amber-400'}`}>
                  {metrics.cv.toFixed(1)}
                </span>
                <span className={`text-xs font-semibold ${metrics.cv <= 36 ? 'text-emerald-400/80' : 'text-amber-400/80'}`}>%</span>
              </div>
              <div className="mt-1 text-[11px] text-slate-500">Objetivo ≤ 36%</div>
            </div>

            <div className={`print-card rounded-2xl border p-4 ${griBadgeColor(metrics.griZone)}`}>
              <div className="text-xs font-medium opacity-80">Índice GRI</div>
              <div className="mt-1 flex items-baseline gap-1.5">
                <span className="text-3xl font-extrabold">{metrics.gri.toFixed(0)}</span>
                <span className="text-[10px] font-bold uppercase tracking-wider rounded-md bg-black/20 px-1.5 py-0.5">Zona {metrics.griZone}</span>
              </div>
              <div className="mt-1 text-[11px] opacity-75">Riesgo glucémico</div>
            </div>

            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs font-medium text-slate-400">Sensor Activo</div>
              <div className="mt-1 flex items-baseline gap-1">
                <span className="text-3xl font-extrabold text-emerald-400">{metrics.activeSensorPercent.toFixed(0)}</span>
                <span className="text-xs font-semibold text-emerald-400/80">%</span>
              </div>
              <div className="mt-1 text-[11px] text-slate-500">{metrics.readingsCount} lecturas</div>
            </div>

            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs font-medium text-slate-400">Pauta Insulina Prom.</div>
              <div className="mt-1 flex items-baseline gap-1">
                <span className="text-3xl font-extrabold text-violet-400">{metrics.avgTdi.toFixed(1)}</span>
                <span className="text-xs font-semibold text-violet-400/80">U/día</span>
              </div>
              <div className="mt-1.5 flex flex-col gap-0.5 text-[11px] font-medium">
                <div className="flex items-center justify-between gap-2 whitespace-nowrap text-cyan-300">
                  <span>Rápida</span>
                  <span className="font-semibold">
                    {(metrics.avgTdi * (metrics.bolusPercentage / 100)).toFixed(1)} U ({metrics.bolusPercentage.toFixed(0)}%)
                  </span>
                </div>
                <div className="flex items-center justify-between gap-2 whitespace-nowrap text-violet-300">
                  <span>Lenta</span>
                  <span className="font-semibold">
                    {(metrics.avgTdi * (metrics.basalPercentage / 100)).toFixed(1)} U ({metrics.basalPercentage.toFixed(0)}%)
                  </span>
                </div>
              </div>
            </div>
          </div>

          {/* Comparativa Calibrada vs Sensor Real */}
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <div className="flex items-center justify-between mb-3">
              <h3 className="text-sm font-semibold text-white">Comparativa Calibrada vs Sensor Real</h3>
              <span className="text-xs font-medium text-slate-400">Diferencial de algoritmo de calibración</span>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-800 text-slate-400">
                    <th className="py-2.5">Métrica</th>
                    <th className="py-2.5 text-cyan-400 font-semibold">Glucosa Calibrada (Offset)</th>
                    <th className="py-2.5 text-slate-300 font-semibold">Sensor Real (Sin calibrar)</th>
                    <th className="py-2.5 text-slate-400">Diferencia</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70 text-slate-200">
                  <tr>
                    <td className="py-2.5 font-medium text-slate-300">{t('Glucosa Media', 'Mean Glucose')}</td>
                    <td className="py-2.5 font-bold text-cyan-300 text-sm">
                      {formatGlucose(calMetrics.avgGlucose, unit)} {uLabel}
                    </td>
                    <td className="py-2.5 font-bold text-slate-300 text-sm">
                      {formatGlucose(rawMetrics.avgGlucose, unit)} {uLabel}
                    </td>
                    <td className="py-2.5 text-xs font-mono text-slate-400">
                      {formatGlucoseDelta(calMetrics.avgGlucose - rawMetrics.avgGlucose, unit, 1, 0)} {uLabel}
                    </td>
                  </tr>
                  <tr>
                    <td className="py-2.5 font-medium text-slate-300">GMI (HbA1c estimada)</td>
                    <td className="py-2.5 font-bold text-cyan-300">{calMetrics.gmi.toFixed(1)}% ({Math.round(calMetrics.gmiMmolMol)} mmol/mol)</td>
                    <td className="py-2.5 text-slate-300">{rawMetrics.gmi.toFixed(1)}% ({Math.round(rawMetrics.gmiMmolMol)} mmol/mol)</td>
                    <td className="py-2.5 text-xs font-mono text-slate-400">
                      {(calMetrics.gmi - rawMetrics.gmi) > 0
                        ? `+${(calMetrics.gmi - rawMetrics.gmi).toFixed(1)}`
                        : (calMetrics.gmi - rawMetrics.gmi).toFixed(1)}%
                    </td>
                  </tr>
                  <tr>
                    <td className="py-2.5 font-medium text-slate-300">Índice GRI</td>
                    <td className="py-2.5 font-bold text-cyan-300">{calMetrics.gri.toFixed(0)} (Zona {calMetrics.griZone})</td>
                    <td className="py-2.5 text-slate-300">{rawMetrics.gri.toFixed(0)} (Zona {rawMetrics.griZone})</td>
                    <td className="py-2.5 text-xs font-mono text-slate-400">
                      {(calMetrics.gri - rawMetrics.gri) > 0
                        ? `+${(calMetrics.gri - rawMetrics.gri).toFixed(0)}`
                        : (calMetrics.gri - rawMetrics.gri).toFixed(0)} pts
                    </td>
                  </tr>
                  <tr>
                    <td className="py-2.5 font-medium text-slate-300">
                      {t('Tiempo en Rango', 'Time in Range')} (TIR {formatGlucose(lowThresh, unit)}–{formatGlucose(highThresh, unit)})
                    </td>
                    <td className="py-2.5 font-bold text-emerald-400">{calMetrics.tir.toFixed(1)}% ({calMetrics.tirHours.toFixed(1)} h/día)</td>
                    <td className="py-2.5 text-emerald-300/80">{rawMetrics.tir.toFixed(1)}% ({rawMetrics.tirHours.toFixed(1)} h/día)</td>
                    <td className="py-2.5 text-xs font-mono text-slate-400">
                      {(calMetrics.tir - rawMetrics.tir) > 0
                        ? `+${(calMetrics.tir - rawMetrics.tir).toFixed(1)}`
                        : (calMetrics.tir - rawMetrics.tir).toFixed(1)}%
                    </td>
                  </tr>
                  <tr>
                    <td className="py-2.5 font-medium text-slate-300">
                      {t('Tiempo en Hipoglucemia', 'Time Below Range')} (TBR &lt;{formatGlucose(lowThresh, unit)})
                    </td>
                    <td className="py-2.5 font-bold text-rose-400">{(calMetrics.tbrLow + calMetrics.tbrVLow).toFixed(1)}% ({(calMetrics.tbrLowHours + calMetrics.tbrVLowHours).toFixed(1)} h/día)</td>
                    <td className="py-2.5 text-rose-300/80">{(rawMetrics.tbrLow + rawMetrics.tbrVLow).toFixed(1)}% ({(rawMetrics.tbrLowHours + rawMetrics.tbrVLowHours).toFixed(1)} h/día)</td>
                    <td className="py-2.5 text-xs font-mono text-slate-400">
                      {((calMetrics.tbrLow + calMetrics.tbrVLow) - (rawMetrics.tbrLow + rawMetrics.tbrVLow)) > 0
                        ? `+${((calMetrics.tbrLow + calMetrics.tbrVLow) - (rawMetrics.tbrLow + rawMetrics.tbrVLow)).toFixed(1)}`
                        : ((calMetrics.tbrLow + calMetrics.tbrVLow) - (rawMetrics.tbrLow + rawMetrics.tbrVLow)).toFixed(1)}%
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>

          {/* Tiempo en Rangos (Porcentaje y Horas/Día) */}
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <h3 className="mb-3 text-sm font-semibold text-white">Tiempo en Rangos (Porcentaje y Horas/Día)</h3>
            <div className="flex h-7 w-full overflow-hidden rounded-xl bg-slate-950">
              {metrics.tbrVLow > 0 && (
                <div style={{ width: `${metrics.tbrVLow}%` }} className="bg-rose-700" title={`<54: ${metrics.tbrVLow.toFixed(1)}%`} />
              )}
              {metrics.tbrLow > 0 && (
                <div style={{ width: `${metrics.tbrLow}%` }} className="bg-rose-500" title={`54-${lowThresh - 1}: ${metrics.tbrLow.toFixed(1)}%`} />
              )}
              {metrics.tir > 0 && (
                <div style={{ width: `${metrics.tir}%` }} className="bg-emerald-500" title={`${lowThresh}-${highThresh}: ${metrics.tir.toFixed(1)}%`} />
              )}
              {metrics.tarHigh > 0 && (
                <div style={{ width: `${metrics.tarHigh}%` }} className="bg-amber-500" title={`${highThresh + 1}-250: ${metrics.tarHigh.toFixed(1)}%`} />
              )}
              {metrics.tarVHigh > 0 && (
                <div style={{ width: `${metrics.tarVHigh}%` }} className="bg-orange-600" title={`>250: ${metrics.tarVHigh.toFixed(1)}%`} />
              )}
            </div>

            <div className="mt-3 grid grid-cols-2 gap-3 text-xs text-slate-300 sm:grid-cols-5">
              <div className="rounded-2xl border border-slate-800 bg-slate-950/80 p-3.5">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-rose-400">
                  <span className="h-2.5 w-2.5 rounded-full bg-rose-700" /> &lt;{formatGlucose(54, unit)} {uLabel}
                </div>
                <div className="mt-2 flex items-baseline gap-1">
                  <span className="text-3xl font-black text-white">{metrics.tbrVLow.toFixed(1)}</span>
                  <span className="text-sm font-bold text-rose-400">%</span>
                </div>
                <div className="mt-1 text-sm font-bold text-rose-300">
                  {metrics.tbrVLowHours.toFixed(1)} <span className="text-xs font-normal text-slate-400">{t('h/día', 'h/day')}</span>
                </div>
              </div>

              <div className="rounded-2xl border border-slate-800 bg-slate-950/80 p-3.5">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-rose-300">
                  <span className="h-2.5 w-2.5 rounded-full bg-rose-500" /> {formatGlucose(54, unit)}–{formatGlucose(lowThresh - 1, unit)} {uLabel}
                </div>
                <div className="mt-2 flex items-baseline gap-1">
                  <span className="text-3xl font-black text-white">{metrics.tbrLow.toFixed(1)}</span>
                  <span className="text-sm font-bold text-rose-300">%</span>
                </div>
                <div className="mt-1 text-sm font-bold text-rose-300/90">
                  {metrics.tbrLowHours.toFixed(1)} <span className="text-xs font-normal text-slate-400">{t('h/día', 'h/day')}</span>
                </div>
              </div>

              <div className="rounded-2xl border border-emerald-500/30 bg-slate-950/80 p-3.5 shadow-lg shadow-emerald-950/20">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-emerald-400">
                  <span className="h-2.5 w-2.5 rounded-full bg-emerald-500" /> {formatGlucose(lowThresh, unit)}–{formatGlucose(highThresh, unit)} {uLabel}
                </div>
                <div className="mt-2 flex items-baseline gap-1">
                  <span className="text-3xl font-black text-emerald-400">{metrics.tir.toFixed(1)}</span>
                  <span className="text-sm font-bold text-emerald-400">%</span>
                </div>
                <div className="mt-1 text-sm font-bold text-emerald-400">
                  {metrics.tirHours.toFixed(1)} <span className="text-xs font-normal text-slate-400">{t('h/día', 'h/day')}</span>
                </div>
              </div>

              <div className="rounded-2xl border border-slate-800 bg-slate-950/80 p-3.5">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-amber-400">
                  <span className="h-2.5 w-2.5 rounded-full bg-amber-500" /> {formatGlucose(highThresh + 1, unit)}–{formatGlucose(250, unit)} {uLabel}
                </div>
                <div className="mt-2 flex items-baseline gap-1">
                  <span className="text-3xl font-black text-white">{metrics.tarHigh.toFixed(1)}</span>
                  <span className="text-sm font-bold text-amber-400">%</span>
                </div>
                <div className="mt-1 text-sm font-bold text-amber-300">
                  {metrics.tarHighHours.toFixed(1)} <span className="text-xs font-normal text-slate-400">{t('h/día', 'h/day')}</span>
                </div>
              </div>

              <div className="rounded-2xl border border-slate-800 bg-slate-950/80 p-3.5">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-orange-400">
                  <span className="h-2.5 w-2.5 rounded-full bg-orange-600" /> &gt;{formatGlucose(250, unit)} {uLabel}
                </div>
                <div className="mt-2 flex items-baseline gap-1">
                  <span className="text-3xl font-black text-white">{metrics.tarVHigh.toFixed(1)}</span>
                  <span className="text-sm font-bold text-orange-400">%</span>
                </div>
                <div className="mt-1 text-sm font-bold text-orange-300">
                  {metrics.tarVHighHours.toFixed(1)} <span className="text-xs font-normal text-slate-400">{t('h/día', 'h/day')}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* BLOQUE 2: PATRÓN CIRCADIANO Y TRATAMIENTO */}
      {/* 4. Perfil Ambulatorio de Glucosa (AGP 24h) */}
      {showAgpChart && (
        <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-white">
              Perfil Ambulatorio de Glucosa (AGP 24h — Percentiles P5, P25, Mediana, P75, P95)
            </h3>
            <label className="no-print flex cursor-pointer items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={showInsulinOnAgp}
                onChange={(e) => setShowInsulinOnAgp(e.target.checked)}
                className="rounded accent-violet-500"
              />
              Mostrar curva de insulina activa (IOB)
            </label>
          </div>
          <div className="h-80 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <ComposedChart data={metrics.agpCurve15m} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                <XAxis dataKey="label" stroke="#64748b" fontSize={11} ticks={HOURLY_TICKS} />
                <YAxis
                  yAxisId="gluc"
                  domain={[40, 320]}
                  stroke="#64748b"
                  fontSize={11}
                  tickFormatter={(v) => formatGlucose(v, unit)}
                />
                {showInsulinOnAgp && (
                  <YAxis yAxisId="iob" orientation="right" stroke="#a855f7" fontSize={11} />
                )}
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#0f172a',
                    borderColor: '#334155',
                    borderRadius: '12px',
                    fontSize: '12px'
                  }}
                  formatter={(value: unknown, name: unknown, item: { dataKey?: unknown }) => {
                    if (typeof value === 'number' && item?.dataKey !== 'avgRapidIob') {
                      return [`${formatGlucose(value, unit)} ${uLabel}`, String(name ?? '')];
                    }
                    return [typeof value === 'number' ? `${value.toFixed(2)} U` : String(value ?? ''), String(name ?? '')];
                  }}
                />
                {agpVisible.target && (
                  <ReferenceArea yAxisId="gluc" y1={lowThresh} y2={highThresh} fill="#10b981" fillOpacity={0.08} />
                )}
                {agpVisible.p5_95 && (
                  <Area yAxisId="gluc" type="monotone" dataKey="p95" name="P95" stroke="none" fill="#0ea5e9" fillOpacity={0.12} connectNulls={false} />
                )}
                {agpVisible.p25_75 && (
                  <Area yAxisId="gluc" type="monotone" dataKey="p75" name="P75" stroke="#38bdf8" strokeWidth={1} fill="#0ea5e9" fillOpacity={0.22} connectNulls={false} />
                )}
                {agpVisible.p50 && (
                  <Line yAxisId="gluc" type="monotone" dataKey="p50" name="Mediana (P50)" stroke="#22d3ee" strokeWidth={3} dot={false} connectNulls={false} />
                )}
                {agpVisible.p25_75 && (
                  <Line yAxisId="gluc" type="monotone" dataKey="p25" name="P25" stroke="#38bdf8" strokeWidth={1} strokeDasharray="3 3" dot={false} connectNulls={false} />
                )}
                {agpVisible.p5_95 && (
                  <Line yAxisId="gluc" type="monotone" dataKey="p5" name="P5" stroke="#64748b" strokeWidth={1} strokeDasharray="2 2" dot={false} connectNulls={false} />
                )}
                {showInsulinOnAgp && (
                  <Area
                    yAxisId="iob"
                    type="monotone"
                    dataKey="avgRapidIob"
                    name="IOB Rápida (4 tramos, U)"
                    stroke="#a855f7"
                    strokeWidth={2}
                    fill="#a855f7"
                    fillOpacity={0.15}
                  />
                )}
              </ComposedChart>
            </ResponsiveContainer>
          </div>
          <div className="mt-3 flex flex-wrap items-center justify-center gap-2 border-t border-slate-800/80 pt-3 text-[11px]">
            <button
              type="button"
              onClick={() => setAgpVisible((v) => ({ ...v, p50: !v.p50 }))}
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 transition ${
                agpVisible.p50
                  ? 'border-slate-700 bg-slate-800/70 text-slate-200'
                  : 'border-slate-800/70 bg-transparent text-slate-500 opacity-50 line-through'
              }`}
            >
              <span className="inline-block h-0.5 w-4 rounded bg-cyan-400" />
              Mediana (P50)
            </button>
            <button
              type="button"
              onClick={() => setAgpVisible((v) => ({ ...v, p25_75: !v.p25_75 }))}
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 transition ${
                agpVisible.p25_75
                  ? 'border-slate-700 bg-slate-800/70 text-slate-200'
                  : 'border-slate-800/70 bg-transparent text-slate-500 opacity-50 line-through'
              }`}
            >
              <span className="inline-block h-2.5 w-3 rounded-sm border border-sky-400/70 bg-sky-400/30" />
              Rango P25–P75
            </button>
            <button
              type="button"
              onClick={() => setAgpVisible((v) => ({ ...v, p5_95: !v.p5_95 }))}
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 transition ${
                agpVisible.p5_95
                  ? 'border-slate-700 bg-slate-800/70 text-slate-200'
                  : 'border-slate-800/70 bg-transparent text-slate-500 opacity-50 line-through'
              }`}
            >
              <span className="inline-block h-2.5 w-3 rounded-sm border border-slate-500/60 bg-sky-500/20" />
              Rango P5–P95
            </button>
            <button
              type="button"
              onClick={() => setAgpVisible((v) => ({ ...v, target: !v.target }))}
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 transition ${
                agpVisible.target
                  ? 'border-slate-700 bg-slate-800/70 text-slate-200'
                  : 'border-slate-800/70 bg-transparent text-slate-500 opacity-50 line-through'
              }`}
            >
              <span className="inline-block h-2.5 w-3 rounded-sm border border-emerald-500/40 bg-emerald-500/20" />
              {t('Objetivo', 'Target')} ({formatGlucose(lowThresh, unit)}–{formatGlucose(highThresh, unit)} {uLabel})
            </button>
            <button
              type="button"
              onClick={() => setShowInsulinOnAgp((v) => !v)}
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 transition ${
                showInsulinOnAgp
                  ? 'border-slate-700 bg-slate-800/70 text-slate-200'
                  : 'border-slate-800/70 bg-transparent text-slate-500 opacity-50 line-through'
              }`}
            >
              <span className="inline-block h-0.5 w-4 rounded bg-purple-500" />
              IOB Rápida (4 tramos, U)
            </button>
          </div>
        </div>
      )}

      {/* 5. Análisis Día vs Noche y Perfil Horario Clínico */}
      {showEpisodesAndDetails && (
        <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <h3 className="mb-4 text-sm font-semibold text-white">Análisis Día vs Noche y Perfil Horario Clínico</h3>
          <div className="grid grid-cols-2 gap-3 mb-5">
            <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
              <div className="flex items-center gap-2 text-xs font-semibold text-amber-400">
                <Sun className="h-4 w-4" /> Día (06:00–00:00)
              </div>
              <div className="mt-2 flex items-baseline gap-1">
                <span className="text-3xl font-black text-white">{formatGlucose(metrics.dayAvg, unit)}</span>
                <span className="text-sm font-semibold text-slate-400">{uLabel}</span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-3 text-xs text-slate-300">
                <div>TIR: <b className="text-emerald-400 text-sm">{metrics.dayTir.toFixed(1)}%</b></div>
                <div className="h-3 w-px bg-slate-800" />
                <div>TBR: <b className="text-rose-400 text-sm">{metrics.dayTbr.toFixed(1)}%</b></div>
                <div className="h-3 w-px bg-slate-800" />
                <div>TAR: <b className="text-amber-400 text-sm">{metrics.dayTar.toFixed(1)}%</b></div>
              </div>
            </div>

            <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
              <div className="flex items-center gap-2 text-xs font-semibold text-indigo-400">
                <Moon className="h-4 w-4" /> Noche (00:00–06:00)
              </div>
              <div className="mt-2 flex items-baseline gap-1">
                <span className="text-3xl font-black text-white">{formatGlucose(metrics.nightAvg, unit)}</span>
                <span className="text-sm font-semibold text-slate-400">{uLabel}</span>
              </div>
              <div className="mt-2 flex flex-wrap items-center gap-3 text-xs text-slate-300">
                <div>TIR: <b className="text-emerald-400 text-sm">{metrics.nightTir.toFixed(1)}%</b></div>
                <div className="h-3 w-px bg-slate-800" />
                <div>TBR: <b className="text-rose-400 text-sm">{metrics.nightTbr.toFixed(1)}%</b></div>
                <div className="h-3 w-px bg-slate-800" />
                <div>TAR: <b className="text-amber-400 text-sm">{metrics.nightTar.toFixed(1)}%</b></div>
              </div>
            </div>
          </div>

          {/* Clinical 24h Glucose + Rapid Insulin + IOB Chart */}
          <div className="border-t border-slate-800/80 pt-4">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div>
                <div className="text-xs font-semibold text-white">
                  Perfil Horario Clínico: Glucosa (P25–P75 &amp; Media) vs Insulina Rápida e IOB
                </div>
                <div className="text-[11px] text-slate-400">
                  {t(
                    `Banda verde: objetivo ${formatGlucose(lowThresh, unit)}–${formatGlucose(highThresh, unit)} ${uLabel} • Barras: bolo rápido • Línea violeta: insulina activa (IOB)`,
                    `Green band: target ${formatGlucose(lowThresh, unit)}–${formatGlucose(highThresh, unit)} ${uLabel} • Bars: rapid bolus • Purple line: active insulin (IOB)`
                  )}
                </div>
              </div>
            </div>
            <div className="h-72 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <ComposedChart data={metrics.agpCurve15m} margin={{ top: 8, right: 8, left: -15, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                  <XAxis dataKey="label" stroke="#64748b" fontSize={10} ticks={HOURLY_TICKS} minTickGap={15} />
                  <YAxis
                    yAxisId="gluc"
                    domain={[40, 260]}
                    stroke="#f59e0b"
                    fontSize={10}
                    tickFormatter={(v) => formatGlucose(v, unit)}
                  />
                  <YAxis yAxisId="ins" orientation="right" stroke="#06b6d4" fontSize={10} />
                  <Tooltip
                    content={({ active, payload, label }) => {
                      if (!active || !payload || payload.length === 0) return null;
                      const row = payload[0]?.payload as (typeof metrics.agpCurve15m)[number] | undefined;
                      if (!row) return null;
                      const is1Day = days === 1 || (useCustomRange && customRange && (customRange.endMs - customRange.startMs) <= 86400000);
                      const totalDaysCount = metrics.dailyRows.length || days;
                      return (
                        <div className="rounded-xl border border-slate-700 bg-slate-950/95 p-3 text-[11px] shadow-xl">
                          <div className="mb-1.5 font-bold text-white">
                            {label} h {is1Day ? '(24h)' : `(${t(`Promedio de ${totalDaysCount} días`, `${totalDaysCount}-day avg`)})`}
                          </div>
                          <div className="space-y-1">
                            <div className="text-amber-300">
                              {t('Glucosa', 'Glucose')} {is1Day ? '' : t('media', 'avg')}:{' '}
                              <b>{row.avgGlucose ? `${formatGlucose(row.avgGlucose, unit)} ${uLabel}` : '--'}</b>
                            </div>
                            {!is1Day && row.p25 !== null && row.p25 > 0 && (
                              <div className="text-slate-400">
                                {t('Rango P25–P75', 'P25–P75 Range')}: {formatGlucose(row.p25, unit)}–{formatGlucose(row.p75 ?? 0, unit)} {uLabel}
                              </div>
                            )}
                            {row.avgRapidU > 0 && (
                              <div className="text-cyan-300">
                                {is1Day ? (
                                  <>Rápida inyectada: <b>{row.avgRapidU.toFixed(1)} U</b></>
                                ) : (
                                  <>
                                    Rápida prom. diaria: <b>{row.avgRapidU.toFixed(1)} U/día</b>
                                    {row.totalRapidU > 0 && (
                                      <span className="ml-1 text-slate-400 font-normal">
                                        (Total a esta hora: {row.totalRapidU.toFixed(1)} U en {totalDaysCount} días)
                                      </span>
                                    )}
                                  </>
                                )}
                              </div>
                            )}
                            {row.avgRapidIob > 0.01 && (
                              <div className="text-violet-300">
                                Insulina activa (IOB): <b>{row.avgRapidIob.toFixed(1)} U</b>
                              </div>
                            )}
                            {row.avgCarbsG > 0 && (
                              <div className="text-emerald-300">
                                HC {is1Day ? '' : 'promedio'}: <b>{row.avgCarbsG.toFixed(1)} g</b>
                              </div>
                            )}
                          </div>
                        </div>
                      );
                    }}
                  />
                  <Legend wrapperStyle={{ fontSize: '11px' }} />
                  <ReferenceArea yAxisId="gluc" y1={lowThresh} y2={highThresh} fill="#10b981" fillOpacity={0.08} />
                  <ReferenceLine yAxisId="gluc" y={lowThresh} stroke="#f43f5e" strokeDasharray="4 4" strokeWidth={1} />
                  <ReferenceLine yAxisId="gluc" y={highThresh} stroke="#f59e0b" strokeDasharray="4 4" strokeWidth={1} />
                  <Area
                    yAxisId="gluc"
                    type="monotone"
                    dataKey="p75"
                    name="P75"
                    stroke="none"
                    fill="#f59e0b"
                    fillOpacity={0.1}
                    connectNulls={false}
                  />
                  <Bar
                    yAxisId="ins"
                    dataKey="avgRapidU"
                    name="Rápida prom. (U)"
                    fill="#06b6d4"
                    fillOpacity={0.85}
                    maxBarSize={12}
                    radius={[3, 3, 0, 0]}
                  />
                  <Line
                    yAxisId="ins"
                    type="monotone"
                    dataKey="avgRapidIob"
                    name="IOB activa (U)"
                    stroke="#a855f7"
                    strokeWidth={2}
                    strokeDasharray="4 3"
                    dot={false}
                  />
                  <Line
                    yAxisId="gluc"
                    type="monotone"
                    dataKey="avgGlucose"
                    name={`${t('Glucosa media', 'Mean glucose')} (${uLabel})`}
                    stroke="#f59e0b"
                    strokeWidth={2.5}
                    dot={{ r: 2, fill: '#f59e0b' }}
                    connectNulls={false}
                  />
                </ComposedChart>
              </ResponsiveContainer>
            </div>

            {/* 4 Clinical 6-Hour Blocks Summary */}
            <div className="mt-4 grid grid-cols-2 gap-2.5 sm:grid-cols-4">
              {[
                { title: 'Madrugada (00–06h)', hStart: 0, hEnd: 5 },
                { title: 'Mañana (06–12h)', hStart: 6, hEnd: 11 },
                { title: 'Tarde (12–18h)', hStart: 12, hEnd: 17 },
                { title: 'Noche (18–00h)', hStart: 18, hEnd: 23 }
              ].map((block) => {
                const slice = metrics.agpBuckets.filter(
                  (b) => b.hour >= block.hStart && b.hour <= block.hEnd
                );
                const validG = slice.filter((b) => b.avgGlucose !== null);
                const avgG =
                  validG.length > 0
                    ? Math.round(
                        validG.reduce((a, b) => a + (b.avgGlucose ?? 0), 0) / validG.length
                      )
                    : 0;
                const sumRapid = slice.reduce((a, b) => a + b.avgRapidU, 0);
                const sumCarbs = slice.reduce((a, b) => a + b.avgCarbsG, 0);
                return (
                  <div
                    key={block.title}
                    className="rounded-xl border border-slate-800 bg-slate-950/60 p-2.5 text-[11px]"
                  >
                    <div className="font-semibold text-slate-300">{block.title}</div>
                    <div className="mt-1 flex items-baseline justify-between">
                      <span className="text-sm font-bold text-amber-300">
                        {avgG > 0 ? `${formatGlucose(avgG, unit)} ${uLabel}` : '--'}
                      </span>
                      <span className="font-semibold text-cyan-300">
                        {sumRapid.toFixed(1)} U
                      </span>
                    </div>
                    {sumCarbs > 0 && (
                      <div className="mt-0.5 text-[10px] text-emerald-400">
                        HC: {sumCarbs.toFixed(0)} g
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}



      {/* BLOQUE 3: DETALLE TÁCTICO Y REGISTRO */}
      {/* 6. Episodios Glucémicos + Multi-Period CV% */}
      {showEpisodesAndDetails && (
        <div className="grid gap-6 lg:grid-cols-2">
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <div className="mb-4 flex items-center gap-2">
              <ShieldAlert className="h-4 w-4 text-rose-400" />
              <h3 className="text-sm font-semibold text-white">Episodios Glucémicos (≥15 min)</h3>
            </div>
            <div className="grid grid-cols-2 gap-3 text-xs">
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-rose-400 font-semibold">Hipos Nivel 1 (&lt;{lowThresh})</div>
                <div className="mt-1 flex items-baseline gap-1">
                  <span className="text-3xl font-extrabold text-white">{metrics.episodes.hypoLevel1Count}</span>
                  <span className="text-xs text-slate-400 font-medium">episodios</span>
                </div>
                <div className="mt-1 text-xs text-slate-400">
                  Duración media: <b className="text-white">{Math.round(metrics.episodes.hypoLevel1AvgMinutes)} min</b>
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-rose-500 font-semibold">Hipos Nivel 2 (&lt;54)</div>
                <div className="mt-1 flex items-baseline gap-1">
                  <span className="text-3xl font-extrabold text-white">{metrics.episodes.hypoLevel2Count}</span>
                  <span className="text-xs text-slate-400 font-medium">episodios</span>
                </div>
                <div className="mt-1 text-xs text-slate-400">
                  Duración media: <b className="text-white">{Math.round(metrics.episodes.hypoLevel2AvgMinutes)} min</b>
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-amber-400 font-semibold">Hiperglucemias (&gt;{highThresh})</div>
                <div className="mt-1 flex items-baseline gap-1">
                  <span className="text-3xl font-extrabold text-white">{metrics.episodes.hyperCount}</span>
                  <span className="text-xs text-slate-400 font-medium">episodios</span>
                </div>
                <div className="mt-1 text-xs text-slate-400">
                  Duración media: <b className="text-white">{Math.round(metrics.episodes.hyperAvgMinutes)} min</b>
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-orange-400 font-semibold">Hiper Severa (&gt;250)</div>
                <div className="mt-1 flex items-baseline gap-1">
                  <span className="text-3xl font-extrabold text-white">{metrics.episodes.hyperSevereCount}</span>
                  <span className="text-xs text-slate-400 font-medium">episodios</span>
                </div>
                <div className="mt-1 text-xs text-slate-400">
                  Hora pico hipo:{' '}
                  <b className="text-white">
                    {metrics.episodes.mostFrequentHypoHour !== null
                      ? `${String(metrics.episodes.mostFrequentHypoHour).padStart(2, '0')}:00`
                      : '--'}
                  </b>
                </div>
              </div>
            </div>
          </div>

          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <div className="mb-4 flex items-center gap-2">
              <Activity className="h-4 w-4 text-cyan-400" />
              <h3 className="text-sm font-semibold text-white">Evolución de Variabilidad (CV% Multi-Periodo)</h3>
            </div>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              {cvMulti.map((item) => (
                <div key={item.label} className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5 text-center">
                  <div className="text-xs font-medium text-slate-400">{item.label}</div>
                  <div className="mt-1 flex items-baseline justify-center gap-0.5">
                    <span className={`text-2xl font-extrabold ${item.cal <= 36 ? 'text-emerald-400' : 'text-amber-400'}`}>
                      {item.cal.toFixed(1)}
                    </span>
                    <span className={`text-xs font-semibold ${item.cal <= 36 ? 'text-emerald-400/80' : 'text-amber-400/80'}`}>%</span>
                  </div>
                  <div className="mt-1 text-[11px] text-slate-500">Real: {item.raw.toFixed(1)}%</div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* 7. Clinical Targets */}
      {showSummary && (
        <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <h3 className="mb-3 text-sm font-semibold text-white">Objetivos Clínicos (Consenso Internacional)</h3>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {targets.map((t) => (
              <div
                key={t.label}
                className="flex items-center justify-between rounded-xl border border-slate-800 bg-slate-950/60 px-3.5 py-2.5 text-xs"
              >
                <div className="flex items-center gap-2">
                  {t.met ? (
                    <CheckCircle2 className="h-4 w-4 text-emerald-400" />
                  ) : (
                    <XCircle className="h-4 w-4 text-rose-400" />
                  )}
                  <span className="text-slate-300">{t.label}</span>
                </div>
                <span className={`font-semibold ${t.met ? 'text-emerald-400' : 'text-rose-400'}`}>
                  {t.value}
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* 8. Daily Log Table (Clickable Rows to open day detail) */}
      {showDailyLog && (
        <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="flex items-center justify-between mb-4">
            <h3 className="text-sm font-semibold text-white">
              Registro Diario Detallado ({metrics.dailyRows.length} días)
            </h3>
            <span className="text-xs text-slate-400">Haz clic en cualquier día para ver la gráfica en detalle</span>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-slate-800 text-slate-400">
                  <th className="py-2 pr-3">Fecha</th>
                  <th className="py-2 pr-3">Glucosa Media</th>
                  <th className="py-2 pr-3">Mín–Máx</th>
                  <th className="py-2 pr-3">TIR / TBR / TAR</th>
                  <th className="py-2 pr-3">Insulina (R / L / Tot)</th>
                  <th className="py-2 pr-3">HC</th>
                  <th className="py-2 pr-3">CV%</th>
                  <th className="py-2 text-right">Detalle</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/70 text-slate-200">
                {metrics.dailyRows.map((row) => {
                  const dayAvg = useCalibrated ? row.avgCal : row.avgRaw;
                  const dayMin = useCalibrated ? row.minCal : row.minRaw;
                  const dayMax = useCalibrated ? row.maxCal : row.maxRaw;
                  return (
                    <tr
                      key={row.date}
                      onClick={() => setSelectedDetailDay(row.date)}
                      className="cursor-pointer hover:bg-slate-800/50 transition"
                    >
                      <td className="py-2.5 pr-3 font-mono font-semibold text-cyan-300">{row.date}</td>
                      <td className="py-2.5 pr-3">
                        {row.readingsCount > 0 ? (
                          <span className="font-bold text-white">{formatGlucose(dayAvg, unit)} {uLabel}</span>
                        ) : (
                          <span className="text-slate-500">--</span>
                        )}
                      </td>
                      <td className="py-2.5 pr-3 text-slate-300">
                        {row.readingsCount > 0
                          ? `${formatGlucose(dayMin, unit)}–${formatGlucose(dayMax, unit)} ${uLabel}`
                          : '--'}
                      </td>
                      <td className="py-2.5 pr-3">
                        {row.readingsCount > 0 ? (
                          <>
                            <span className="text-emerald-400 font-semibold">{row.tirPct.toFixed(0)}%</span>{' '}
                            / <span className="text-rose-400">{row.tbrPct.toFixed(0)}%</span>{' '}
                            / <span className="text-amber-400">{row.tarPct.toFixed(0)}%</span>
                          </>
                        ) : (
                          <span className="text-slate-500">--</span>
                        )}
                      </td>
                      <td className="py-2.5 pr-3">
                        {row.rapidUnits.toFixed(1)}R / {row.slowUnits.toFixed(1)}L ={' '}
                        <b className="text-white">{row.totalInsulin.toFixed(1)} U</b>
                      </td>
                      <td className="py-2.5 pr-3 text-slate-300">
                        {row.carbsGrams > 0 ? `${Math.round(row.carbsGrams)}g` : '--'}
                      </td>
                      <td className="py-2.5 pr-3 font-semibold text-slate-300">
                        {row.readingsCount > 0 ? `${row.cvPct.toFixed(0)}%` : '--'}
                      </td>
                      <td className="py-2.5 text-right">
                        <button className="rounded-lg bg-slate-800 px-2.5 py-1 text-[11px] font-medium text-cyan-300 hover:bg-cyan-500 hover:text-slate-950 transition">
                          Ver día
                        </button>
                      </td>
                    </tr>
                  );
                })}
                {metrics.dailyRows.length === 0 && (
                  <tr>
                    <td colSpan={8} className="py-6 text-center text-slate-500">
                      No hay registros diarios en el rango seleccionado.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* MODAL: ANÁLISIS EN DETALLE DEL DÍA SELECCIONADO */}
      {dayDetailData && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-md">
          <div className="w-full max-w-4xl max-h-[90vh] overflow-y-auto rounded-3xl border border-slate-800 bg-slate-900 p-6 shadow-2xl space-y-5">
            <div className="flex items-center justify-between border-b border-slate-800 pb-3">
              <div>
                <h3 className="text-lg font-bold text-white">
                  Análisis en Detalle del Día {dayDetailData.date}
                </h3>
                <p className="text-xs text-slate-400">
                  Glucosa horaria superpuesta con bolos de insulina, comidas e insulina activa (IOB)
                </p>
              </div>
              <button
                onClick={() => setSelectedDetailDay(null)}
                className="rounded-xl p-1.5 text-slate-400 hover:bg-slate-800 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            {/* KPI Summary for this specific day */}
            <div className="grid grid-cols-2 sm:grid-cols-5 gap-3 text-xs">
              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <div className="text-slate-400">{t('Glucosa Media', 'Mean Glucose')}</div>
                <div className="mt-1 text-xl font-bold text-amber-300">
                  {dayDetailData.dayAvgG > 0 ? `${formatGlucose(dayDetailData.dayAvgG, unit)} ${uLabel}` : '--'}
                </div>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <div className="text-slate-400">Tiempo en Rango</div>
                <div className="mt-1 text-xl font-bold text-emerald-400">{dayDetailData.dayTirPct}%</div>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <div className="text-slate-400">Rápida Inyectada</div>
                <div className="mt-1 text-xl font-bold text-cyan-400">{dayDetailData.dayRapidTotal.toFixed(1)} U</div>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <div className="text-slate-400">Basal (Lenta)</div>
                <div className="mt-1 text-xl font-bold text-violet-400">{dayDetailData.daySlowTotal.toFixed(1)} U</div>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <div className="text-slate-400">Re-pinchazos/Correcc.</div>
                <div className="mt-1 text-xl font-bold text-rose-400">{dayDetailData.dayCorrectionCount}</div>
              </div>
            </div>

            {/* 24-Hour Day Detail ComposedChart */}
            <div className="h-72 w-full pt-2">
              <ResponsiveContainer width="100%" height="100%">
                <ComposedChart data={dayDetailData.buckets} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                  <XAxis dataKey="label" stroke="#64748b" fontSize={10} />
                  <YAxis
                    yAxisId="gluc"
                    domain={[40, 300]}
                    stroke="#f59e0b"
                    fontSize={10}
                    tickFormatter={(v) => formatGlucose(v, unit)}
                  />
                  <YAxis yAxisId="ins" orientation="right" stroke="#06b6d4" fontSize={10} />
                  <Tooltip
                    content={({ active, payload, label }) => {
                      if (!active || !payload || payload.length === 0) return null;
                      const row = payload[0]?.payload as (typeof dayDetailData.buckets)[number] | undefined;
                      if (!row) return null;
                      return (
                        <div className="rounded-xl border border-slate-700 bg-slate-950/95 p-3 text-[11px] shadow-xl">
                          <div className="mb-1 font-bold text-white">{label}</div>
                          <div className="space-y-1">
                            <div className="text-amber-300">
                              {t('Glucosa', 'Glucose')}: <b>{row.glucose ? `${formatGlucose(row.glucose, unit)} ${uLabel}` : '--'}</b>
                            </div>
                            {row.rapidU > 0 && (
                              <div className="text-cyan-300">
                                Rápida: <b>{row.rapidU.toFixed(1)} U</b> {row.isCorrectionOnly ? '(Corrección)' : ''}
                              </div>
                            )}
                            {row.carbsG > 0 && (
                              <div className="text-emerald-300">
                                Comida: <b>{row.carbsG}g HC</b>
                              </div>
                            )}
                            {row.iobU > 0.1 && (
                              <div className="text-violet-300">
                                IOB Rápida: <b>{row.iobU.toFixed(1)} U</b>
                              </div>
                            )}
                          </div>
                        </div>
                      );
                    }}
                  />
                  <Legend wrapperStyle={{ fontSize: '11px' }} />
                  <ReferenceArea yAxisId="gluc" y1={lowThresh} y2={highThresh} fill="#10b981" fillOpacity={0.08} />
                  <ReferenceLine yAxisId="gluc" y={lowThresh} stroke="#f43f5e" strokeDasharray="4 4" strokeWidth={1} />
                  <ReferenceLine yAxisId="gluc" y={highThresh} stroke="#f59e0b" strokeDasharray="4 4" strokeWidth={1} />

                  <Bar yAxisId="ins" dataKey="rapidU" name="Rápida inyectada (U)" fill="#06b6d4" fillOpacity={0.85} radius={[3, 3, 0, 0]} />
                  <Line yAxisId="ins" type="monotone" dataKey="iobU" name="IOB Rápida (U)" stroke="#a855f7" strokeWidth={2} strokeDasharray="3 3" dot={false} />
                  <Line
                    yAxisId="gluc"
                    type="monotone"
                    dataKey="glucose"
                    name={`${t('Glucosa', 'Glucose')} (${uLabel})`}
                    stroke="#f59e0b"
                    strokeWidth={2.5}
                    dot={{ r: 3, fill: '#f59e0b' }}
                    connectNulls={false}
                  />
                </ComposedChart>
              </ResponsiveContainer>
            </div>

            {/* Injections List for this Day */}
            <div className="border-t border-slate-800 pt-3">
              <h4 className="text-xs font-semibold text-white mb-2">Inyecciones e ingestas registradas en este día:</h4>
              {dayDetailData.doses.length === 0 ? (
                <div className="text-xs text-slate-500 italic">No hay dosis registradas en este día.</div>
              ) : (
                <div className="grid gap-2 sm:grid-cols-2">
                  {dayDetailData.doses.map((d) => {
                    const timeStr = formatDateTime(parseFlexibleTimestamp(d.timestamp)!);
                    const isMeal = d.type === 'RAPID' && d.carbs && d.carbs > 0;
                    const isCorrection = d.type === 'RAPID' && (!d.carbs || d.carbs === 0);
                    return (
                      <div key={d.id} className="flex items-center justify-between rounded-xl border border-slate-800 bg-slate-950/60 p-2.5 text-xs">
                        <div className="flex items-center gap-2">
                          {isMeal ? (
                            <Utensils className="h-4 w-4 text-emerald-400" />
                          ) : isCorrection ? (
                            <Syringe className="h-4 w-4 text-amber-400" />
                          ) : (
                            <Syringe className="h-4 w-4 text-violet-400" />
                          )}
                          <div>
                            <div className="font-semibold text-white">
                              {d.units} U ({d.type === 'SLOW' ? 'Basal Lenta' : isMeal ? 'Comida' : 'Corrección'})
                            </div>
                            <div className="text-[10px] text-slate-400">{timeStr}</div>
                          </div>
                        </div>
                        {d.carbs && d.carbs > 0 && (
                          <span className="rounded bg-emerald-500/20 px-2 py-0.5 font-bold text-emerald-300">
                            {d.carbs}g HC
                          </span>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>

            <div className="flex justify-end pt-2">
              <button
                onClick={() => setSelectedDetailDay(null)}
                className="rounded-xl bg-slate-800 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-700"
              >
                Cerrar
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
