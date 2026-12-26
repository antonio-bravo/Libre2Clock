import React, { useEffect, useState } from 'react';
import {
  BellRing,
  Clock,
  Copy,
  Download,
  LogOut,
  Plus,
  Save,
  Send,
  Share2,
  Sliders,
  Syringe,
  Trash2,
  Upload,
  Volume2
} from 'lucide-react';
import {
  AutoRangeOffsetMode,
  BolusTimeProfile,
  CapillaryMeasurement,
  CloudSettings,
  FollowerInfo,
  GlucoseMeasurement,
  GlucoseOffsetRange,
  GlucoseUnit,
  InsulinDose,
  SensorLog,
  ShareInviteInfo,
  SosConfig,
  VoiceAlarmConfig
} from '../types';
import { playAlarmBeep, speakGlucoseAlert } from '../lib/voiceAlarm';
import { apiHeaders } from '../lib/glucoseApi';
import { formatGlucose, toDisplayGlucose, toMgDl, unitLabel } from '../lib/unitConverter';
import { Language, useI18n } from '../lib/i18n';

interface Props {
  settings: CloudSettings;
  sosConfig: SosConfig;
  voiceConfig: VoiceAlarmConfig;
  glucose: GlucoseMeasurement[];
  doses: InsulinDose[];
  capillaries: CapillaryMeasurement[];
  sensorLogs: SensorLog[];
  followers: FollowerInfo[];
  shareInvites: ShareInviteInfo[];
  isReadOnly: boolean;
  onSaveCloudSettings: (next: CloudSettings) => Promise<void>;
  onSaveSosConfig: (next: SosConfig) => void;
  onSaveVoiceConfig: (next: VoiceAlarmConfig) => void;
  onGenerateInvite: (multiUse?: boolean) => Promise<string>;
  onRevokeFollower: (uid: string) => Promise<void>;
  onDeleteShareInvite: (code: string) => Promise<void>;
  onRestoreBackup: (payload: Record<string, unknown>) => Promise<void>;
  onForceResyncHistory: () => Promise<void>;
  onWipeIndexedDb: () => Promise<void>;
  userEmail?: string;
  onSignOut: () => Promise<void>;
}

const DEFAULT_RANGES: GlucoseOffsetRange[] = [
  { min: 0, max: 70, offset: 0, percentage: 0 },
  { min: 70, max: 180, offset: 0, percentage: 0 },
  { min: 180, max: null, offset: 0, percentage: 0 }
];

export const SettingsScreen: React.FC<Props> = ({
  settings,
  sosConfig,
  voiceConfig,
  glucose,
  doses,
  capillaries,
  sensorLogs,
  followers,
  shareInvites,
  isReadOnly,
  onSaveCloudSettings,
  onSaveSosConfig,
  onSaveVoiceConfig,
  onGenerateInvite,
  onRevokeFollower,
  onDeleteShareInvite,
  onRestoreBackup,
  onForceResyncHistory,
  onWipeIndexedDb,
  userEmail,
  onSignOut
}) => {
  const { lang, setLang, t } = useI18n();
  const [form, setForm] = useState<CloudSettings>(settings);
  const unit = form.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);
  const [sos, setSos] = useState<SosConfig>(sosConfig);
  const [voice, setVoice] = useState<VoiceAlarmConfig>(voiceConfig);
  const [saving, setSaving] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [testingSos, setTestingSos] = useState(false);
  const [inviteInfo, setInviteInfo] = useState<{ code: string; multiUse: boolean } | null>(null);
  const [generatingInvite, setGeneratingInvite] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [confirmWipeCache, setConfirmWipeCache] = useState(false);
  const [wipingCache, setWipingCache] = useState(false);

  useEffect(() => {
    setForm({
      ...settings,
      glucoseOffsetRanges:
        settings.glucoseOffsetRanges && settings.glucoseOffsetRanges.length > 0
          ? settings.glucoseOffsetRanges
          : DEFAULT_RANGES,
      bolusTimeProfiles: settings.bolusTimeProfiles || []
    });
  }, [settings]);

  const ranges = form.glucoseOffsetRanges || DEFAULT_RANGES;
  const profiles = form.bolusTimeProfiles || [];

  const updateRange = (idx: number, field: 'offset' | 'percentage', val: number) => {
    const next = ranges.map((r, i) => (i === idx ? { ...r, [field]: val } : r));
    setForm({ ...form, glucoseOffsetRanges: next });
  };

  const addProfile = () => {
    const next: BolusTimeProfile = {
      id: crypto.randomUUID(),
      name: `Tramo ${profiles.length + 1}`,
      startTime: '07:00',
      endTime: '13:00',
      isEnabled: true,
      icRatioOverride: null,
      isfOverride: null,
      targetGlucoseOverride: null
    };
    setForm({ ...form, bolusTimeProfiles: [...profiles, next] });
  };

  const updateProfile = (id: string, patch: Partial<BolusTimeProfile>) => {
    setForm({
      ...form,
      bolusTimeProfiles: profiles.map((p) => (p.id === id ? { ...p, ...patch } : p))
    });
  };

  const deleteProfile = (id: string) => {
    setForm({
      ...form,
      bolusTimeProfiles: profiles.filter((p) => p.id !== id)
    });
  };

  const handleSaveCloud = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setStatusMsg(null);
    try {
      await onSaveCloudSettings(form);
      onSaveSosConfig(sos);
      onSaveVoiceConfig(voice);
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
        headers: await apiHeaders(),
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

  const handleGenerateInvite = async (multiUse: boolean = false) => {
    setGeneratingInvite(true);
    setStatusMsg(null);
    try {
      const code = await onGenerateInvite(multiUse);
      setInviteInfo({ code, multiUse });
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : 'Error generando código');
    } finally {
      setGeneratingInvite(false);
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

  const handleImportJson = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setRestoring(true);
    setStatusMsg(null);
    try {
      const text = await file.text();
      const parsed = JSON.parse(text) as Record<string, unknown>;
      await onRestoreBackup(parsed);
      setStatusMsg('Backup JSON restaurado y sincronizado en Firestore correctamente.');
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : 'Error al importar el archivo JSON');
    } finally {
      setRestoring(false);
      e.target.value = '';
    }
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

  const handleExportInsulinCsv = () => {
    const rows = ['timestamp,type,units,duration_minutes,carbs_g'];
    for (const d of doses) {
      if (d.isDeleted) continue;
      rows.push(`${d.timestamp},${d.type},${d.units},${d.durationMinutes},${d.carbs ?? ''}`);
    }
    const blob = new Blob([rows.join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `libre2clock-insulin-${new Date().toISOString().slice(0, 10)}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleExportCapillaryCsv = () => {
    const rows = ['timestamp,capillary_mg_dl,sensor_mg_dl,delta,sensor_sn'];
    for (const c of capillaries) {
      if (c.isDeleted) continue;
      rows.push(
        `${c.timestamp},${c.value},${c.sensorValue ?? ''},${c.delta ?? ''},${c.sensorSerialNumber ?? ''}`
      );
    }
    const blob = new Blob([rows.join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `libre2clock-capillary-${new Date().toISOString().slice(0, 10)}.csv`;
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

      {/* Calibration, Units & Offsets */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <Sliders className="h-5 w-5 text-cyan-400" />
          <h3 className="text-base font-semibold text-white">
            {t('Unidades, Idioma, Calibración y Offsets (Sync Nube)', 'Units, Language, Calibration & Offsets (Cloud Sync)')}
          </h3>
        </div>

        <div className="grid gap-4 sm:grid-cols-5">
          <div>
            <label className="mb-1 block text-xs text-slate-400">{t('Idioma', 'Language')}</label>
            <select
              value={lang}
              onChange={(e) => setLang(e.target.value as Language)}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            >
              <option value="es">Español</option>
              <option value="en">English</option>
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">{t('Unidad de Glucosa', 'Glucose Unit')}</label>
            <select
              disabled={isReadOnly}
              value={form.glucoseUnit ?? 'MG_DL'}
              onChange={(e) => setForm({ ...form, glucoseUnit: e.target.value as GlucoseUnit })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            >
              <option value="MG_DL">mg/dL</option>
              <option value="MMOL_L">mmol/L</option>
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              {t('Offset Manual Global', 'Global Manual Offset')} ({uLabel})
            </label>
            <input
              type="number"
              step={unit === 'MMOL_L' ? '0.1' : '1'}
              disabled={isReadOnly}
              value={toDisplayGlucose(form.glucoseOffset ?? 0, unit)}
              onChange={(e) => setForm({ ...form, glucoseOffset: toMgDl(Number(e.target.value), unit) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
            {unit === 'MMOL_L' && (
              <div className="mt-1 text-[10px] text-slate-500">≈ {form.glucoseOffset ?? 0} mg/dL</div>
            )}
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">{t('Modo Auto-Offset', 'Auto-Offset Mode')}</label>
            <select
              disabled={isReadOnly}
              value={form.autoRangeOffsetMode ?? 'OFF'}
              onChange={(e) =>
                setForm({ ...form, autoRangeOffsetMode: e.target.value as AutoRangeOffsetMode })
              }
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            >
              <option value="OFF">{t('Manual por rangos (OFF)', 'Manual by ranges (OFF)')}</option>
              <option value="GLOBAL">{t('Estimación Global', 'Global Estimation')}</option>
              <option value="BY_RANGE">{t('Estimación por Rango', 'By Range Estimation')}</option>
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
              {t('Ajuste capilar dinámico (6h)', 'Dynamic capillary adjust (6h)')}
            </label>
          </div>
        </div>

        <div className="space-y-2 pt-2">
          <div className="text-xs font-medium text-slate-400">
            {t('Offsets por Rango de Glucosa', 'Offsets by Glucose Range')}
          </div>
          <div className="grid gap-3 md:grid-cols-3">
            {ranges.map((r, idx) => (
              <div key={idx} className="rounded-2xl border border-slate-800 bg-slate-950/70 p-3 space-y-2">
                <div className="text-xs font-semibold text-cyan-300">
                  {r.min === 0 ? '0' : formatGlucose(r.min, unit)} – {r.max ? formatGlucose(r.max, unit) : '∞'} {uLabel}
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[11px] text-slate-500">Offset ({uLabel})</label>
                    <input
                      type="number"
                      step={unit === 'MMOL_L' ? '0.1' : '1'}
                      disabled={isReadOnly}
                      value={toDisplayGlucose(r.offset, unit)}
                      onChange={(e) => updateRange(idx, 'offset', toMgDl(Number(e.target.value), unit))}
                      className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                    />
                  </div>
                  <div>
                    <label className="block text-[11px] text-slate-500">{t('Porcentaje (%)', 'Percentage (%)')}</label>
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

      {/* Insulin, Thresholds & Time Profiles */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <Syringe className="h-5 w-5 text-violet-400" />
          <h3 className="text-base font-semibold text-white">
            {t('Parámetros de Insulina y Umbrales', 'Insulin Parameters & Thresholds')}
          </h3>
        </div>
        <div className="grid gap-4 sm:grid-cols-3">
          <div>
            <label className="mb-1 block text-xs text-slate-400">{t('Duración Rápida (min)', 'Rapid Duration (min)')}</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.rapidDurationMins ?? 240}
              onChange={(e) => setForm({ ...form, rapidDurationMins: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">{t('Duración Lenta (min)', 'Slow Duration (min)')}</label>
            <input
              type="number"
              disabled={isReadOnly}
              value={form.slowDurationMins ?? 1440}
              onChange={(e) => setForm({ ...form, slowDurationMins: Number(e.target.value) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              {t('Glucosa Objetivo', 'Target Glucose')} ({uLabel})
            </label>
            <input
              type="number"
              step={unit === 'MMOL_L' ? '0.1' : '1'}
              disabled={isReadOnly}
              value={toDisplayGlucose(form.targetGlucose ?? 110, unit)}
              onChange={(e) => setForm({ ...form, targetGlucose: toMgDl(Number(e.target.value), unit) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
            {unit === 'MMOL_L' && (
              <div className="mt-1 text-[10px] text-slate-500">≈ {form.targetGlucose ?? 110} mg/dL</div>
            )}
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              {t('Umbral Hipoglucemia', 'Hypoglycemia Threshold')} ({uLabel})
            </label>
            <input
              type="number"
              step={unit === 'MMOL_L' ? '0.1' : '1'}
              disabled={isReadOnly}
              value={toDisplayGlucose(form.lowGlucoseThreshold ?? 70, unit)}
              onChange={(e) => setForm({ ...form, lowGlucoseThreshold: toMgDl(Number(e.target.value), unit) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
            {unit === 'MMOL_L' && (
              <div className="mt-1 text-[10px] text-slate-500">≈ {form.lowGlucoseThreshold ?? 70} mg/dL</div>
            )}
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              {t('Umbral Hiperglucemia', 'Hyperglycemia Threshold')} ({uLabel})
            </label>
            <input
              type="number"
              step={unit === 'MMOL_L' ? '0.1' : '1'}
              disabled={isReadOnly}
              value={toDisplayGlucose(form.highGlucoseThreshold ?? 180, unit)}
              onChange={(e) => setForm({ ...form, highGlucoseThreshold: toMgDl(Number(e.target.value), unit) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
            {unit === 'MMOL_L' && (
              <div className="mt-1 text-[10px] text-slate-500">≈ {form.highGlucoseThreshold ?? 180} mg/dL</div>
            )}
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

        {/* Bolus Time Profiles */}
        <div className="pt-3 border-t border-slate-800 space-y-3">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2 text-sm font-semibold text-amber-300">
              <Clock className="h-4 w-4" />
              <span>Perfiles Horarios de Bolo (I:C / FS por tramo)</span>
            </div>
            {!isReadOnly && (
              <button
                type="button"
                onClick={addProfile}
                className="flex items-center gap-1 rounded-lg bg-slate-800 px-3 py-1.5 text-xs text-white hover:bg-slate-700"
              >
                <Plus className="h-3.5 w-3.5" /> Añadir Tramo
              </button>
            )}
          </div>

          {profiles.map((p) => (
            <div
              key={p.id}
              className="grid gap-2 rounded-2xl border border-slate-800 bg-slate-950/70 p-3 sm:grid-cols-7 sm:items-end"
            >
              <div>
                <label className="block text-[10px] text-slate-500">Nombre</label>
                <input
                  disabled={isReadOnly}
                  value={p.name}
                  onChange={(e) => updateProfile(p.id, { name: e.target.value })}
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div>
                <label className="block text-[10px] text-slate-500">Inicio</label>
                <input
                  type="time"
                  disabled={isReadOnly}
                  value={p.startTime}
                  onChange={(e) => updateProfile(p.id, { startTime: e.target.value })}
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div>
                <label className="block text-[10px] text-slate-500">Fin</label>
                <input
                  type="time"
                  disabled={isReadOnly}
                  value={p.endTime}
                  onChange={(e) => updateProfile(p.id, { endTime: e.target.value })}
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div>
                <label className="block text-[10px] text-slate-500">Ratio I:C</label>
                <input
                  type="number"
                  step="0.5"
                  disabled={isReadOnly}
                  value={p.icRatioOverride ?? ''}
                  placeholder="Auto"
                  onChange={(e) =>
                    updateProfile(p.id, {
                      icRatioOverride: e.target.value ? Number(e.target.value) : null
                    })
                  }
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div>
                <label className="block text-[10px] text-slate-500">FS / ISF ({uLabel})</label>
                <input
                  type="number"
                  step={unit === 'MMOL_L' ? '0.1' : '1'}
                  disabled={isReadOnly}
                  value={p.isfOverride !== null && p.isfOverride !== undefined ? toDisplayGlucose(p.isfOverride, unit) : ''}
                  placeholder="Auto"
                  onChange={(e) =>
                    updateProfile(p.id, {
                      isfOverride: e.target.value !== '' ? toMgDl(Number(e.target.value), unit) : null
                    })
                  }
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div>
                <label className="block text-[10px] text-slate-500">{t('Objetivo', 'Target')} ({uLabel})</label>
                <input
                  type="number"
                  step={unit === 'MMOL_L' ? '0.1' : '1'}
                  disabled={isReadOnly}
                  value={p.targetGlucoseOverride !== null && p.targetGlucoseOverride !== undefined ? toDisplayGlucose(p.targetGlucoseOverride, unit) : ''}
                  placeholder="Auto"
                  onChange={(e) =>
                    updateProfile(p.id, {
                      targetGlucoseOverride: e.target.value !== '' ? toMgDl(Number(e.target.value), unit) : null
                    })
                  }
                  className="w-full rounded-lg border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-white"
                />
              </div>
              <div className="flex items-center justify-between gap-2 pb-1">
                <label className="flex items-center gap-1 text-[11px] text-slate-300">
                  <input
                    type="checkbox"
                    disabled={isReadOnly}
                    checked={p.isEnabled}
                    onChange={(e) => updateProfile(p.id, { isEnabled: e.target.checked })}
                    className="accent-amber-400"
                  />
                  Activo
                </label>
                {!isReadOnly && (
                  <button
                    type="button"
                    onClick={() => deleteProfile(p.id)}
                    className="rounded p-1 text-slate-500 hover:text-rose-400"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      </div>

      {/* Browser Sound Alarm & TTS */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <Volume2 className="h-5 w-5 text-emerald-400" />
          <h3 className="text-base font-semibold text-white">Alarma Sonora y Lectura por Voz (Navegador)</h3>
        </div>
        <div className="grid gap-4 sm:grid-cols-3 sm:items-center">
          <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
            <input
              type="checkbox"
              checked={voice.soundEnabled}
              onChange={(e) => setVoice({ ...voice, soundEnabled: e.target.checked })}
              className="rounded accent-emerald-500"
            />
            Alarma sonora en hipo/hiperglucemia
          </label>
          <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
            <input
              type="checkbox"
              checked={voice.ttsEnabled}
              onChange={(e) => setVoice({ ...voice, ttsEnabled: e.target.checked })}
              className="rounded accent-emerald-500"
            />
            Lectura por voz (TTS) en español
          </label>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                playAlarmBeep(true);
                speakGlucoseAlert(65, true, form.glucoseUnit ?? 'MG_DL');
              }}
              className="rounded-xl border border-emerald-500/40 bg-emerald-500/10 px-3 py-1.5 text-xs font-semibold text-emerald-300 hover:bg-emerald-500/20"
            >
              Probar Alarma y Voz
            </button>
          </div>
        </div>
      </div>

      {/* Share & Followers */}
      {!isReadOnly && (
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Share2 className="h-5 w-5 text-cyan-400" />
              <h3 className="text-base font-semibold text-white">Compartir con Cuidadores / Seguidores</h3>
            </div>
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                disabled={generatingInvite}
                onClick={() => handleGenerateInvite(false)}
                className="rounded-xl bg-slate-800 px-3 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-700"
              >
                {generatingInvite ? 'Generando...' : 'Código 1 Uso'}
              </button>
              <button
                type="button"
                disabled={generatingInvite}
                onClick={() => handleGenerateInvite(true)}
                className="rounded-xl bg-cyan-500/15 border border-cyan-500/40 px-3 py-1.5 text-xs font-semibold text-cyan-300 hover:bg-cyan-500/25"
              >
                {generatingInvite ? 'Generando...' : 'Código Multiuso (Solo Lectura)'}
              </button>
            </div>
          </div>

          {inviteInfo && (
            <div className="space-y-2 rounded-xl border border-cyan-500/40 bg-cyan-500/10 px-4 py-3">
              <div className="flex items-center justify-between">
                <span className="text-xs text-cyan-200">
                  {inviteInfo.multiUse ? 'Código multiuso (solo lectura):' : 'Código de un solo uso:'}{' '}
                  <b className="ml-1 font-mono text-base text-white">{inviteInfo.code}</b>
                </span>
                <button
                  type="button"
                  onClick={() => navigator.clipboard.writeText(inviteInfo.code)}
                  className="flex items-center gap-1 text-xs text-cyan-300 hover:underline"
                >
                  <Copy className="h-3.5 w-3.5" /> Copiar código
                </button>
              </div>
              {inviteInfo.multiUse && (
                <div className="flex items-center justify-between border-t border-cyan-500/20 pt-2 text-[11px] text-slate-300">
                  <span className="truncate pr-2">
                    URL directa: {window.location.origin}/?code={inviteInfo.code}
                  </span>
                  <button
                    type="button"
                    onClick={() =>
                      navigator.clipboard.writeText(`${window.location.origin}/?code=${inviteInfo.code}`)
                    }
                    className="shrink-0 text-cyan-300 hover:underline"
                  >
                    Copiar URL
                  </button>
                </div>
              )}
            </div>
          )}

          {followers.length > 0 ? (
            <div className="divide-y divide-slate-800">
              {followers.map((f) => (
                <div key={f.uid} className="flex items-center justify-between py-2 text-xs">
                  <div>
                    <div className="font-semibold text-white">{f.displayName || 'Seguidor'}</div>
                    <div className="text-slate-400">{f.email || f.uid}</div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onRevokeFollower(f.uid)}
                    className="rounded-lg border border-rose-500/40 px-2.5 py-1 text-rose-300 hover:bg-rose-500/15"
                  >
                    Revocar
                  </button>
                </div>
              ))}
            </div>
          ) : (
            <div className="text-xs text-slate-500">No hay seguidores conectados actualmente.</div>
          )}

          {shareInvites.length > 0 && (
            <div className="border-t border-slate-800 pt-3">
              <div className="mb-2 text-xs font-semibold text-slate-300">
                Códigos de invitación creados ({shareInvites.length})
              </div>
              <div className="divide-y divide-slate-800/70">
                {shareInvites.map((inv) => (
                  <div key={inv.code} className="flex flex-wrap items-center justify-between gap-2 py-2 text-xs">
                    <div className="flex items-center gap-2">
                      <span className="font-mono font-bold text-white">{inv.code}</span>
                      <span
                        className={`rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                          inv.multiUse
                            ? 'bg-cyan-500/15 text-cyan-300'
                            : 'bg-slate-800 text-slate-300'
                        }`}
                      >
                        {inv.multiUse ? 'Multiuso' : inv.isUsed ? 'Usado' : '1 Uso'}
                      </span>
                      {(inv.label || inv.patientName) && (
                        <span className="text-slate-400">{inv.label || inv.patientName}</span>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => onDeleteShareInvite(inv.code)}
                      className="rounded-lg border border-rose-500/40 px-2.5 py-1 text-rose-300 hover:bg-rose-500/15"
                    >
                      Eliminar
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {/* SOS Alerts & Backup/Restore */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5 space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <BellRing className="h-5 w-5 text-rose-400" />
            <h3 className="text-base font-semibold text-white">Alertas SOS y Copia de Seguridad</h3>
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
            <label className="mb-1 block text-xs text-slate-400">
              {t('Umbral Crítico SOS', 'SOS Critical Threshold')} ({uLabel})
            </label>
            <input
              type="number"
              step={unit === 'MMOL_L' ? '0.1' : '1'}
              value={toDisplayGlucose(sos.thresholdMgDl, unit)}
              onChange={(e) => setSos({ ...sos, thresholdMgDl: toMgDl(Number(e.target.value), unit) })}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
            />
            {unit === 'MMOL_L' && (
              <div className="mt-1 text-[10px] text-slate-500">≈ {sos.thresholdMgDl} mg/dL</div>
            )}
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
          <div className="sm:col-span-2">
            <label className="flex cursor-pointer items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={Boolean(sos.includeLocation)}
                onChange={(e) => setSos({ ...sos, includeLocation: e.target.checked })}
                className="rounded accent-rose-500"
              />
              Adjuntar enlace de ubicación GPS (Google Maps) en la alerta SOS
            </label>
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
            {!isReadOnly && (
              <label className="flex cursor-pointer items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800">
                <Upload className="h-3.5 w-3.5" />
                {restoring ? 'Restaurando...' : 'Restaurar JSON'}
                <input type="file" accept=".json" onChange={handleImportJson} className="hidden" />
              </label>
            )}
            <button
              type="button"
              onClick={handleExportCsv}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
            >
              <Download className="h-3.5 w-3.5" />
              CSV Glucosa
            </button>
            <button
              type="button"
              onClick={handleExportInsulinCsv}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
            >
              <Download className="h-3.5 w-3.5" />
              CSV Insulina
            </button>
            <button
              type="button"
              onClick={handleExportCapillaryCsv}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
            >
              <Download className="h-3.5 w-3.5" />
              CSV Capilares
            </button>
            <button
              type="button"
              onClick={async () => {
                await onForceResyncHistory();
                setStatusMsg('Caché local limpiada. Descargando historial completo desde Firestore...');
              }}
              className="flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-cyan-300 hover:bg-slate-800"
            >
              Resincronizar caché 90d
            </button>
            <button
              type="button"
              onClick={() => setConfirmWipeCache(true)}
              className="flex items-center gap-1.5 rounded-xl border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs font-medium text-amber-300 hover:bg-amber-500/20"
            >
              <Trash2 className="h-3.5 w-3.5" />
              Borrar IndexedDB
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

      {/* Account & Sign Out */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="text-xs">
          <div className="text-slate-400">Sesión iniciada con Google</div>
          <div className="mt-0.5 font-semibold text-white">{userEmail || 'Usuario autenticado'}</div>
        </div>
        <button
          type="button"
          onClick={onSignOut}
          className="flex items-center gap-2 rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-2 text-xs font-semibold text-rose-300 hover:bg-rose-500/20"
        >
          <LogOut className="h-4 w-4" />
          Cerrar sesión
        </button>
      </div>

      {confirmWipeCache && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/80 p-4 backdrop-blur-sm">
          <div className="w-full max-w-md rounded-2xl border border-amber-500/30 bg-slate-900 p-6 shadow-2xl">
            <div className="flex items-center gap-2.5 text-amber-300">
              <Trash2 className="h-5 w-5" />
              <h3 className="text-base font-semibold text-white">
                Borrar caché IndexedDB del navegador
              </h3>
            </div>
            <p className="mt-3 text-xs leading-relaxed text-slate-300">
              Se eliminará por completo la base de datos local (<code className="text-amber-300">libre2clock_history_cache</code>) de este navegador y se volverá a descargar el historial completo de los últimos 90 días desde Firestore.
            </p>
            <p className="mt-2 text-xs text-slate-400">
              No se borra ningún dato de tu cuenta ni de Firestore.
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                disabled={wipingCache}
                onClick={() => setConfirmWipeCache(false)}
                className="rounded-xl border border-slate-700 bg-slate-800 px-4 py-2 text-xs font-medium text-slate-200 hover:bg-slate-700 disabled:opacity-50"
              >
                Cancelar
              </button>
              <button
                type="button"
                disabled={wipingCache}
                onClick={async () => {
                  setWipingCache(true);
                  try {
                    await onWipeIndexedDb();
                    setStatusMsg(
                      'Base de datos IndexedDB eliminada. Descargando historial completo de 90 días desde Firestore...'
                    );
                  } finally {
                    setWipingCache(false);
                    setConfirmWipeCache(false);
                  }
                }}
                className="rounded-xl bg-amber-500 px-4 py-2 text-xs font-semibold text-slate-950 hover:bg-amber-400 disabled:opacity-50"
              >
                {wipingCache ? 'Borrando...' : 'Sí, borrar y descargar'}
              </button>
            </div>
          </div>
        </div>
      )}
    </form>
  );
};
