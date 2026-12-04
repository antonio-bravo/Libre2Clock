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
import { Activity, Clock, Droplets, Syringe, TrendingUp, Zap } from 'lucide-react';
import { CloudSettings, GlucoseMeasurement, InsulinDose, SensorLog } from '../types';
import {
  getMeasurementEpochMs,
  getRawGlucoseValue,
  getTrendArrowNumber,
  getTrendArrowSymbol
} from '../lib/glucoseProcessor';
import { calculateAverageDailyTDI, calculateTotalIOB } from '../lib/insulinProcessor';
import { calculateReportMetrics } from '../lib/reportCalculator';

interface Props {
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  settings: CloudSettings;
  sensorLogs: SensorLog[];
}

export const Dashboard: React.FC<Props> = ({ glucose, doses, settings, sensorLogs }) => {
  const [hoursWindow, setHoursWindow] = useState<3 | 6 | 12 | 24>(6);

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

  const isf = useMemo(() => {
    if (settings.manualIsf && settings.manualIsf > 0) return settings.manualIsf;
    const tdi =
      settings.manualTdi && settings.manualTdi > 0
        ? settings.manualTdi
        : calculateAverageDailyTDI(doses, settings.tdiCalculationDays ?? 7) || 35;
    return Math.round((settings.isfRuleConstant ?? 1800) / tdi);
  }, [doses, settings]);

  const metrics24h = useMemo(() => calculateReportMetrics(glucose, doses, 1, true), [glucose, doses]);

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
      {/* Hero Card */}
      <div
        className={`relative overflow-hidden rounded-3xl border bg-gradient-to-br p-6 shadow-xl ${statusColors}`}
      >
        <div className="flex flex-col gap-6 md:flex-row md:items-center md:justify-between">
          <div>
            <div className="mb-2 flex items-center gap-2 text-xs font-medium uppercase tracking-wider text-slate-400">
              <Activity className="h-4 w-4" />
              <span>Glucosa Actual (Real / Calibrada)</span>
            </div>
            {latest ? (
              <div className="flex items-baseline gap-3">
                <span className="text-5xl font-bold tracking-tight text-white md:text-6xl">
                  {latestRaw}
                </span>
                <span className="text-2xl font-semibold text-slate-300 md:text-3xl">
                  ({latestCal})
                </span>
                <span className="text-4xl font-bold">{trendSymbol}</span>
                {delta !== null && (
                  <span className="rounded-full bg-slate-950/60 px-2.5 py-1 text-xs font-semibold text-slate-200">
                    {delta >= 0 ? `+${delta}` : delta} mg/dL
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
                  ? `${new Date(latestMs).toLocaleString('es-ES')} (hace ${minsAgo} min)`
                  : 'Esperando sincronización...'}
              </span>
              {activeSensor && 'daysLeft' in activeSensor && (
                <span className="rounded-full border border-slate-700 bg-slate-950/50 px-2.5 py-0.5 text-slate-300">
                  Sensor {activeSensor.serialNumber}: {activeSensor.daysLeft?.toFixed(1)} días restantes
                </span>
              )}
            </div>
          </div>

          {/* Quick IOB & ISF Summary */}
          <div className="grid grid-cols-3 gap-3">
            <div className="rounded-2xl border border-slate-800/80 bg-slate-950/60 p-3.5 text-center backdrop-blur">
              <div className="mb-1 flex items-center justify-center gap-1 text-xs text-cyan-400">
                <Syringe className="h-3.5 w-3.5" />
                <span>Rápida</span>
              </div>
              <div className="text-xl font-bold text-white">{rapidIob.toFixed(2)} U</div>
            </div>
            <div className="rounded-2xl border border-slate-800/80 bg-slate-950/60 p-3.5 text-center backdrop-blur">
              <div className="mb-1 flex items-center justify-center gap-1 text-xs text-violet-400">
                <Droplets className="h-3.5 w-3.5" />
                <span>Lenta</span>
              </div>
              <div className="text-xl font-bold text-white">{slowIob.toFixed(1)} U</div>
            </div>
            <div className="rounded-2xl border border-slate-800/80 bg-slate-950/60 p-3.5 text-center backdrop-blur">
              <div className="mb-1 flex items-center justify-center gap-1 text-xs text-amber-400">
                <Zap className="h-3.5 w-3.5" />
                <span>FS / ISF</span>
              </div>
              <div className="text-xl font-bold text-white">{isf}</div>
            </div>
          </div>
        </div>
      </div>

      {/* 24h KPI Strip */}
      <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Tiempo en Rango (24h)</div>
          <div className="mt-1 text-2xl font-bold text-emerald-400">
            {metrics24h.tir.toFixed(1)}%
          </div>
          <div className="mt-1 text-[11px] text-slate-500">Objetivo ≥ 70%</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Promedio 24h</div>
          <div className="mt-1 text-2xl font-bold text-white">
            {Math.round(metrics24h.avgGlucose)} mg/dL
          </div>
          <div className="mt-1 text-[11px] text-slate-500">GMI est: {metrics24h.gmi.toFixed(1)}%</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Variabilidad (CV%)</div>
          <div
            className={`mt-1 text-2xl font-bold ${
              metrics24h.cv <= 36 ? 'text-cyan-400' : 'text-amber-400'
            }`}
          >
            {metrics24h.cv.toFixed(1)}%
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
