import { GlucoseUnit } from '../types';
import { formatGlucose } from './unitConverter';

export function playAlarmBeep(isLow: boolean): void {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const freqs = isLow ? [880, 660, 880, 660] : [520, 680, 520];
    let time = ctx.currentTime;

    for (const freq of freqs) {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = isLow ? 'sawtooth' : 'sine';
      osc.frequency.setValueAtTime(freq, time);
      gain.gain.setValueAtTime(0.18, time);
      gain.gain.exponentialRampToValueAtTime(0.001, time + 0.22);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(time);
      osc.stop(time + 0.24);
      time += 0.28;
    }
  } catch {
    // Ignore autoplay blocks
  }
}

export function speakGlucoseAlert(
  mgDl: number,
  isLow: boolean,
  unit: GlucoseUnit = 'MG_DL'
): void {
  if (!('speechSynthesis' in window)) return;
  try {
    window.speechSynthesis.cancel();
    const formatted = formatGlucose(mgDl, unit);
    const unitText = unit === 'MMOL_L' ? 'milimoles por litro' : 'miligramos por decilitro';
    const prefix = isLow ? 'Atención, glucosa baja' : 'Atención, glucosa alta';
    const utter = new SpeechSynthesisUtterance(`${prefix}: ${formatted} ${unitText}`);
    utter.lang = 'es-ES';
    utter.rate = 1.0;
    window.speechSynthesis.speak(utter);
  } catch {
    // Ignore TTS errors
  }
}
