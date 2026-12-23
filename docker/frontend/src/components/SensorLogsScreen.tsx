import React, { useMemo, useState } from 'react';
import { AlertCircle, AlertTriangle, CheckCircle2, Cpu, Layers, Plus, Trash2 } from 'lucide-react';
import {
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  SensorLog
} from '../types';
import {
  buildAllSensorAudits,
  buildRangeErrorAudits,
  computeAuditFromPairs,
  detectCompressionLows,
  SensorQualityTier
} from '../lib/sensorAudit';
import { formatDate, formatDateTime } from '../lib/dateFormat';
import { formatGlucose, formatGlucoseDelta, formatGlucoseNumber, unitLabel } from '../lib/unitConverter';
import { useI18n } from '../lib/i18n';

interface Props {
  sensorLogs: SensorLog[];
  capillaries: CapillaryMeasurement[];
  glucose: GlucoseMeasurement[];
  settings: CloudSettings;
  isReadOnly: boolean;
  onSaveSensor: (sensor: SensorLog) => Promise<void>;
  onDeleteSensor: (sensor: SensorLog) => Promise<void>;
}

export const SensorLogsScreen: React.FC<Props> = ({
  sensorLogs,
  capillaries,
  glucose,
  settings,
  isReadOnly,
  onSaveSensor,
  onDeleteSensor
}) => {
  const { t } = useI18n();
  const unit = settings.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);

  const [serialNumber, setSerialNumber] = useState('');
  const [startDate, setStartDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [notes, setNotes] = useState('');
  const [saving, setSaving] = useState(false);

  const tierBadge = (tier: SensorQualityTier) => {
    if (tier === 'EXCELLENT') {
      return (
        <span className="rounded-full bg-emerald-500/15 px-2.5 py-0.5 text-[11px] font-semibold text-emerald-400">
          {t('Excelente (MARD ≤ 10%)', 'Excellent (MARD ≤ 10%)')}
        </span>
      );
    }
    if (tier === 'ACCEPTABLE') {
      return (
        <span className="rounded-full bg-amber-500/15 px-2.5 py-0.5 text-[11px] font-semibold text-amber-400">
          {t('Aceptable (10–15%)', 'Acceptable (10–15%)')}
        </span>
      );
    }
    return (
      <span className="rounded-full bg-rose-500/15 px-2.5 py-0.5 text-[11px] font-semibold text-rose-400">
        {t('Degradado (> 15%)', 'Degraded (> 15%)')}
      </span>
    );
  };

  const globalAudit = useMemo(() => computeAuditFromPairs('global', capillaries), [capillaries]);
  const perSensorAudits = useMemo(
    () => buildAllSensorAudits(sensorLogs, capillaries),
    [sensorLogs, capillaries]
  );
  const rangeAudits = useMemo(
    () => buildRangeErrorAudits(capillaries, settings.glucoseOffsetRanges || []),
    [capillaries, settings.glucoseOffsetRanges]
  );
  const compressionLows = useMemo(() => detectCompressionLows(glucose), [glucose]);

  const formatRangeLabel = (rawLabel: string) => {
    if (unit !== 'MMOL_L') return rawLabel;
    const match = /^(\d+(?:\.\d+)?)\s*–\s*(\d+(?:\.\d+)?|∞)\s*mg\/dL$/.exec(rawLabel.trim());
    if (!match) return rawLabel;
    const minVal = Number(match[1]);
    const minStr = minVal === 0 ? '0' : formatGlucose(minVal, 'MMOL_L');
    const maxStr = match[2] === '∞' ? '∞' : formatGlucose(Number(match[2]), 'MMOL_L');
    return `${minStr} – ${maxStr} ${uLabel}`;
  };

  const handleAddSensor = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!serialNumber.trim()) return;
    setSaving(true);
    try {
      const start = new Date(startDate);
      const expiry = new Date(start.getTime() + 14 * 86400000);
      await onSaveSensor({
        serialNumber: serialNumber.trim().toUpperCase(),
        startDate: start.toISOString(),
        expiryDate: expiry.toISOString(),
        notes: notes.trim() || null,
        hasFailed: false,
        updatedAtMs: Date.now(),
        isDeleted: false
      });
      setSerialNumber('');
      setNotes('');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      {/* Global Sensor Audit KPIs */}
      <div className="grid grid-cols-2 gap-4 md:grid-cols-5">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">{t('MARD Global', 'Global MARD')}</div>
          <div className="mt-1 text-2xl font-bold text-cyan-400">
            {globalAudit ? `${globalAudit.mardPct.toFixed(1)}%` : '--'}
          </div>
          <div className="mt-1">
            {globalAudit ? (
              tierBadge(globalAudit.qualityTier)
            ) : (
              <span className="text-[11px] text-slate-500">{t('Sin pares', 'No pairs')}</span>
            )}
          </div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">{t('Bias (Sesgo Medio)', 'Mean Bias')}</div>
          <div
            className={`mt-1 text-2xl font-bold ${
              globalAudit && Math.abs(globalAudit.biasPct) <= 10
                ? 'text-emerald-400'
                : 'text-amber-400'
            }`}
          >
            {globalAudit
              ? `${globalAudit.biasPct >= 0 ? '+' : ''}${globalAudit.biasPct.toFixed(1)}%`
              : '--'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            {globalAudit
              ? `${formatGlucoseDelta(globalAudit.biasMgDl, unit, 2, 1)} ${uLabel}`
              : ''}
          </div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">{t('Accuracy (±15/15%)', 'Accuracy (±15/15%)')}</div>
          <div className="mt-1 text-2xl font-bold text-emerald-400">
            {globalAudit ? `${globalAudit.accuracy15Pct.toFixed(0)}%` : '--'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">{t('Norma ISO 15197', 'ISO 15197 Standard')}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">{t('MAE (Error Abs.)', 'MAE (Abs. Error)')}</div>
          <div className="mt-1 text-2xl font-bold text-white">
            {globalAudit ? `${formatGlucoseNumber(globalAudit.maeMgDl, unit, 2, 1)} ${uLabel}` : '--'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            {globalAudit ? `${globalAudit.samples} ${t('pares', 'pairs')}` : `0 ${t('pares', 'pairs')}`}
          </div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">
            {t('Falsas por Compresión', 'Compression Lows')}
          </div>
          <div className="mt-1 text-2xl font-bold text-amber-400">{compressionLows.length}</div>
          <div className="mt-1 text-[11px] text-slate-500">
            {t('Detectadas en historial', 'Detected in history')}
          </div>
        </div>
      </div>

      {/* Per-Range Error Breakdown */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="mb-4 flex items-center gap-2">
          <Layers className="h-5 w-5 text-cyan-400" />
          <h3 className="text-base font-semibold text-white">
            {t('Auditoría por Rangos de Glucosa Definidos', 'Audit by Defined Glucose Ranges')}
          </h3>
        </div>
        <div className="grid gap-3 md:grid-cols-3">
          {rangeAudits.map((r) => (
            <div key={r.label} className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
              <div className="flex items-center justify-between">
                <span className="text-sm font-semibold text-cyan-300">{formatRangeLabel(r.label)}</span>
                <span className="text-xs text-slate-400">
                  {r.samples} {t('pares', 'pairs')}
                </span>
              </div>
              {r.samples > 0 ? (
                <div className="mt-3 grid grid-cols-2 gap-2 text-xs">
                  <div>
                    <div className="text-slate-500">MARD</div>
                    <div className="font-bold text-white">{r.mardPct.toFixed(1)}%</div>
                  </div>
                  <div>
                    <div className="text-slate-500">Bias</div>
                    <div className="font-bold text-white">
                      {r.biasPct >= 0 ? '+' : ''}
                      {r.biasPct.toFixed(1)}%
                    </div>
                  </div>
                  <div>
                    <div className="text-slate-500">Accuracy ±15%</div>
                    <div className="font-bold text-emerald-400">{r.accuracy15Pct.toFixed(0)}%</div>
                  </div>
                  <div>
                    <div className="text-slate-500">MAE</div>
                    <div className="font-bold text-slate-200">
                      {formatGlucoseNumber(r.maeMgDl, unit, 2, 1)} {uLabel}
                    </div>
                  </div>
                </div>
              ) : (
                <div className="mt-3 text-xs text-slate-500">
                  {t('Sin mediciones capilares en este rango.', 'No capillary readings in this range.')}
                </div>
              )}
            </div>
          ))}
        </div>
      </div>

      {/* Add Sensor Form */}
      {!isReadOnly && (
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex items-center gap-2">
            <Cpu className="h-5 w-5 text-cyan-400" />
            <h3 className="text-base font-semibold text-white">
              {t('Registrar Sensor', 'Register Sensor')}
            </h3>
          </div>
          <form onSubmit={handleAddSensor} className="grid gap-3 sm:grid-cols-4 sm:items-end">
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                {t('Número de Serie (SN)', 'Serial Number (SN)')}
              </label>
              <input
                required
                value={serialNumber}
                onChange={(e) => setSerialNumber(e.target.value)}
                placeholder={t('Ej: 3MH00...', 'e.g. 3MH00...')}
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                {t('Fecha de Activación', 'Activation Date')}
              </label>
              <input
                type="date"
                required
                value={startDate}
                onChange={(e) => setStartDate(e.target.value)}
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                {t('Notas (opcional)', 'Notes (optional)')}
              </label>
              <input
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder={t('Brazo izquierdo...', 'Left arm...')}
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <button
              type="submit"
              disabled={saving}
              className="flex items-center justify-center gap-2 rounded-xl bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 hover:bg-cyan-400 disabled:opacity-50"
            >
              <Plus className="h-4 w-4" />
              {saving ? t('Guardando...', 'Saving...') : t('Añadir', 'Add')}
            </button>
          </form>
        </div>
      )}

      {/* Sensor List with per-sensor MARD, Bias, Accuracy */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">
          {t('Historial y Precisión por Sensor', 'Sensor History & Accuracy')}
        </h3>
        <div className="divide-y divide-slate-800/80">
          {sensorLogs.map((s) => {
            const audit = perSensorAudits.get(s.serialNumber);

            return (
              <div
                key={s.serialNumber}
                className="flex flex-wrap items-center justify-between gap-4 py-4 text-sm"
              >
                <div className="flex items-start gap-3">
                  {s.hasFailed ? (
                    <AlertCircle className="mt-0.5 h-5 w-5 text-rose-400" />
                  ) : (
                    <CheckCircle2 className="mt-0.5 h-5 w-5 text-emerald-400" />
                  )}
                  <div>
                    <div className="flex flex-wrap items-center gap-2 font-semibold text-white">
                      <span>SN: {s.serialNumber}</span>
                      {audit && tierBadge(audit.qualityTier)}
                      {s.errorCode && (
                        <span className="rounded bg-rose-500/15 px-2 py-0.5 text-xs text-rose-300">
                          Error {s.errorCode}
                        </span>
                      )}
                    </div>
                    <div className="mt-0.5 text-xs text-slate-400">
                      {t('Inicio', 'Start')}: {formatDate(s.startDate)} • {t('Expira', 'Expires')}:{' '}
                      {formatDate(s.expiryDate)}
                      {!s.endDate && !s.isDeleted && (() => {
                        const expMs = Date.parse(s.expiryDate);
                        if (Number.isNaN(expMs)) return null;
                        const totalMins = Math.max(0, Math.floor((expMs - Date.now()) / 60000));
                        const d = Math.floor(totalMins / 1440);
                        const h = Math.floor((totalMins % 1440) / 60);
                        const m = totalMins % 60;
                        return ` • ${t('Restante', 'Remaining')}: ${d}d ${h}h ${m}m`;
                      })()}
                      {s.actualDaysUsed
                        ? ` • ${t('Uso real', 'Actual use')}: ${s.actualDaysUsed.toFixed(1)}d`
                        : ''}
                    </div>
                    {s.notes && <div className="mt-0.5 text-xs text-slate-500">{s.notes}</div>}
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {audit ? (
                    <div className="flex flex-wrap gap-2 text-xs">
                      <span className="rounded-lg bg-slate-800 px-2.5 py-1 text-cyan-300">
                        MARD: <b>{audit.mardPct.toFixed(1)}%</b>
                      </span>
                      <span className="rounded-lg bg-slate-800 px-2.5 py-1 text-amber-300">
                        Bias: <b>{audit.biasPct >= 0 ? '+' : ''}{audit.biasPct.toFixed(1)}%</b>
                      </span>
                      <span className="rounded-lg bg-slate-800 px-2.5 py-1 text-emerald-300">
                        Acc: <b>{audit.accuracy15Pct.toFixed(0)}%</b> ({audit.samples})
                      </span>
                    </div>
                  ) : (
                    <span className="text-xs text-slate-500">
                      {t('Sin capilares asociadas', 'No linked capillaries')}
                    </span>
                  )}
                  {!isReadOnly && (
                    <button
                      onClick={() => onDeleteSensor(s)}
                      className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
                      title={t('Eliminar sensor', 'Delete sensor')}
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  )}
                </div>
              </div>
            );
          })}
          {sensorLogs.length === 0 && (
            <div className="py-6 text-center text-sm text-slate-500">
              {t('No hay sensores registrados en Firestore.', 'No sensors logged in Firestore.')}
            </div>
          )}
        </div>
      </div>

      {compressionLows.length > 0 && (
        <div className="rounded-3xl border border-amber-500/30 bg-amber-950/15 p-5">
          <div className="mb-3 flex items-center gap-2 text-amber-300">
            <AlertTriangle className="h-5 w-5" />
            <h3 className="text-sm font-semibold">
              {t(
                'Posibles Hipoglucemias por Compresión Detectadas',
                'Possible Compression Lows Detected'
              )}
            </h3>
          </div>
          <div className="space-y-2 text-xs text-slate-300">
            {compressionLows.slice(0, 5).map((ev) => (
              <div
                key={ev.timestampMs}
                className="flex flex-wrap justify-between rounded-xl bg-slate-950/60 px-3 py-2"
              >
                <span>{formatDateTime(ev.timestampMs)}</span>
                <span>
                  {t('Mínimo', 'Nadir')}: <b>{formatGlucose(ev.nadirMgDl, unit)} {uLabel}</b> •{' '}
                  {t('Caída', 'Drop')} {formatGlucoseNumber(ev.dropRate, unit, 2, 1)} /{' '}
                  {t('Rebote', 'Rebound')} +{formatGlucoseNumber(ev.recoveryRate, unit, 2, 1)} {uLabel}/min
                </span>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
};
