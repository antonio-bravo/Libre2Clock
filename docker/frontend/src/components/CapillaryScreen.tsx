import React, { useState } from 'react';
import { Droplet, Plus, Trash2 } from 'lucide-react';
import { CapillaryMeasurement, SensorLog } from '../types';
import { formatDateTime } from '../lib/dateFormat';

interface Props {
  capillaries: CapillaryMeasurement[];
  currentRawGlucose: number;
  sensorLogs: SensorLog[];
  isReadOnly: boolean;
  onAddCapillary: (reading: Omit<CapillaryMeasurement, 'id' | 'updatedAtMs'>) => Promise<void>;
  onDeleteCapillary: (reading: CapillaryMeasurement) => Promise<void>;
}

export const CapillaryScreen: React.FC<Props> = ({
  capillaries,
  currentRawGlucose,
  sensorLogs,
  isReadOnly,
  onAddCapillary,
  onDeleteCapillary
}) => {
  const [value, setValue] = useState('');
  const [saving, setSaving] = useState(false);

  const activeSn = sensorLogs.find((s) => !s.endDate)?.serialNumber || sensorLogs[0]?.serialNumber || null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const num = Math.round(Number(value));
    if (!num || num < 20 || num > 600) return;
    setSaving(true);
    try {
      const sensorValue = currentRawGlucose > 0 ? currentRawGlucose : null;
      const delta = sensorValue !== null ? num - sensorValue : null;
      await onAddCapillary({
        value: num,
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
          <h3 className="text-base font-semibold text-white">Registrar Medición Capilar</h3>
        </div>

        {isReadOnly ? (
          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4 text-xs text-slate-400">
            Modo Seguidor (solo lectura).
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="flex flex-col gap-3 sm:flex-row sm:items-end">
            <div className="flex-1">
              <label className="mb-1 block text-xs text-slate-400">
                Valor Capilar (mg/dL) — Sensor actual: {currentRawGlucose || '--'} mg/dL
              </label>
              <input
                type="number"
                required
                min="20"
                max="600"
                value={value}
                onChange={(e) => setValue(e.target.value)}
                placeholder="Ej: 112"
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2.5 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>
            <button
              type="submit"
              disabled={saving}
              className="flex items-center justify-center gap-2 rounded-xl bg-rose-500 px-5 py-2.5 text-sm font-semibold text-white hover:bg-rose-400 disabled:opacity-50"
            >
              <Plus className="h-4 w-4" />
              {saving ? 'Guardando...' : 'Guardar Capilar'}
            </button>
          </form>
        )}
      </div>

      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">Historial Capilar y Desviación</h3>
        <div className="divide-y divide-slate-800/80">
          {capillaries.slice(0, 30).map((c) => (
            <div key={c.id} className="flex items-center justify-between py-3 text-sm">
              <div>
                <div className="flex items-center gap-2 font-semibold text-white">
                  <span>{c.value} mg/dL</span>
                  {c.sensorValue ? (
                    <span className="text-xs font-normal text-slate-400">
                      (Sensor: {c.sensorValue} mg/dL)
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
                    Δ {c.delta >= 0 ? `+${c.delta}` : c.delta}
                  </span>
                )}
                {!isReadOnly && (
                  <button
                    onClick={() => onDeleteCapillary(c)}
                    className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                )}
              </div>
            </div>
          ))}
          {capillaries.length === 0 && (
            <div className="py-6 text-center text-sm text-slate-500">
              No hay mediciones capilares registradas.
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
