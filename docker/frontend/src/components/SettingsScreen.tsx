import React, { useEffect, useState } from 'react';
import { BellRing, Download, Save, Send, Sliders, Syringe } from 'lucide-react';
import {
  AutoRangeOffsetMode,
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  GlucoseOffsetRange,
  InsulinDose,
  SensorLog,
  SosConfig
} from '../types';

interface Props {
  settings: CloudSettings;
  sosConfig: SosConfig;
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  capillaries: CapillaryMeasurement[];
  sensorLogs: SensorLog[];
  isReadOnly: boolean;
  onSaveCloudSettings: (next: CloudSettings) => Promise<void>;
  onSaveSosConfig: (next: SosConfig) => void;
}

const DEFAULT_RANGES: GlucoseOffsetRange[] = [
  { min: 0, max: 70, offset: 0, percentage: 0 },
  { min: 70, max: 180, offset: 0, percentage: 0 },
  { min: 180, max: null, offset: 0, percentage: 0 }
];

export const SettingsScreen: React.FC<Props> = ({
  settings,
  sosConfig,
  glucose,
  doses,
  capillaries,
  sensorLogs,
  isReadOnly,
  onSaveCloudSettings,
  onSaveSosConfig
}) => {
  const [form, setForm] = useState<CloudSettings>(settings);
  const [sos, setSos] = useState<SosConfig>(sosConfig);
  const [saving, setSaving] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [testingSos, setTestingSos] = useState(false);

  useEffect(() => {
    setForm({
      ...settings,
      glucoseOffsetRanges:
        settings.glucoseOffsetRanges && settings.glucoseOffsetRanges.length > 0
          ? settings.glucoseOffsetRanges
          : DEFAULT_RANGES
    });
  }, [settings]);

  const ranges = form.glucoseOffsetRanges || DEFAULT_RANGES;

  const updateRange = (idx: number, field: 'offset' | 'percentage', val: number) => {
    const next = ranges.map((r, i) => (i === idx ? { ...r, [field]: val } : r));
    setForm({ ...form, glucoseOffsetRanges: next });
  };

  const handleSaveCloud = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setStatusMsg(null);
    try {
      await onSaveCloudSettings(form);
      onSaveSosConfig(sos);
      setStatusMsg('Configuración guardada y sincronizada con Firestore.');
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : 'Error al guardar');
    } finally {
      setSaving(false);
    }
  };

  const handleTestSos = async () => {
    setTestingSos(true);
    setStatusMsg(null);
    try {
      onSaveSosConfig(sos);
      const res = await fetch('/api/sos/dispatch', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          message: `🚨 <b>Prueba SOS Libre2Clock Web</b>\nAlerta de prueba configurada correctamente (umbral: ${sos.thresholdMgDl} mg/dL).`,
          glucoseRaw: 65,
          glucoseCalibrated: 65,
          threshold: sos.thresholdMgDl,
          telegramBotToken: sos.telegramBotToken,
          telegramChatId: sos.telegramChatId,
          webhookUrl: sos.webhookUrl
        })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Error enviando prueba SOS');
      setStatusMsg('Alerta SOS de prueba enviada correctamente.');
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : 'Error en prueba SOS');
    } finally {
      setTestingSos(false);
    }
  };

  const handleExportJson = () => {
    const payload = {
      exportedAt: new Date().toISOString(),
      ...settings,
      historicalGlucoseArchive: glucose,
      insulinDoses: doses,
      capillaryReadings: capillaries,
      sensorLogs
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `libre2clock-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleExportCsv = () => {
    const rows = ['timestamp,raw_mg_dl,calibrated_mg_dl,trend_arrow'];
    for (const g of glucose) {
      const ts = g.Timestamp || g.timestamp || g.FactoryTimestamp || '';
      const raw = g.ValueInMgPerDl ?? g.Value ?? g.value ?? '';
      const cal = g.calibratedValue ?? raw;
      const arrow = g.TrendArrow ?? g.trendArrow ?? '';
      rows.push(`${ts},${raw},${cal},${arrow}`);
    }
    const blob = new Blob([rows.join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `libre2clock-glucose-${new Date().toISOString().slice(0, 10)}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <form onSubmit={handleSaveCloud} className="space-y-6">
      {statusMsg && (
        <div className="rounded-2xl border border-cyan-500/40 bg-cyan-500/10 px-4 py-3 text-xs text-cyan-300">
          {statusMsg}
        </div>
      )}

      {/* Calibration & Offsets */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <Sliders className="h-5 w-5 text-cyan-400" />
          <h3 className="text-base font-semibold text-white">Calibración y Offsets (Sync Nube)</h3>
        </div>

        <div className="grid gap-4 sm:grid-cols-3">
          <div>
            <label className="mb-1 block text-xs text-slate-400">Offset Manual Global (mg/dL)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.glucoseOffset ?? 0}
              onChange={(e) => setForm({ ...form, glucoseOffset: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Modo Auto-Offset</label>
            <select
              disabled={isReadOnly}
              value={form.autoRangeOffsetMode ?? 'OFF'}
              onChange={(e) =>
                setForm({ ...form, autoRangeOffsetMode: e.target.value as AutoRangeOffsetMode })
              }
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            >
              <option value="OFF">Manual por rangos (OFF)</option>
              <option value="GLOBAL">Estimación Global</option>
              <option value="BY_RANGE">Estimación por Rango</option>
            </select>
          </div>
          <div className="flex items-end pb-2">
            <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                disabled={isReadOnly}
                checked={Boolean(form.autoAdjustEnabled)}
                onChange={(e) => setForm({ ...form, autoAdjustEnabled: e.target.checked })}
                className="rounded accent-cyan-500"
              />
              Ajuste capilar dinámico (últimas 6h)
            </label>
          </div>
        </div>

        <div className="space-y-2 pt-2">
          <div className="text-xs font-medium text-slate-400">Offsets por Rango de Glucosa</div>
          <div className="grid gap-3 md:grid-cols-3">
            {ranges.map((r, idx) => (
              <div key={idx} className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3 space-y-2">
                <div className="text-xs font-semibold text-cyan-300">
                  {r.min} – {r.max ?? '∞'} mg/dL
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[11px] text-slate-500">Offset (mg/dL)</label>
                    <input
                      type="number"
                      disabled={isReadOnly}
                      value={r.offset}
                      onChange={(e) => updateRange(idx, 'offset', Number(e.target.value))}
                      className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                    />
                  </div>
                  <div>
                    <label className="block text-[11px] text-slate-500">Porcentaje (%)</label>
                    <input
                      type="number"
                      disabled={isReadOnly}
                      value={r.percentage}
                      onChange={(e) => updateRange(idx, 'percentage', Number(e.target.value))}
                      className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                    />
                  </div>
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>

      {/* Insulin & Thresholds */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <Syringe className="h-5 w-5 text-violet-400" />
          <h3 className="text-base font-semibold text-white">Parámetros de Insulina y Umbrales</h3>
        </div>
        <div className="grid gap-4 sm:grid-cols-3">
          <div>
            <label className="mb-1 block text-xs text-slate-400">Duración Rápida (min)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.rapidDurationMins ?? 240}
              onChange={(e) => setForm({ ...form, rapidDurationMins: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Duración Lenta (min)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.slowDurationMins ?? 1440}
              onChange={(e) => setForm({ ...form, slowDurationMins: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Glucosa Objetivo (mg/dL)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.targetGlucose ?? 110}
              onChange={(e) => setForm({ ...form, targetGlucose: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Umbral Hipoglucemia (mg/dL)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.lowGlucoseThreshold ?? 70}
              onChange={(e) => setForm({ ...form, lowGlucoseThreshold: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Umbral Hiperglucemia (mg/dL)</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.highGlucoseThreshold ?? 180}
              onChange={(e) => setForm({ ...form, highGlucoseThreshold: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div className="flex items-end pb-2">
            <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                disabled={isReadOnly}
                checked={form.deductIobForBolus ?? true}
                onChange={(e) => setForm({ ...form, deductIobForBolus: e.target.checked })}
                className="rounded accent-cyan-500"
              />
              Descontar IOB en Calculadora de Bolo
            </label>
          </div>
        </div>
      </div>

      {/* SOS Alerts */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <BellRing className="h-5 w-5 text-rose-400" />
            <h3 className="text-base font-semibold text-white">Alertas SOS (Telegram &amp; Webhook)</h3>
          </div>
          <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-200">
            <input
              type="checkbox"
              checked={sos.enabled}
              onChange={(e) => setSos({ ...sos, enabled: e.target.checked })}
              className="rounded accent-rose-500"
            />
            Activar Alertas SOS Web
          </label>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <div>
            <label className="mb-1 block text-xs text-slate-400">Umbral Crítico SOS (mg/dL)</label>
            <input
              type="number"
              value={sos.thresholdMgDl}
              onChange={(e) => setSos({ ...sos, thresholdMgDl: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Cooldown entre alertas (min)</label>
            <input
              type="number"
              min="5"
              value={sos.cooldownMinutes}
              onChange={(e) => setSos({ ...sos, cooldownMinutes: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Telegram Bot Token</label>
            <input
              type="password"
              value={sos.telegramBotToken}
              onChange={(e) => setSos({ ...sos, telegramBotToken: e.target.value })}
              placeholder="123456:ABC-DEF..."
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Telegram Chat ID</label>
            <input
              value={sos.telegramChatId}
              onChange={(e) => setSos({ ...sos, telegramChatId: e.target.value })}
              placeholder="-100123456789"
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div className="sm:col-span-2">
            <label className="mb-1 block text-xs text-slate-400">Webhook URL (opcional: Make, IFTTT, WhatsApp Bot)</label>
            <input
              value={sos.webhookUrl}
              onChange={(e) => setSos({ ...sos, webhookUrl: e.target.value })}
              placeholder="https://..."
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
        </div>

        <div className="flex flex-wrap justify-between gap-3 pt-2">
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              disabled={testingSos}
              onClick={handleTestSos}
              className="flex items-center gap-2 rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-2 text-xs font-semibold text-rose-300 hover:bg-rose-500/20 disabled:opacity-50"
            >
              <Send className="h-3.5 w-3.5" />
              {testingSos ? 'Enviando prueba...' : 'Probar Alerta SOS'}
            </button>
            <button
              type="button"
              onClick={handleExportJson}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
            >
              <Download className="h-3.5 w-3.5" />
              Backup JSON
            </button>
            <button
              type="button"
              onClick={handleExportCsv}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
            >
              <Download className="h-3.5 w-3.5" />
              Exportar CSV
            </button>
          </div>

          <button
            type="submit"
            disabled={saving}
            className="flex items-center gap-2 rounded-xl bg-cyan-500 px-5 py-2.5 text-sm font-semibold text-slate-950 hover:bg-cyan-400 disabled:opacity-50"
          >
            <Save className="h-4 w-4" />
            {saving ? 'Guardando...' : 'Guardar Configuración'}
          </button>
        </div>
      </div>
    </form>
  );
};
