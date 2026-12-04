import React, { useMemo, useState } from 'react';
import { AlertTriangle, Calculator, Plus, Syringe, Trash2 } from 'lucide-react';
import { CloudSettings, InsulinDose, InsulinType } from '../types';
import {
  calculateAverageDailyTDI,
  calculateBolusSuggestion,
  calculateDoseIOB,
  calculateTotalIOB
} from '../lib/insulinProcessor';
import { formatDateTime } from '../lib/dateFormat';

interface Props {
  doses: InsulinDose[];
  settings: CloudSettings;
  currentRawGlucose: number;
  currentCalGlucose: number;
  isReadOnly: boolean;
  onAddDose: (dose: Omit<InsulinDose, 'id' | 'updatedAtMs'>) => Promise<void>;
  onDeleteDose: (dose: InsulinDose) => Promise<void>;
}

export const InsulinHub: React.FC<Props> = ({
  doses,
  settings,
  currentRawGlucose,
  currentCalGlucose,
  isReadOnly,
  onAddDose,
  onDeleteDose
}) => {
  const [units, setUnits] = useState('2.0');
  const [carbs, setCarbs] = useState('');
  const [type, setType] = useState<InsulinType>('RAPID');
  const [saving, setSaving] = useState(false);

  // Bolus Helper inputs
  const [calcCarbs, setCalcCarbs] = useState('40');

  const rapidIob = useMemo(() => calculateTotalIOB(doses, 'RAPID'), [doses]);
  const slowIob = useMemo(() => calculateTotalIOB(doses, 'SLOW'), [doses]);
  const avgTdi7 = useMemo(() => calculateAverageDailyTDI(doses, 7), [doses]);
  const avgTdi30 = useMemo(() => calculateAverageDailyTDI(doses, 30), [doses]);

  const targetGlucose = settings.targetGlucose ?? 110;
  const icRule = settings.icRuleConstant ?? 450;
  const isfRule = settings.isfRuleConstant ?? 1800;
  const deductIob = settings.deductIobForBolus ?? true;
  const tdiDays = settings.tdiCalculationDays ?? 7;

  const bolusRaw = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: currentRawGlucose || targetGlucose,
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
    [currentRawGlucose, calcCarbs, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const bolusCal = useMemo(
    () =>
      calculateBolusSuggestion({
        glucoseMgDl: currentCalGlucose || targetGlucose,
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
    [currentCalGlucose, calcCarbs, targetGlucose, rapidIob, deductIob, icRule, isfRule, doses, tdiDays, settings]
  );

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    const numUnits = Number(units);
    if (!numUnits || numUnits <= 0) return;
    setSaving(true);
    try {
      const durationMinutes =
        type === 'RAPID' ? (settings.rapidDurationMins ?? 240) : (settings.slowDurationMins ?? 1440);
      await onAddDose({
        units: numUnits,
        type,
        durationMinutes,
        carbs: carbs ? Number(carbs) : null,
        timestamp: new Date().toISOString(),
        isDeleted: false
      });
      setCarbs('');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      {/* IOB & TDI Summary */}
      <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
        <div className="rounded-2xl border border-cyan-500/30 bg-slate-900/80 p-4">
          <div className="text-xs text-cyan-400">IOB Rápida Activa</div>
          <div className="mt-1 text-2xl font-bold text-white">{rapidIob.toFixed(2)} U</div>
          <div className="mt-1 text-[11px] text-slate-500">Curva de decaimiento 4 fases</div>
        </div>
        <div className="rounded-2xl border border-violet-500/30 bg-slate-900/80 p-4">
          <div className="text-xs text-violet-400">IOB Lenta Activa</div>
          <div className="mt-1 text-2xl font-bold text-white">{slowIob.toFixed(1)} U</div>
          <div className="mt-1 text-[11px] text-slate-500">Decaimiento lineal</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/80 p-4">
          <div className="text-xs text-slate-400">Media Diaria (7d)</div>
          <div className="mt-1 text-2xl font-bold text-white">{avgTdi7.toFixed(1)} U/día</div>
          <div className="mt-1 text-[11px] text-slate-500">30d: {avgTdi30.toFixed(1)} U/día</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/80 p-4">
          <div className="text-xs text-slate-400">Ratio I:C / FS</div>
          <div className="mt-1 text-2xl font-bold text-amber-400">
            1:{bolusCal.icRatio.toFixed(1)} /{' '}
            {bolusCal.isf % 1 === 0 ? bolusCal.isf.toFixed(0) : bolusCal.isf.toFixed(1)}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">Reglas {icRule} / {isfRule}</div>
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* Bolus Calculator */}
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Calculator className="h-5 w-5 text-amber-400" />
              <h3 className="text-base font-semibold text-white">Calculadora de Bolo</h3>
            </div>
            {bolusCal.activeProfileName && (
              <span className="rounded-full bg-amber-500/15 px-2.5 py-0.5 text-[11px] font-semibold text-amber-300">
                Perfil: {bolusCal.activeProfileName}
              </span>
            )}
          </div>

          <div className="mb-4">
            <label className="mb-1 block text-xs text-slate-400">Carbohidratos a ingerir (g)</label>
            <input
              type="number"
              min="0"
              step="1"
              value={calcCarbs}
              onChange={(e) => setCalcCarbs(e.target.value)}
              className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>

          {bolusCal.basalExpiringWarning && (
            <div className="mb-4 flex items-center gap-2 rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-xs text-amber-300">
              <AlertTriangle className="h-4 w-4 shrink-0" />
              <span>Basal próxima a expirar (&lt;2h): se aplica ajuste +20% en el bolo sugerido.</span>
            </div>
          )}

          <div className="grid grid-cols-2 gap-3">
            <div className="rounded-2xl border border-slate-800 bg-slate-950/70 p-4">
              <div className="text-xs text-slate-400">Con Glucosa Real ({currentRawGlucose || '--'})</div>
              <div className="mt-1 text-3xl font-bold text-slate-200">{bolusRaw.suggestedTotal} U</div>
              <div className="mt-2 space-y-0.5 text-[11px] text-slate-500">
                <div>Comida: +{bolusRaw.carbBolus.toFixed(2)} U</div>
                <div>Corrección: +{bolusRaw.correctionBolus.toFixed(2)} U</div>
                <div>IOB restada: -{bolusRaw.iobDeducted.toFixed(2)} U</div>
              </div>
            </div>
            <div className="rounded-2xl border border-cyan-500/40 bg-cyan-950/20 p-4">
              <div className="text-xs text-cyan-300">Con Calibrada ({currentCalGlucose || '--'})</div>
              <div className="mt-1 text-3xl font-bold text-cyan-400">{bolusCal.suggestedTotal} U</div>
              <div className="mt-2 space-y-0.5 text-[11px] text-slate-400">
                <div>Comida: +{bolusCal.carbBolus.toFixed(2)} U</div>
                <div>Corrección: +{bolusCal.correctionBolus.toFixed(2)} U</div>
                <div>IOB restada: -{bolusCal.iobDeducted.toFixed(2)} U</div>
              </div>
            </div>
          </div>
        </div>

        {/* Add Dose Form */}
        <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="mb-4 flex items-center gap-2">
            <Syringe className="h-5 w-5 text-cyan-400" />
            <h3 className="text-base font-semibold text-white">Registrar Dosis de Insulina</h3>
          </div>

          {isReadOnly ? (
            <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4 text-xs text-slate-400">
              Estás en modo Seguidor (solo lectura). No puedes registrar dosis en la cuenta del paciente.
            </div>
          ) : (
            <form onSubmit={handleAdd} className="space-y-4">
              <div className="grid grid-cols-2 gap-2 rounded-xl bg-slate-950 p-1">
                <button
                  type="button"
                  onClick={() => setType('RAPID')}
                  className={`rounded-lg py-2 text-xs font-semibold transition ${
                    type === 'RAPID' ? 'bg-cyan-500 text-slate-950' : 'text-slate-400 hover:text-white'
                  }`}
                >
                  Rápida ({settings.rapidDurationMins ?? 240}m)
                </button>
                <button
                  type="button"
                  onClick={() => setType('SLOW')}
                  className={`rounded-lg py-2 text-xs font-semibold transition ${
                    type === 'SLOW' ? 'bg-violet-500 text-white' : 'text-slate-400 hover:text-white'
                  }`}
                >
                  Lenta ({Math.round((settings.slowDurationMins ?? 1440) / 60)}h)
                </button>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-slate-400">Unidades (U)</label>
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
                  <label className="mb-1 block text-xs text-slate-400">Carbohidratos (g, opcional)</label>
                  <input
                    type="number"
                    step="1"
                    min="0"
                    value={carbs}
                    onChange={(e) => setCarbs(e.target.value)}
                    placeholder="Ej: 45"
                    className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
                  />
                </div>
              </div>

              <button
                type="submit"
                disabled={saving}
                className="flex w-full items-center justify-center gap-2 rounded-xl bg-cyan-500 py-2.5 text-sm font-semibold text-slate-950 hover:bg-cyan-400 disabled:opacity-50"
              >
                <Plus className="h-4 w-4" />
                {saving ? 'Guardando en la nube...' : 'Guardar Dosis y Sincronizar'}
              </button>
            </form>
          )}
        </div>
      </div>

      {/* History */}
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-5">
        <h3 className="mb-4 text-base font-semibold text-white">Historial Reciente de Insulina</h3>
        <div className="divide-y divide-slate-800/80">
          {doses.slice(0, 20).map((d) => {
            const activeIob = calculateDoseIOB(d);
            return (
              <div key={d.id} className="flex items-center justify-between py-3 text-sm">
                <div className="flex items-center gap-3">
                  <span
                    className={`rounded-lg px-2 py-1 text-xs font-semibold ${
                      d.type === 'RAPID'
                        ? 'bg-cyan-500/15 text-cyan-400'
                        : 'bg-violet-500/15 text-violet-400'
                    }`}
                  >
                    {d.type === 'RAPID' ? 'Rápida' : 'Lenta'}
                  </span>
                  <div>
                    <div className="font-semibold text-white">
                      {d.units} U {d.carbs ? `• ${d.carbs}g HC` : ''}
                    </div>
                    <div className="text-xs text-slate-400">
                      {formatDateTime(d.timestamp)}
                    </div>
                  </div>
                </div>
                <div className="flex items-center gap-4">
                  {activeIob > 0.01 && (
                    <span className="rounded-full bg-slate-800 px-2.5 py-0.5 text-xs text-cyan-300">
                      Activa: {activeIob.toFixed(2)} U
                    </span>
                  )}
                  {!isReadOnly && (
                    <button
                      onClick={() => onDeleteDose(d)}
                      className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-500/15 hover:text-rose-400"
                      title="Eliminar dosis"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  )}
                </div>
              </div>
            );
          })}
          {doses.length === 0 && (
            <div className="py-6 text-center text-sm text-slate-500">No hay dosis registradas.</div>
          )}
        </div>
      </div>
    </div>
  );
};
