import React, { useMemo, useState } from 'react';
import {
  Area,
  CartesianGrid,
  ComposedChart,
  Line,
  ReferenceArea,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import { CheckCircle2, FileBarChart, Printer, XCircle } from 'lucide-react';
import { GlucoseMeasurement, InsulinDose } from '../types';
import { calculateReportMetrics } from '../lib/reportCalculator';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
}

export const AgpReportScreen: React.FC<Props> = ({ glucose, doses }) => {
  const [days, setDays] = useState<7 | 14 | 30 | 90>(14);
  const [useCalibrated, setUseCalibrated] = useState(true);

  const metrics = useMemo(
    () => calculateReportMetrics(glucose, doses, days, useCalibrated),
    [glucose, doses, days, useCalibrated]
  );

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
    { label: 'CV% ≤ 36%', value: `${metrics.cv.toFixed(1)}%`, met: metrics.targetsStatus.isCvMet }
  ];

  return (
    <div className="space-y-6">
      {/* Controls */}
      <div className="no-print flex flex-wrap items-center justify-between gap-3 rounded-3xl border border-slate-800 bg-slate-900/70 p-4">
        <div className="flex items-center gap-2">
          <FileBarChart className="h-5 w-5 text-cyan-400" />
          <span className="font-semibold text-white">Informe Clínico AGP</span>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <div className="flex gap-1 rounded-xl bg-slate-950 p-1">
            {([7, 14, 30, 90] as const).map((d) => (
              <button
                key={d}
                onClick={() => setDays(d)}
                className={`rounded-lg px-3 py-1 text-xs font-medium ${
                  days === d ? 'bg-cyan-500 text-slate-950' : 'text-slate-400 hover:text-white'
                }`}
              >
                {d}d
              </button>
            ))}
          </div>

          <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
            <input
              type="checkbox"
              checked={useCalibrated}
              onChange={(e) => setUseCalibrated(e.target.checked)}
              className="rounded accent-cyan-500"
            />
            Usar valores calibrados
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

      {/* Summary KPIs */}
      <div className="grid grid-cols-2 gap-4 md:grid-cols-5">
        <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Glucosa Media</div>
          <div className="mt-1 text-2xl font-bold text-white">{Math.round(metrics.avgGlucose)} mg/dL</div>
        </div>
        <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">GMI (HbA1c est.)</div>
          <div className="mt-1 text-2xl font-bold text-cyan-400">{metrics.gmi.toFixed(1)}%</div>
        </div>
        <div className="print-card rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Variabilidad (CV%)</div>
          <div className="mt-1 text-2xl font-bold text-white">{metrics.cv.toFixed(1)}%</div>
          <div className="text-[11px] text-slate-500">DE: {metrics.stdDev.toFixed(1)} mg/dL</div>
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
            Basal {metrics.basalPercentage.toFixed(0)}% / Bolo {metrics.bolusPercentage.toFixed(0)}%
          </div>
        </div>
      </div>

      {/* TIR Stacked Bar */}
      <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-3 text-sm font-semibold text-white">Tiempo en Rangos (TIR / TAR / TBR)</h3>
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
        <div className="mt-3 flex flex-wrap gap-4 text-xs text-slate-300">
          <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-full bg-rose-700" /> &lt;54: {metrics.tbrVLow.toFixed(1)}%</span>
          <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-full bg-rose-500" /> 54–69: {metrics.tbrLow.toFixed(1)}%</span>
          <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-full bg-emerald-500" /> 70–180: {metrics.tir.toFixed(1)}%</span>
          <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-full bg-amber-500" /> 181–250: {metrics.tarHigh.toFixed(1)}%</span>
          <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-full bg-orange-600" /> &gt;250: {metrics.tarVHigh.toFixed(1)}%</span>
        </div>
      </div>

      {/* AGP 24h Curve */}
      <div className="print-card rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-sm font-semibold text-white">
          Perfil Ambulatorio de Glucosa (AGP 24h — Percentiles P5, P25, Mediana, P75, P95)
        </h3>
        <div className="h-80 w-full">
          <ResponsiveContainer width="100%" height="100%">
            <ComposedChart data={metrics.agpBuckets} margin={{ top: 10, right: 10, left: -15, bottom: 0 }}>
              <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
              <XAxis dataKey="label" stroke="#64748b" fontSize={11} />
              <YAxis domain={[40, 320]} stroke="#64748b" fontSize={11} />
              <Tooltip
                contentStyle={{
                  backgroundColor: '#0f172a',
                  borderColor: '#334155',
                  borderRadius: '12px',
                  fontSize: '12px'
                }}
              />
              <ReferenceArea y1={70} y2={180} fill="#10b981" fillOpacity={0.08} />
              <Area type="monotone" dataKey="p95" name="P95" stroke="none" fill="#0ea5e9" fillOpacity={0.12} />
              <Area type="monotone" dataKey="p75" name="P75" stroke="#38bdf8" strokeWidth={1} fill="#0ea5e9" fillOpacity={0.22} />
              <Line type="monotone" dataKey="p50" name="Mediana (P50)" stroke="#22d3ee" strokeWidth={3} dot={false} />
              <Line type="monotone" dataKey="p25" name="P25" stroke="#38bdf8" strokeWidth={1} strokeDasharray="3 3" dot={false} />
              <Line type="monotone" dataKey="p5" name="P5" stroke="#64748b" strokeWidth={1} strokeDasharray="2 2" dot={false} />
            </ComposedChart>
          </ResponsiveContainer>
        </div>
      </div>

      {/* Clinical Targets */}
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
    </div>
  );
};
