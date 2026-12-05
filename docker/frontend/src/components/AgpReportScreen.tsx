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
  Calendar,
  CheckCircle2,
  FileBarChart,
  Moon,
  Printer,
  ShieldAlert,
  Sun,
  XCircle
} from 'lucide-react';
import { GlucoseMeasurement, InsulinDose, ReportLayout } from '../types';
import { calculateReportMetrics } from '../lib/reportCalculator';
import { formatDateTime } from '../lib/dateFormat';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
}

const LAYOUT_OPTIONS: Array<{ id: ReportLayout; label: string }> = [
  { id: 'SNAPSHOT', label: 'Instantánea' },
  { id: 'DAILY_LOG', label: 'Registro Diario' },
  { id: 'FULL', label: 'Completo' },
  { id: 'AGP_COMPLETE', label: 'AGP Completo' }
];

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

export const AgpReportScreen: React.FC<Props> = ({ glucose, doses }) => {
  const [layout, setLayout] = useState<ReportLayout>('AGP_COMPLETE');
  const [days, setDays] = useState<1 | 7 | 14 | 30 | 90>(14);
  const [useCustomRange, setUseCustomRange] = useState(false);
  const [startDate, setStartDate] = useState(() => {
    const d = new Date(Date.now() - 14 * 86400000);
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  });
  const [endDate, setEndDate] = useState(() => {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  });
  const [useCalibrated, setUseCalibrated] = useState(true);
  const [showInsulinOnAgp, setShowInsulinOnAgp] = useState(true);

  const customRange = useMemo(() => {
    if (!useCustomRange) return undefined;
    const s = new Date(`${startDate}T00:00:00`).getTime();
    const e = new Date(`${endDate}T23:59:59`).getTime();
    if (Number.isNaN(s) || Number.isNaN(e) || s > e) return undefined;
    return { startMs: s, endMs: e };
  }, [useCustomRange, startDate, endDate]);

  const calMetrics = useMemo(
    () => calculateReportMetrics(glucose, doses, days, true, customRange),
    [glucose, doses, days, customRange]
  );
  const rawMetrics = useMemo(
    () => calculateReportMetrics(glucose, doses, days, false, customRange),
    [glucose, doses, days, customRange]
  );

  // Multi-period CV% (7d, 14d, 30d, 90d)
  const cvMulti = useMemo(() => {
    const p7c = calculateReportMetrics(glucose, doses, 7, true).cv;
    const p14c = calculateReportMetrics(glucose, doses, 14, true).cv;
    const p30c = calculateReportMetrics(glucose, doses, 30, true).cv;
    const p90c = calculateReportMetrics(glucose, doses, 90, true).cv;
    const p7r = calculateReportMetrics(glucose, doses, 7, false).cv;
    const p14r = calculateReportMetrics(glucose, doses, 14, false).cv;
    const p30r = calculateReportMetrics(glucose, doses, 30, false).cv;
    const p90r = calculateReportMetrics(glucose, doses, 90, false).cv;
    return [
      { label: '7 días', cal: p7c, raw: p7r },
      { label: '14 días', cal: p14c, raw: p14r },
      { label: '30 días', cal: p30c, raw: p30r },
      { label: '90 días', cal: p90c, raw: p90r }
    ];
  }, [glucose, doses]);

  const metrics = useCalibrated ? calMetrics : rawMetrics;

  const targets = [
    { label: 'TIR (70–180) ≥ 70%', value: `${metrics.tir.toFixed(1)}%`, met: metrics.targetsStatus.isTirMet },
    {
      label: 'TBR (< 70) ≤ 4%',
      value: `${(metrics.tbrLow + metrics.tbrVLow).toFixed(1)}%`,
      met: metrics.targetsStatus.isTbrMet
    },
    { label: 'TBR Muy Bajo (< 54) ≤ 1%', value: `${metrics.tbrVLow.toFixed(1)}%`, met: metrics.targetsStatus.isTbrVLowMet },
    {
      label: 'TAR (> 180) ≤ 25%',
      value: `${(metrics.tarHigh + metrics.tarVHigh).toFixed(1)}%`,
      met: metrics.targetsStatus.isTarMet
    },
    { label: 'TAR Muy Alto (> 250) ≤ 5%', value: `${metrics.tarVHigh.toFixed(1)}%`, met: metrics.targetsStatus.isTarVHighMet },
    { label: 'CV% ≤ 36%', value: `${metrics.cv.toFixed(1)}%`, met: metrics.targetsStatus.isCvMet }
  ];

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

      {/* Report Controls */}
      <div className="no-print space-y-3 rounded-3xl border border-slate-800 bg-slate-900/70 p-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <FileBarChart className="h-5 w-5 text-cyan-400" />
            <span className="font-semibold text-white">Centro de Informes Clínicos</span>
          </div>

          {/* 4 Report Layout Selector */}
          <div className="flex flex-wrap gap-1 rounded-xl bg-slate-950 p-1">
            {LAYOUT_OPTIONS.map((opt) => (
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
                    setUseCustomRange(false);
                    setDays(d);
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
            <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={useCalibrated}
                onChange={(e) => setUseCalibrated(e.target.checked)}
                className="rounded accent-cyan-500"
              />
              Calibrada
            </label>

            <button
              onClick={() => window.print()}
              className="flex items-center gap-1.5 rounded-xl bg-slate-800 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-700"
            >
              <Printer className="h-3.5 w-3.5" />
              Imprimir / PDF
            </button>
          </div>
        </div>
      </div>

      {/* Summary KPIs + GRI */}
      {showSummary && (
        <>
          <div className="grid grid-cols-2 gap-4 md:grid-cols-6">
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Glucosa Media</div>
              <div className="mt-1 text-2xl font-bold text-white">{Math.round(metrics.avgGlucose)} mg/dL</div>
              <div className="text-[11px] text-slate-500">DE: {metrics.stdDev.toFixed(1)}</div>
            </div>
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">GMI (HbA1c est.)</div>
              <div className="mt-1 text-2xl font-bold text-cyan-400">{metrics.gmi.toFixed(1)}%</div>
              <div className="text-[11px] text-slate-500">{Math.round(metrics.gmiMmolMol)} mmol/mol</div>
            </div>
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Variabilidad (CV%)</div>
              <div className="mt-1 text-2xl font-bold text-white">{metrics.cv.toFixed(1)}%</div>
              <div className="text-[11px] text-slate-500">Objetivo ≤ 36%</div>
            </div>
            <div className={`print-card rounded-2xl border p-4 ${griBadgeColor(metrics.griZone)}`}>
              <div className="text-xs opacity-80">Índice GRI</div>
              <div className="mt-1 text-2xl font-bold">
                {metrics.gri.toFixed(0)} <span className="text-sm">Zona {metrics.griZone}</span>
              </div>
              <div className="text-[11px] opacity-75">Riesgo glucémico</div>
            </div>
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">Sensor Activo</div>
              <div className="mt-1 text-2xl font-bold text-emerald-400">{metrics.activeSensorPercent.toFixed(0)}%</div>
              <div className="text-[11px] text-slate-500">{metrics.readingsCount} lecturas</div>
            </div>
            <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
              <div className="text-xs text-slate-400">TDI Media</div>
              <div className="mt-1 text-2xl font-bold text-violet-400">{metrics.avgTdi.toFixed(1)} U</div>
              <div className="text-[11px] text-slate-500">
                {metrics.basalPercentage.toFixed(0)}% Bas / {metrics.bolusPercentage.toFixed(0)}% Bol
              </div>
            </div>
          </div>

          {/* TIR Stacked Bar + Hours/Day */}
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <h3 className="mb-3 text-sm font-semibold text-white">Tiempo en Rangos (Porcentaje y Horas/Día)</h3>
            <div className="flex h-7 w-full overflow-hidden rounded-xl bg-slate-950">
              {metrics.tbrVLow > 0 && (
                <div style={{ width: `${metrics.tbrVLow}%` }} className="bg-rose-700" title={`<54: ${metrics.tbrVLow.toFixed(1)}%`} />
              )}
              {metrics.tbrLow > 0 && (
                <div style={{ width: `${metrics.tbrLow}%` }} className="bg-rose-500" title={`54-69: ${metrics.tbrLow.toFixed(1)}%`} />
              )}
              {metrics.tir > 0 && (
                <div style={{ width: `${metrics.tir}%` }} className="bg-emerald-500" title={`70-180: ${metrics.tir.toFixed(1)}%`} />
              )}
              {metrics.tarHigh > 0 && (
                <div style={{ width: `${metrics.tarHigh}%` }} className="bg-amber-500" title={`181-250: ${metrics.tarHigh.toFixed(1)}%`} />
              )}
              {metrics.tarVHigh > 0 && (
                <div style={{ width: `${metrics.tarVHigh}%` }} className="bg-orange-600" title={`>250: ${metrics.tarVHigh.toFixed(1)}%`} />
              )}
            </div>
            <div className="mt-3 grid grid-cols-2 gap-2 text-xs text-slate-300 sm:grid-cols-5">
              <div className="rounded-xl bg-slate-950/60 p-2.5">
                <div className="flex items-center gap-1.5 text-rose-400"><span className="h-2 w-2 rounded-full bg-rose-700" /> &lt;54 mg/dL</div>
                <div className="mt-1 font-bold text-white">{metrics.tbrVLow.toFixed(1)}% ({metrics.tbrVLowHours.toFixed(1)}h)</div>
              </div>
              <div className="rounded-xl bg-slate-950/60 p-2.5">
                <div className="flex items-center gap-1.5 text-rose-300"><span className="h-2 w-2 rounded-full bg-rose-500" /> 54–69 mg/dL</div>
                <div className="mt-1 font-bold text-white">{metrics.tbrLow.toFixed(1)}% ({metrics.tbrLowHours.toFixed(1)}h)</div>
              </div>
              <div className="rounded-xl bg-slate-950/60 p-2.5">
                <div className="flex items-center gap-1.5 text-emerald-400"><span className="h-2 w-2 rounded-full bg-emerald-500" /> 70–180 mg/dL</div>
                <div className="mt-1 font-bold text-white">{metrics.tir.toFixed(1)}% ({metrics.tirHours.toFixed(1)}h)</div>
              </div>
              <div className="rounded-xl bg-slate-950/60 p-2.5">
                <div className="flex items-center gap-1.5 text-amber-400"><span className="h-2 w-2 rounded-full bg-amber-500" /> 181–250 mg/dL</div>
                <div className="mt-1 font-bold text-white">{metrics.tarHigh.toFixed(1)}% ({metrics.tarHighHours.toFixed(1)}h)</div>
              </div>
              <div className="rounded-xl bg-slate-950/60 p-2.5">
                <div className="flex items-center gap-1.5 text-orange-400"><span className="h-2 w-2 rounded-full bg-orange-600" /> &gt;250 mg/dL</div>
                <div className="mt-1 font-bold text-white">{metrics.tarVHigh.toFixed(1)}% ({metrics.tarVHighHours.toFixed(1)}h)</div>
              </div>
            </div>
          </div>
        </>
      )}

      {/* Glycemic Episodes + Multi-Period CV% */}
      {showEpisodesAndDetails && (
        <div className="grid gap-6 lg:grid-cols-2">
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
            <div className="mb-4 flex items-center gap-2">
              <ShieldAlert className="h-4 w-4 text-rose-400" />
              <h3 className="text-sm font-semibold text-white">Episodios Glucémicos (≥15 min)</h3>
            </div>
            <div className="grid grid-cols-2 gap-3 text-xs">
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-rose-400 font-semibold">Hipos Nivel 1 (&lt;70)</div>
                <div className="mt-1 text-xl font-bold text-white">{metrics.episodes.hypoLevel1Count}</div>
                <div className="text-slate-400">
                  Duración media: {Math.round(metrics.episodes.hypoLevel1AvgMinutes)} min
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-rose-500 font-semibold">Hipos Nivel 2 (&lt;54)</div>
                <div className="mt-1 text-xl font-bold text-white">{metrics.episodes.hypoLevel2Count}</div>
                <div className="text-slate-400">
                  Duración media: {Math.round(metrics.episodes.hypoLevel2AvgMinutes)} min
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-amber-400 font-semibold">Hiperglucemias (&gt;180)</div>
                <div className="mt-1 text-xl font-bold text-white">{metrics.episodes.hyperCount}</div>
                <div className="text-slate-400">
                  Duración media: {Math.round(metrics.episodes.hyperAvgMinutes)} min
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3.5">
                <div className="text-orange-400 font-semibold">Hiper Severa (&gt;250)</div>
                <div className="mt-1 text-xl font-bold text-white">{metrics.episodes.hyperSevereCount}</div>
                <div className="text-slate-400">
                  Hora pico hipo:{' '}
                  {metrics.episodes.mostFrequentHypoHour !== null
                    ? `${String(metrics.episodes.mostFrequentHypoHour).padStart(2, '0')}:00`
                    : '--'}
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
                  <div className="text-[11px] text-slate-400">{item.label}</div>
                  <div
                    className={`mt-1 text-lg font-bold ${
                      item.cal <= 36 ? 'text-emerald-400' : 'text-amber-400'
                    }`}
                  >
                    {item.cal.toFixed(1)}%
                  </div>
                  <div className="text-[11px] text-slate-500">Real: {item.raw.toFixed(1)}%</div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Day vs Night + Raw vs Calibrated Comparison */}
      {showEpisodesAndDetails && (
        <div className="grid gap-6 lg:grid-cols-12">
          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5 lg:col-span-8">
            <h3 className="mb-4 text-sm font-semibold text-white">Análisis Día vs Noche</h3>
            <div className="grid grid-cols-2 gap-3">
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
                <div className="flex items-center gap-2 text-xs font-semibold text-amber-400">
                  <Sun className="h-4 w-4" /> Día (06:00–00:00)
                </div>
                <div className="mt-2 text-2xl font-bold text-white">{Math.round(metrics.dayAvg)} mg/dL</div>
                <div className="mt-1 text-xs text-slate-400">
                  TIR: <b className="text-emerald-400">{metrics.dayTir.toFixed(1)}%</b> • TBR: <b className="text-rose-400">{metrics.dayTbr.toFixed(1)}%</b>
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
                <div className="flex items-center gap-2 text-xs font-semibold text-indigo-400">
                  <Moon className="h-4 w-4" /> Noche (00:00–06:00)
                </div>
                <div className="mt-2 text-2xl font-bold text-white">{Math.round(metrics.nightAvg)} mg/dL</div>
                <div className="mt-1 text-xs text-slate-400">
                  TIR: <b className="text-emerald-400">{metrics.nightTir.toFixed(1)}%</b> • TBR: <b className="text-rose-400">{metrics.nightTbr.toFixed(1)}%</b>
                </div>
              </div>
            </div>

            {/* Clinical 24h Glucose + Rapid Insulin + IOB + Variability Chart */}
            <div className="mt-5 border-t border-slate-800/80 pt-4">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="text-xs font-semibold text-white">
                    Perfil Horario Clínico: Glucosa (P25–P75 &amp; Media) vs Insulina Rápida e IOB
                  </div>
                  <div className="text-[11px] text-slate-400">
                    Banda verde: objetivo 70–180 mg/dL • Barras: bolo rápido • Línea violeta: insulina activa (IOB)
                  </div>
                </div>
              </div>
              <div className="h-64 w-full">
                <ResponsiveContainer width="100%" height="100%">
                  <ComposedChart data={metrics.agpBuckets} margin={{ top: 8, right: 8, left: -15, bottom: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                    <XAxis dataKey="label" stroke="#64748b" fontSize={10} minTickGap={15} />
                    <YAxis yAxisId="gluc" domain={[40, 260]} stroke="#f59e0b" fontSize={10} />
                    <YAxis yAxisId="ins" orientation="right" stroke="#06b6d4" fontSize={10} />
                    <Tooltip
                      content={({ active, payload, label }) => {
                        if (!active || !payload || payload.length === 0) return null;
                        const row = payload[0]?.payload as (typeof metrics.agpBuckets)[number] | undefined;
                        if (!row) return null;
                        return (
                          <div className="rounded-xl border border-slate-700 bg-slate-950/95 p-3 text-[11px] shadow-xl">
                            <div className="mb-1.5 font-bold text-white">{label}</div>
                            <div className="space-y-1">
                              <div className="text-amber-300">
                                Glucosa media: <b>{row.avgGlucose ?? '--'} mg/dL</b>
                              </div>
                              <div className="text-slate-400">
                                Rango P25–P75: {row.p25}–{row.p75} mg/dL
                              </div>
                              <div className="text-cyan-300">
                                Rápida inyectada: <b>{row.avgRapidU.toFixed(2)} U</b>
                              </div>
                              <div className="text-violet-300">
                                Insulina activa (IOB): <b>{row.avgRapidIob.toFixed(2)} U</b>
                              </div>
                              {row.avgCarbsG > 0 && (
                                <div className="text-emerald-300">
                                  HC promedio: <b>{row.avgCarbsG.toFixed(1)} g</b>
                                </div>
                              )}
                            </div>
                          </div>
                        );
                      }}
                    />
                    <Legend wrapperStyle={{ fontSize: '11px' }} />
                    <ReferenceArea yAxisId="gluc" y1={70} y2={180} fill="#10b981" fillOpacity={0.08} />
                    <ReferenceLine yAxisId="gluc" y={70} stroke="#f43f5e" strokeDasharray="4 4" strokeWidth={1} />
                    <ReferenceLine yAxisId="gluc" y={180} stroke="#f59e0b" strokeDasharray="4 4" strokeWidth={1} />
                    <Area
                      yAxisId="gluc"
                      type="monotone"
                      dataKey="p75"
                      name="P75"
                      stroke="none"
                      fill="#f59e0b"
                      fillOpacity={0.1}
                    />
                    <Bar
                      yAxisId="ins"
                      dataKey="avgRapidU"
                      name="Rápida prom. (U)"
                      fill="#06b6d4"
                      fillOpacity={0.85}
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
                      name="Glucosa media (mg/dL)"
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
                          {avgG > 0 ? `${avgG} mg/dL` : '--'}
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

          <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5 lg:col-span-4">
            <h3 className="mb-4 text-sm font-semibold text-white">Comparativa Calibrada vs Sensor Real</h3>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-800 text-slate-400">
                    <th className="py-2">Métrica</th>
                    <th className="py-2 text-cyan-400">Calibrada</th>
                    <th className="py-2 text-slate-300">Sensor Real</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70 text-slate-200">
                  <tr>
                    <td className="py-2 text-slate-400">Glucosa Media</td>
                    <td className="py-2 font-semibold">{Math.round(calMetrics.avgGlucose)} mg/dL</td>
                    <td className="py-2">{Math.round(rawMetrics.avgGlucose)} mg/dL</td>
                  </tr>
                  <tr>
                    <td className="py-2 text-slate-400">GMI (HbA1c)</td>
                    <td className="py-2 font-semibold">{calMetrics.gmi.toFixed(1)}% ({Math.round(calMetrics.gmiMmolMol)})</td>
                    <td className="py-2">{rawMetrics.gmi.toFixed(1)}% ({Math.round(rawMetrics.gmiMmolMol)})</td>
                  </tr>
                  <tr>
                    <td className="py-2 text-slate-400">GRI (Zona)</td>
                    <td className="py-2 font-semibold">{calMetrics.gri.toFixed(0)} ({calMetrics.griZone})</td>
                    <td className="py-2">{rawMetrics.gri.toFixed(0)} ({rawMetrics.griZone})</td>
                  </tr>
                  <tr>
                    <td className="py-2 text-slate-400">TIR (70–180)</td>
                    <td className="py-2 font-semibold text-emerald-400">{calMetrics.tir.toFixed(1)}%</td>
                    <td className="py-2">{rawMetrics.tir.toFixed(1)}%</td>
                  </tr>
                  <tr>
                    <td className="py-2 text-slate-400">TBR (&lt;70)</td>
                    <td className="py-2 font-semibold text-rose-400">{(calMetrics.tbrLow + calMetrics.tbrVLow).toFixed(1)}%</td>
                    <td className="py-2">{(rawMetrics.tbrLow + rawMetrics.tbrVLow).toFixed(1)}%</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {/* AGP 24h Curve */}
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
              <ComposedChart data={metrics.agpBuckets} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                <XAxis dataKey="label" stroke="#64748b" fontSize={11} />
                <YAxis yAxisId="gluc" domain={[40, 320]} stroke="#64748b" fontSize={11} />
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
                />
                <ReferenceArea yAxisId="gluc" y1={70} y2={180} fill="#10b981" fillOpacity={0.08} />
                <Area yAxisId="gluc" type="monotone" dataKey="p95" name="P95" stroke="none" fill="#0ea5e9" fillOpacity={0.12} />
                <Area yAxisId="gluc" type="monotone" dataKey="p75" name="P75" stroke="#38bdf8" strokeWidth={1} fill="#0ea5e9" fillOpacity={0.22} />
                <Line yAxisId="gluc" type="monotone" dataKey="p50" name="Mediana (P50)" stroke="#22d3ee" strokeWidth={3} dot={false} />
                <Line yAxisId="gluc" type="monotone" dataKey="p25" name="P25" stroke="#38bdf8" strokeWidth={1} strokeDasharray="3 3" dot={false} />
                <Line yAxisId="gluc" type="monotone" dataKey="p5" name="P5" stroke="#64748b" strokeWidth={1} strokeDasharray="2 2" dot={false} />
                {showInsulinOnAgp && (
                  <Area
                    yAxisId="iob"
                    type="monotone"
                    dataKey="avgRapidIob"
                    name="Insulina activa prom. (IOB U)"
                    stroke="#a855f7"
                    strokeWidth={2}
                    fill="#a855f7"
                    fillOpacity={0.15}
                  />
                )}
              </ComposedChart>
            </ResponsiveContainer>
          </div>
        </div>
      )}

      {/* Daily Log Table */}
      {showDailyLog && (
        <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <h3 className="mb-4 text-sm font-semibold text-white">
            Registro Diario Detallado ({metrics.dailyRows.length} días)
          </h3>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-slate-800 text-slate-400">
                  <th className="py-2 pr-3">Fecha</th>
                  <th className="py-2 pr-3">Media (Cal / Real)</th>
                  <th className="py-2 pr-3">Mín–Máx</th>
                  <th className="py-2 pr-3">TIR / TBR / TAR</th>
                  <th className="py-2 pr-3">Insulina (R / L / Tot)</th>
                  <th className="py-2 pr-3">HC</th>
                  <th className="py-2">CV%</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/70 text-slate-200">
                {metrics.dailyRows.map((row) => (
                  <tr key={row.date} className="hover:bg-slate-950/40">
                    <td className="py-2 pr-3 font-mono font-semibold text-white">{row.date}</td>
                    <td className="py-2 pr-3">
                      {row.readingsCount > 0 ? (
                        <>
                          <span className="font-semibold text-cyan-300">{Math.round(row.avgCal)}</span>{' '}
                          <span className="text-slate-400">/ {Math.round(row.avgRaw)}</span>
                        </>
                      ) : (
                        <span className="text-slate-500">--</span>
                      )}
                    </td>
                    <td className="py-2 pr-3 text-slate-300">
                      {row.readingsCount > 0 ? `${Math.round(row.minCal)}–${Math.round(row.maxCal)}` : '--'}
                    </td>
                    <td className="py-2 pr-3">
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
                    <td className="py-2 pr-3">
                      {row.rapidUnits.toFixed(1)}R / {row.slowUnits.toFixed(1)}L ={' '}
                      <b className="text-white">{row.totalInsulin.toFixed(1)} U</b>
                    </td>
                    <td className="py-2 pr-3 text-slate-300">
                      {row.carbsGrams > 0 ? `${Math.round(row.carbsGrams)}g` : '--'}
                    </td>
                    <td className="py-2 font-semibold text-slate-300">
                      {row.readingsCount > 0 ? `${row.cvPct.toFixed(0)}%` : '--'}
                    </td>
                  </tr>
                ))}
                {metrics.dailyRows.length === 0 && (
                  <tr>
                    <td colSpan={7} className="py-6 text-center text-slate-500">
                      No hay registros diarios en el rango seleccionado.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Clinical Targets */}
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
    </div>
  );
};
