import React, { useState } from 'react';
import { Droplet, Plus, Trash2 } from 'lucide-react';
import { CapillaryMeasurement, GlucoseUnit, SensorLog } from '../types';
import { formatDateTime } from '../lib/dateFormat';
import { formatGlucose, formatGlucoseDelta, toMgDl, unitLabel } from '../lib/unitConverter';
import { useI18n } from '../lib/i18n';

interface Props {
  capillaries: CapillaryMeasurement[];
  currentRawGlucose: number;
  sensorLogs: SensorLog[];
  unit: GlucoseUnit;
  isReadOnly: boolean;
  onAddCapillary: (reading: Omit<CapillaryMeasurement, 'id' | 'updatedAtMs'>) => Promise<void>;
  onDeleteCapillary: (reading: CapillaryMeasurement) => Promise<void>;
}

export const CapillaryScreen: React.FC<Props> = ({
  capillaries,
  currentRawGlucose,
  sensorLogs,
  unit,
  isReadOnly,
  onAddCapillary,
  onDeleteCapillary
}) => {
  const { t } = useI18n();
  const uLabel = unitLabel(unit);
  const [value, setValue] = useState('');
  const [saving, setSaving] = useState(false);

  const activeSn = sensorLogs.find((s) => !s.endDate)?.serialNumber || sensorLogs[0]?.serialNumber || null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const rawInput = Number(value);
    if (!Number.isFinite(rawInput) || rawInput <= 0) return;
    const mgDlValue = toMgDl(rawInput, unit);
    if (mgDlValue < 20 || mgDlValue > 600) return;
    setSaving(true);
    try {
      const sensorValue = currentRawGlucose > 0 ? currentRawGlucose : null;
      const delta = sensorValue !== null ? mgDlValue - sensorValue : null;
      await onAddCapillary({
        value: mgDlValue,
        timestamp: new Date().toISOString(),
        sensorValue,
        delta,
        sensorSerialNumber: activeSn,
        isDeleted: false
      });
      setValue('');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="mb-4 flex items-center gap-2">
          <Droplet className="h-5 w-5 text-rose-400" />
          <h3 className="text-base font-semibold text-white">
            {t('Registrar Medición Capilar', 'Log Capillary Reading')}
          </h3>
        </div>

        {isReadOnly ? (
          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4 text-xs text-slate-400">
            {t('Modo Seguidor (solo lectura).', 'Follower mode (read-only).')}
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="flex flex-col gap-3 sm:flex-row sm:items-end">
            <div className="flex-1">
              <label className="mb-1 block text-xs text-slate-400">
                {t('Valor Capilar', 'Capillary Value')} ({uLabel}) — {t('Sensor actual', 'Current sensor')}:{' '}
                {formatGlucose(currentRawGlucose, unit)} {uLabel}
              </label>
              <input
                type="number"
                required
                step={unit === 'MMOL_L' ? '0.1' : '1'}
                min={unit === 'MMOL_L' ? '1.1' : '20'}
                max={unit === 'MMOL_L' ? '33.3' : '600'}
                value={value}
                onChange={(e) => setValue(e.target.value)}
                placeholder={unit === 'MMOL_L' ? t('Ej: 6.2', 'e.g. 6.2') : t('Ej: 112', 'e.g. 112')}
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2.5 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>
            <button
              type="submit"
              disabled={saving}
              className="flex items-center justify-center gap-2 rounded-xl bg-rose-500 px-5 py-2.5 text-sm font-semibold text-white hover:bg-rose-400 disabled:opacity-50"
            >
              <Plus className="h-4 w-4" />
              {saving ? t('Guardando...', 'Saving...') : t('Guardar Capilar', 'Save Capillary')}
            </button>
          </form>
        )}
      </div>

      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">
          {t('Historial Capilar y Desviación', 'Capillary History & Deviation')}
        </h3>
        <div className="divide-y divide-slate-800/80">
          {capillaries.slice(0, 30).map((c) => (
            <div key={c.id} className="flex items-center justify-between py-3 text-sm">
              <div>
                <div className="flex items-center gap-2 font-semibold text-white">
                  <span>
                    {formatGlucose(c.value, unit)} {uLabel}
                  </span>
                  {c.sensorValue ? (
                    <span className="text-xs font-normal text-slate-400">
                      ({t('Sensor', 'Sensor')}: {formatGlucose(c.sensorValue, unit)} {uLabel})
                    </span>
                  ) : null}
                </div>
                <div className="text-xs text-slate-400">
                  {formatDateTime(c.timestamp)}
                  {c.sensorSerialNumber ? ` • SN: ${c.sensorSerialNumber}` : ''}
                </div>
              </div>
              <div className="flex items-center gap-3">
                {c.delta !== null && c.delta !== undefined && (
                  <span
                    className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                      Math.abs(c.delta) <= 15
                        ? 'bg-emerald-500/15 text-emerald-400'
                        : 'bg-amber-500/15 text-amber-400'
                    }`}
                  >
                    Δ {formatGlucoseDelta(c.delta, unit)} {uLabel}
                  </span>
                )}
                {!isReadOnly && (
                  <button
                    onClick={() => onDeleteCapillary(c)}
                    className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
                    title={t('Eliminar medición', 'Delete reading')}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                )}
              </div>
            </div>
          ))}
          {capillaries.length === 0 && (
            <div className="py-6 text-center text-sm text-slate-500">
              {t('No hay mediciones capilares registradas.', 'No capillary readings logged.')}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
