import React, { useState } from 'react';
import {
  DirectSourceSession,
  fetchLibreConnections,
  loginDexcom,
  loginLibre
} from '../lib/glucoseApi';
import { GlucoseSourceProvider } from '../types';
import { Activity, X } from 'lucide-react';

interface Props {
  current: DirectSourceSession | null;
  onClose: () => void;
  onConnected: (session: DirectSourceSession | null, discoveredPatientId?: string) => void;
}

export const DirectSourceModal: React.FC<Props> = ({ current, onClose, onConnected }) => {
  const [provider, setProvider] = useState<GlucoseSourceProvider>(
    current?.provider || 'LIBRE_LINK_UP'
  );
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [dexcomRegion, setDexcomRegion] = useState<'OUS' | 'US'>(current?.dexcomRegion || 'OUS');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleConnect = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      if (provider === 'LIBRE_LINK_UP') {
        const auth = await loginLibre(email.trim(), password);
        const connections = await fetchLibreConnections(auth.token, auth.userId, auth.region);
        const firstPatientId = connections[0]?.patientId;
        onConnected(
          {
            provider: 'LIBRE_LINK_UP',
            token: auth.token,
            userId: auth.userId,
            libreRegion: auth.region,
            patientId: firstPatientId
          },
          firstPatientId
        );
      } else {
        const auth = await loginDexcom(email.trim(), password, dexcomRegion);
        onConnected({
          provider: 'DEXCOM_SHARE',
          sessionId: auth.sessionId,
          dexcomRegion: auth.region
        });
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Error de conexión');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
      <div className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-2xl">
        <div className="mb-4 flex items-center justify-between">
          <div className="flex items-center gap-2 text-emerald-400">
            <Activity className="h-5 w-5" />
            <h2 className="text-lg font-semibold text-white">Polling Directo del Sensor (Opcional)</h2>
          </div>
          <button
            onClick={onClose}
            className="rounded-lg p-1 text-slate-400 hover:bg-slate-800 hover:text-white"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <p className="mb-4 text-xs text-slate-400">
          Si ya usas la app Android con Sync en la nube, no necesitas esto. Conéctalo si quieres que este contenedor también consulte LibreLinkUp o Dexcom Share directamente cada 60s.
        </p>

        <div className="mb-4 grid grid-cols-2 gap-2 rounded-xl bg-slate-950 p-1">
          <button
            type="button"
            onClick={() => setProvider('LIBRE_LINK_UP')}
            className={`rounded-lg py-2 text-xs font-medium transition ${
              provider === 'LIBRE_LINK_UP'
                ? 'bg-cyan-500 text-slate-950'
                : 'text-slate-400 hover:text-white'
            }`}
          >
            LibreLinkUp
          </button>
          <button
            type="button"
            onClick={() => setProvider('DEXCOM_SHARE')}
            className={`rounded-lg py-2 text-xs font-medium transition ${
              provider === 'DEXCOM_SHARE'
                ? 'bg-emerald-500 text-slate-950'
                : 'text-slate-400 hover:text-white'
            }`}
          >
            Dexcom Share
          </button>
        </div>

        <form onSubmit={handleConnect} className="space-y-3">
          <div>
            <label className="mb-1 block text-xs text-slate-300">
              {provider === 'LIBRE_LINK_UP' ? 'Email LibreLinkUp' : 'Usuario Dexcom'}
            </label>
            <input
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-300">Contraseña</label>
            <input
              required
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>

          {provider === 'DEXCOM_SHARE' && (
            <div>
              <label className="mb-1 block text-xs text-slate-300">Región Dexcom</label>
              <select
                value={dexcomRegion}
                onChange={(e) => setDexcomRegion(e.target.value as 'OUS' | 'US')}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              >
                <option value="OUS">Europa / Internacional (OUS)</option>
                <option value="US">Estados Unidos (US)</option>
              </select>
            </div>
          )}

          {error && (
            <div className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-300">
              {error}
            </div>
          )}

          <div className="flex items-center justify-between pt-2">
            {current ? (
              <button
                type="button"
                onClick={() => onConnected(null)}
                className="text-xs text-rose-400 hover:underline"
              >
                Desconectar fuente directa
              </button>
            ) : (
              <span />
            )}
            <button
              type="submit"
              disabled={loading}
              className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 hover:bg-cyan-400 disabled:opacity-50"
            >
              {loading ? 'Conectando...' : 'Conectar'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
