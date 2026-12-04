import React, { useMemo, useState } from 'react';
import { AlertCircle, CheckCircle2, Cpu, Plus, Trash2 } from 'lucide-react';
import { CapillaryMeasurement, SensorLog } from '../types';

interface Props {
  sensorLogs: SensorLog[];
  capillaries: CapillaryMeasurement[];
  isReadOnly: boolean;
  onSaveSensor: (sensor: SensorLog) => Promise<void>;
  onDeleteSensor: (sensor: SensorLog) => Promise<void>;
}

export const SensorLogsScreen: React.FC<Props> = ({
  sensorLogs,
  capillaries,
  isReadOnly,
  onSaveSensor,
  onDeleteSensor
}) => {
  const [serialNumber, setSerialNumber] = useState('');
  const [startDate, setStartDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [notes, setNotes] = useState('');
  const [saving, setSaving] = useState(false);

  const globalAudit = useMemo(() => {
    const matched = capillaries.filter((c) => !c.isDeleted && c.sensorValue && c.sensorValue > 0);
    if (matched.length === 0) return null;
    let absErr = 0;
    let signedErrPct = 0;
    for (const c of matched) {
      const sv = c.sensorValue!;
      absErr += Math.abs(sv - c.value);
      signedErrPct += ((sv - c.value) / c.value) * 100;
    }
    return {
      count: matched.length,
      mae: absErr / matched.length,
      meanDriftPct: signedErrPct / matched.length
    };
  }, [capillaries]);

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
      {/* Global Sensor Audit */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Sensores Registrados</div>
          <div className="mt-1 text-2xl font-bold text-white">{sensorLogs.length}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Error Medio Absoluto (MAE)</div>
          <div className="mt-1 text-2xl font-bold text-cyan-400">
            {globalAudit ? `${globalAudit.mae.toFixed(1)} mg/dL` : '--'}
          </div>
          <div className="text-[11px] text-slate-500">
            {globalAudit ? `${globalAudit.count} pares capilar/sensor` : 'Sin pares capilares'}
          </div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Deriva Media del Hardware</div>
          <div
            className={`mt-1 text-2xl font-bold ${
              globalAudit && Math.abs(globalAudit.meanDriftPct) <= 10
                ? 'text-emerald-400'
                : 'text-amber-400'
            }`}
          >
            {globalAudit
              ? `${globalAudit.meanDriftPct >= 0 ? '+' : ''}${globalAudit.meanDriftPct.toFixed(1)}%`
              : '--'}
          </div>
        </div>
      </div>

      {/* Add Sensor Form */}
      {!isReadOnly && (
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex items-center gap-2">
            <Cpu className="h-5 w-5 text-cyan-400" />
            <h3 className="text-base font-semibold text-white">Registrar Sensor</h3>
          </div>
          <form onSubmit={handleAddSensor} className="grid gap-3 sm:grid-cols-4 sm:items-end">
            <div>
              <label className="mb-1 block text-xs text-slate-400">Número de Serie (SN)</label>
              <input
                required
                value={serialNumber}
                onChange={(e) => setSerialNumber(e.target.value)}
                placeholder="Ej: 3MH00..."
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">Fecha de Activación</label>
              <input
                type="date"
                required
                value={startDate}
                onChange={(e) => setStartDate(e.target.value)}
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">Notas (opcional)</label>
              <input
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="Brazo izquierdo..."
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <button
              type="submit"
              disabled={saving}
              className="flex items-center justify-center gap-2 rounded-xl bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 hover:bg-cyan-400 disabled:opacity-50"
            >
              <Plus className="h-4 w-4" />
              {saving ? 'Guardando...' : 'Añadir'}
            </button>
          </form>
        </div>
      )}

      {/* Sensor List */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">Historial y Auditoría de Sensores</h3>
        <div className="divide-y divide-slate-800/80">
          {sensorLogs.map((s) => {
            const sensorCaps = capillaries.filter(
              (c) => c.sensorSerialNumber === s.serialNumber && c.sensorValue
            );
            const sensorMae =
              sensorCaps.length > 0
                ? sensorCaps.reduce((acc, c) => acc + Math.abs(c.sensorValue! - c.value), 0) /
                  sensorCaps.length
                : null;

            return (
              <div key={s.serialNumber} className="flex flex-wrap items-center justify-between gap-4 py-3.5 text-sm">
                <div className="flex items-start gap-3">
                  {s.hasFailed ? (
                    <AlertCircle className="mt-0.5 h-5 w-5 text-rose-400" />
                  ) : (
                    <CheckCircle2 className="mt-0.5 h-5 w-5 text-emerald-400" />
                  )}
                  <div>
                    <div className="font-semibold text-white">
                      SN: {s.serialNumber}{' '}
                      {s.errorCode && (
                        <span className="ml-2 rounded bg-rose-500/15 px-2 py-0.5 text-xs text-rose-300">
                          Error {s.errorCode}
                        </span>
                      )}
                    </div>
                    <div className="text-xs text-slate-400">
                      Inicio: {new Date(s.startDate).toLocaleDateString('es-ES')} • Expira:{' '}
                      {new Date(s.expiryDate).toLocaleDateString('es-ES')}
                      {s.actualDaysUsed ? ` • Uso real: ${s.actualDaysUsed.toFixed(1)}d` : ''}
                    </div>
                    {s.notes && <div className="mt-0.5 text-xs text-slate-500">{s.notes}</div>}
                  </div>
                </div>

                <div className="flex items-center gap-3">
                  {sensorMae !== null && (
                    <span className="rounded-full bg-slate-800 px-2.5 py-0.5 text-xs text-cyan-300">
                      MAE: {sensorMae.toFixed(1)} ({sensorCaps.length} cap.)
                    </span>
                  )}
                  {!isReadOnly && (
                    <button
                      onClick={() => onDeleteSensor(s)}
                      className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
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
              No hay sensores registrados en Firestore.
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
