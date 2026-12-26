import React, { useMemo, useRef, useState } from 'react';
import { AlertTriangle, Calculator, Clock, Pencil, Plus, Save, Syringe, Trash2, X } from 'lucide-react';
import { CloudSettings, InsulinDose, InsulinType } from '../types';
import {
  calculateAverageDailyTDI,
  calculateBolusSuggestion,
  calculateDoseIOB,
  calculateTotalIOB
} from '../lib/insulinProcessor';
import { formatDateTime, toDateTimeLocalValue } from '../lib/dateFormat';
import { formatGlucose, formatIsf, unitLabel } from '../lib/unitConverter';
import { useI18n } from '../lib/i18n';

interface Props {
  doses: InsulinDose[];
  settings: CloudSettings;
  currentRawGlucose: number;
  currentCalGlucose: number;
  isGlucoseStale?: boolean;
  isReadOnly: boolean;
  onAddDose: (dose: Omit<InsulinDose, 'id' | 'updatedAtMs'>) => Promise<void>;
  onUpdateDose: (dose: InsulinDose) => Promise<void>;
  onDeleteDose: (dose: InsulinDose) => Promise<void>;
}

export const InsulinHub: React.FC<Props> = ({
  doses,
  settings,
  currentRawGlucose,
  currentCalGlucose,
  isGlucoseStale = false,
  isReadOnly,
  onAddDose,
  onUpdateDose,
  onDeleteDose
}) => {
  const { t } = useI18n();
  const unit = settings.glucoseUnit ?? 'MG_DL';
  const uLabel = unitLabel(unit);

  const [editingDose, setEditingDose] = useState<InsulinDose | null>(null);
  const [units, setUnits] = useState('2.0');
  const [carbs, setCarbs] = useState('');
  const [type, setType] = useState<InsulinType>('RAPID');
  const [dateTime, setDateTime] = useState(() => toDateTimeLocalValue());
  const [saving, setSaving] = useState(false);
  const formRef = useRef<HTMLDivElement>(null);

  // Bolus Helper inputs
  const [calcCarbs, setCalcCarbs] = useState('40');

  const rapidIob = useMemo(() => calculateTotalIOB(doses, 'RAPID'), [doses]);
  const slowIob = useMemo(() => calculateTotalIOB(doses, 'SLOW'), [doses]);
  const avgTdi7 = useMemo(() => calculateAverageDailyTDI(doses, 7), [doses]);
  const avgTdi30 = useMemo(() => calculateAverageDailyTDI(doses, 30), [doses]);

  const targetGlucose = settings.targetGlucose ?? 80;
  const icRule = settings.icRuleConstant ?? 450;
  const isfRule = settings.isfRuleConstant ?? 1800;
  const deductIob = settings.deductIobForBolus ?? false;
  const tdiDays = settings.tdiCalculationDays ?? 30;
  const effectiveRawGlucose = isGlucoseStale ? 0 : currentRawGlucose;
  const effectiveCalGlucose = isGlucoseStale ? 0 : currentCalGlucose;

  const bolusRaw = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: effectiveRawGlucose,
        carbsGrams: Number(calcCarbs) || 0,
        targetGlucose,
        activeRapidIob: rapidIob,
        deductIob,
        icRuleConstant: icRule,
        isfRuleConstant: isfRule,
        doses,
        tdiCalculationDays: tdiDays,
        manualTdi: settings.manualTdi,
        manualIsf: settings.manualIsf,
        bolusTimeProfiles: settings.bolusTimeProfiles
      }),
    [effectiveRawGlucose, calcCarbs, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const bolusCal = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: effectiveCalGlucose,
        carbsGrams: Number(calcCarbs) || 0,
        targetGlucose,
        activeRapidIob: rapidIob,
        deductIob,
        icRuleConstant: icRule,
        isfRuleConstant: isfRule,
        doses,
        tdiCalculationDays: tdiDays,
        manualTdi: settings.manualTdi,
        manualIsf: settings.manualIsf,
        bolusTimeProfiles: settings.bolusTimeProfiles
      }),
    [effectiveCalGlucose, calcCarbs, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const resetForm = () => {
    setEditingDose(null);
    setUnits('2.0');
    setCarbs('');
    setType('RAPID');
    setDateTime(toDateTimeLocalValue());
  };

  const startEdit = (dose: InsulinDose) => {
    setEditingDose(dose);
    setType(dose.type);
    setUnits(String(dose.units));
    setCarbs(dose.carbs !== null && dose.carbs !== undefined ? String(dose.carbs) : '');
    setDateTime(toDateTimeLocalValue(dose.timestamp) || toDateTimeLocalValue());
    formRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const numUnits = Number(units);
    if (!numUnits || numUnits <= 0) return;

    const parsedDate = dateTime ? new Date(dateTime) : new Date();
    const isoTimestamp = Number.isNaN(parsedDate.getTime())
      ? new Date().toISOString()
      : parsedDate.toISOString();

    setSaving(true);
    try {
      const durationMinutes =
        type === 'RAPID' ? (settings.rapidDurationMins ?? 240) : (settings.slowDurationMins ?? 1440);

      if (editingDose) {
        await onUpdateDose({
          ...editingDose,
          units: numUnits,
          type,
          durationMinutes:
            editingDose.type === type ? editingDose.durationMinutes : durationMinutes,
          carbs: carbs !== '' ? Number(carbs) : null,
          timestamp: isoTimestamp,
          isDeleted: false
        });
        resetForm();
      } else {
        await onAddDose({
          units: numUnits,
          type,
          durationMinutes,
          carbs: carbs !== '' ? Number(carbs) : null,
          timestamp: isoTimestamp,
          isDeleted: false
        });
        setCarbs('');
        setDateTime(toDateTimeLocalValue());
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      {/* IOB & TDI Summary */}
      <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
        <div className="rounded-2xl border border-cyan-500/30 bg-slate-900/80 p-4">
          <div className="text-xs text-cyan-400">{t('IOB Rápida Activa', 'Active Rapid IOB')}</div>
          <div className="mt-1 text-2xl font-bold text-white">{rapidIob.toFixed(2)} U</div>
          <div className="mt-1 text-[11px] text-slate-500">
            {t('Curva de decaimiento 4 fases', '4-stage decay curve')}
          </div>
        </div>
        <div className="rounded-2xl border border-violet-500/30 bg-slate-900/80 p-4">
          <div className="text-xs text-violet-400">{t('IOB Lenta Activa', 'Active Slow IOB')}</div>
          <div className="mt-1 text-2xl font-bold text-white">{slowIob.toFixed(1)} U</div>
          <div className="mt-1 text-[11px] text-slate-500">{t('Decaimiento lineal', 'Linear decay')}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/80 p-4">
          <div className="text-xs text-slate-400">{t('Media Diaria (7d)', 'Daily Average (7d)')}</div>
          <div className="mt-1 text-2xl font-bold text-white">
            {avgTdi7.toFixed(1)} {t('U/día', 'U/day')}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            30d: {avgTdi30.toFixed(1)} {t('U/día', 'U/day')}
          </div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/80 p-4">
          <div className="text-xs text-slate-400">{t('Ratio I:C / FS', 'I:C Ratio / ISF')}</div>
          <div className="mt-1 text-2xl font-bold text-amber-400">
            1:{bolusCal.icRatio.toFixed(1)} / {formatIsf(bolusCal.isf, unit)}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            {t('Reglas', 'Rules')} {icRule} / {isfRule} ({uLabel})
          </div>
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* Bolus Calculator */}
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Calculator className="h-5 w-5 text-amber-400" />
              <h3 className="text-base font-semibold text-white">
                {t('Calculadora de Bolo', 'Bolus Calculator')}
              </h3>
            </div>
            {bolusCal.activeProfileName && (
              <span className="rounded-full bg-amber-500/15 px-2.5 py-0.5 text-[11px] font-semibold text-amber-300">
                {t('Perfil', 'Profile')}: {bolusCal.activeProfileName}
              </span>
            )}
          </div>

          <div className="mb-4">
            <label className="mb-1 block text-xs text-slate-400">
              {t('Carbohidratos a ingerir (g)', 'Carbohydrates to eat (g)')}
            </label>
            <input
              type="number"
              min="0"
              step="1"
              value={calcCarbs}
              onChange={(e) => setCalcCarbs(e.target.value)}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>

          {isGlucoseStale && (
            <div className="mb-3 flex items-center gap-2 rounded-xl border border-rose-500/40 bg-rose-500/10 p-3 text-xs text-rose-300">
              <AlertTriangle className="h-4 w-4 shrink-0" />
              <span>
                {t(
                  'La última lectura del sensor tiene más de 15 minutos y no se usa para calcular la corrección por seguridad.',
                  'Last sensor reading is older than 15 minutes and is excluded from correction math for safety.'
                )}
              </span>
            </div>
          )}

          {!bolusRaw.hasValidParams && (
            <div className="mb-3 flex items-center gap-2 rounded-xl border border-rose-500/40 bg-rose-500/10 p-3 text-xs text-rose-300">
              <AlertTriangle className="h-4 w-4 shrink-0" />
              <span>
                {t(
                  'Historial de insulina insuficiente (TDI = 0). Introduce un TDI manual, ISF manual o perfil horario para sugerir dosis.',
                  'Insufficient insulin history (TDI = 0). Enter a manual TDI, manual ISF, or time profile to suggest doses.'
                )}
              </span>
            </div>
          )}

          {bolusCal.basalExpiringWarning && (
            <div className="mb-4 flex items-center gap-2 rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-xs text-amber-300">
              <AlertTriangle className="h-4 w-4 shrink-0" />
              <span>
                {t(
                  'Basal próxima a expirar (<2h): se aplica ajuste +20% en el bolo sugerido.',
                  'Basal expiring soon (<2h): +20% adjustment applied to suggested bolus.'
                )}
              </span>
            </div>
          )}

          <div className="grid grid-cols-2 gap-3">
            <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
              <div className="text-xs text-slate-400">
                {t('Con Glucosa Real', 'With Raw Glucose')} ({isGlucoseStale ? '--' : formatGlucose(currentRawGlucose, unit)} {uLabel})
              </div>
              <div className="mt-1 text-3xl font-bold text-slate-200">
                {bolusRaw.hasValidParams ? `${bolusRaw.suggestedTotal.toFixed(2)} U` : '--'}
              </div>
              <div className="mt-2 space-y-0.5 text-[11px] text-slate-500">
                <div>{t('Comida', 'Carbs')}: +{bolusRaw.carbBolus.toFixed(2)} U</div>
                <div>{t('Corrección', 'Correction')}: {bolusRaw.correctionBolus >= 0 ? '+' : ''}{bolusRaw.correctionBolus.toFixed(2)} U</div>
                <div>{t('IOB restada', 'IOB deducted')}: -{bolusRaw.iobDeducted.toFixed(2)} U</div>
              </div>
            </div>
            <div className="rounded-2xl border border-cyan-500/40 bg-cyan-950/20 p-4">
              <div className="text-xs text-cyan-300">
                {t('Con Calibrada', 'With Calibrated')} ({isGlucoseStale ? '--' : formatGlucose(currentCalGlucose, unit)} {uLabel})
              </div>
              <div className="mt-1 text-3xl font-bold text-cyan-400">
                {bolusCal.hasValidParams ? `${bolusCal.suggestedTotal.toFixed(2)} U` : '--'}
              </div>
              <div className="mt-2 space-y-0.5 text-[11px] text-slate-400">
                <div>{t('Comida', 'Carbs')}: +{bolusCal.carbBolus.toFixed(2)} U</div>
                <div>{t('Corrección', 'Correction')}: {bolusCal.correctionBolus >= 0 ? '+' : ''}{bolusCal.correctionBolus.toFixed(2)} U</div>
                <div>{t('IOB restada', 'IOB deducted')}: -{bolusCal.iobDeducted.toFixed(2)} U</div>
              </div>
            </div>
          </div>
        </div>

        {/* Add / Edit Dose Form */}
        <div
          ref={formRef}
          className={`rounded-3xl border bg-slate-900/70 p-5 ${
            editingDose ? 'border-amber-500/50' : 'border-slate-800'
          }`}
        >
          <div className="mb-4 flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Syringe className={`h-5 w-5 ${editingDose ? 'text-amber-400' : 'text-cyan-400'}`} />
              <h3 className="text-base font-semibold text-white">
                {editingDose
                  ? t('Modificar Dosis de Insulina', 'Edit Insulin Dose')
                  : t('Registrar Dosis de Insulina', 'Log Insulin Dose')}
              </h3>
            </div>
            {editingDose && (
              <button
                type="button"
                onClick={resetForm}
                className="flex items-center gap-1 rounded-lg border border-slate-700 bg-slate-800 px-2.5 py-1 text-xs text-slate-300 hover:bg-slate-700"
              >
                <X className="h-3.5 w-3.5" />
                {t('Cancelar', 'Cancel')}
              </button>
            )}
          </div>

          {isReadOnly ? (
            <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4 text-xs text-slate-400">
              {t(
                'Estás en modo Seguidor (solo lectura). No puedes registrar ni modificar dosis en la cuenta del paciente.',
                'You are in Follower mode (read-only). You cannot log or edit doses on the patient account.'
              )}
            </div>
          ) : (
            <form onSubmit={handleSubmit} className="space-y-4">
              <div className="grid grid-cols-2 gap-2 rounded-xl bg-slate-950 p-1">
                <button
                  type="button"
                  onClick={() => setType('RAPID')}
                  className={`rounded-lg py-2 text-xs font-semibold transition ${
                    type === 'RAPID' ? 'bg-cyan-500 text-slate-950' : 'text-slate-400 hover:text-white'
                  }`}
                >
                  {t('Rápida', 'Rapid')} ({settings.rapidDurationMins ?? 240}m)
                </button>
                <button
                  type="button"
                  onClick={() => setType('SLOW')}
                  className={`rounded-lg py-2 text-xs font-semibold transition ${
                    type === 'SLOW' ? 'bg-violet-500 text-white' : 'text-slate-400 hover:text-white'
                  }`}
                >
                  {t('Lenta', 'Slow')} ({Math.round((settings.slowDurationMins ?? 1440) / 60)}h)
                </button>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-slate-400">{t('Unidades (U)', 'Units (U)')}</label>
                  <input
                    type="number"
                    step="0.5"
                    min="0.5"
                    required
                    value={units}
                    onChange={(e) => setUnits(e.target.value)}
                    className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-slate-400">
                    {t('Carbohidratos (g, opcional)', 'Carbohydrates (g, optional)')}
                  </label>
                  <input
                    type="number"
                    step="1"
                    min="0"
                    value={carbs}
                    onChange={(e) => setCarbs(e.target.value)}
                    placeholder={t('Ej: 45', 'e.g. 45')}
                    className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
                  />
                </div>
              </div>

              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label className="flex items-center gap-1.5 text-xs text-slate-400">
                    <Clock className="h-3.5 w-3.5" />
                    {t('Fecha y Hora de Inyección', 'Injection Date & Time')}
                  </label>
                  <button
                    type="button"
                    onClick={() => setDateTime(toDateTimeLocalValue())}
                    className="text-[11px] font-medium text-cyan-400 hover:text-cyan-300"
                  >
                    {t('Usar hora actual', 'Use current time')}
                  </button>
                </div>
                <input
                  type="datetime-local"
                  required
                  value={dateTime}
                  onChange={(e) => setDateTime(e.target.value)}
                  className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
                />
              </div>

              <button
                type="submit"
                disabled={saving}
                className={`flex w-full items-center justify-center gap-2 rounded-xl py-2.5 text-sm font-semibold disabled:opacity-50 ${
                  editingDose
                    ? 'bg-amber-500 text-slate-950 hover:bg-amber-400'
                    : 'bg-cyan-500 text-slate-950 hover:bg-cyan-400'
                }`}
              >
                {editingDose ? <Save className="h-4 w-4" /> : <Plus className="h-4 w-4" />}
                {saving
                  ? t('Guardando en la nube...', 'Saving to cloud...')
                  : editingDose
                    ? t('Guardar Cambios', 'Save Changes')
                    : t('Guardar Dosis y Sincronizar', 'Save Dose & Sync')}
              </button>
            </form>
          )}
        </div>
      </div>

      {/* History */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">
          {t('Historial Reciente de Insulina', 'Recent Insulin History')}
        </h3>
        <div className="divide-y divide-slate-800/80">
          {doses.slice(0, 30).map((d) => {
            const activeIob = calculateDoseIOB(d);
            const isBeingEdited = editingDose?.id === d.id;
            return (
              <div
                key={d.id}
                className={`flex items-center justify-between py-3 text-sm ${
                  isBeingEdited ? 'rounded-xl bg-amber-500/10 px-2' : ''
                }`}
              >
                <div className="flex items-center gap-3">
                  <span
                    className={`rounded-lg px-2 py-1 text-xs font-semibold ${
                      d.type === 'RAPID'
                        ? 'bg-cyan-500/15 text-cyan-400'
                        : 'bg-violet-500/15 text-violet-400'
                    }`}
                  >
                    {d.type === 'RAPID' ? t('Rápida', 'Rapid') : t('Lenta', 'Slow')}
                  </span>
                  <div>
                    <div className="font-semibold text-white">
                      {d.units} U {d.carbs ? `• ${d.carbs}g ${t('HC', 'Carbs')}` : ''}
                    </div>
                    <div className="text-xs text-slate-400">{formatDateTime(d.timestamp)}</div>
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  {activeIob > 0.01 && (
                    <span className="rounded-full bg-slate-800 px-2.5 py-0.5 text-xs text-cyan-300">
                      {t('Activa', 'Active')}: {activeIob.toFixed(2)} U
                    </span>
                  )}
                  {!isReadOnly && (
                    <>
                      <button
                        type="button"
                        onClick={() => startEdit(d)}
                        className="rounded-lg p-1.5 text-slate-400 hover:bg-amber-500/15 hover:text-amber-300"
                        title={t('Modificar dosis', 'Edit dose')}
                      >
                        <Pencil className="h-4 w-4" />
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          if (editingDose?.id === d.id) resetForm();
                          void onDeleteDose(d);
                        }}
                        className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
                        title={t('Eliminar dosis', 'Delete dose')}
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    </>
                  )}
                </div>
              </div>
            );
          })}
          {doses.length === 0 && (
            <div className="py-6 text-center text-sm text-slate-500">
              {t('No hay dosis registradas.', 'No insulin doses logged.')}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
