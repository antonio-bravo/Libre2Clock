import React, { useState } from 'react';
import { getFirebaseConfig, saveFirebaseConfig } from '../lib/firebase';
import { Cloud, X } from 'lucide-react';

interface Props {
  onClose?: () => void;
  onSaved: () => void;
  canClose: boolean;
}

export const FirebaseSetupModal: React.FC<Props> = ({ onClose, onSaved, canClose }) => {
  const initial = getFirebaseConfig();
  const [apiKey, setApiKey] = useState(initial.apiKey);
  const [authDomain, setAuthDomain] = useState(initial.authDomain);
  const [projectId, setProjectId] = useState(initial.projectId);
  const [storageBucket, setStorageBucket] = useState(initial.storageBucket);
  const [messagingSenderId, setMessagingSenderId] = useState(initial.messagingSenderId);
  const [appId, setAppId] = useState(initial.appId);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    saveFirebaseConfig({
      apiKey: apiKey.trim(),
      authDomain: authDomain.trim(),
      projectId: projectId.trim(),
      storageBucket: storageBucket.trim(),
      messagingSenderId: messagingSenderId.trim(),
      appId: appId.trim()
    });
    onSaved();
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
      <div className="w-full max-w-lg rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-2xl">
        <div className="mb-4 flex items-center justify-between">
          <div className="flex items-center gap-2 text-cyan-400">
            <Cloud className="h-5 w-5" />
            <h2 className="text-lg font-semibold text-white">Configuración Web de Firebase</h2>
          </div>
          {canClose && onClose && (
            <button
              onClick={onClose}
              className="rounded-lg p-1 text-slate-400 hover:bg-slate-800 hover:text-white"
            >
              <X className="h-5 w-5" />
            </button>
          )}
        </div>

        <p className="mb-4 text-xs text-slate-400 leading-relaxed">
          Introduce los datos de tu aplicación Web de Firebase (en{' '}
          <span className="text-slate-200">Firebase Console → Configuración del proyecto → Tus apps → Web</span>
          ). También puedes definirlos como variables <code className="text-cyan-300">VITE_FIREBASE_*</code> en Docker/Render.
        </p>

        <form onSubmit={handleSubmit} className="space-y-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-300">API Key *</label>
            <input
              required
              value={apiKey}
              onChange={(e) => setApiKey(e.target.value)}
              placeholder="AIzaSy..."
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-300">App ID (Web) *</label>
            <input
              required
              value={appId}
              onChange={(e) => setAppId(e.target.value)}
              placeholder="1:172410610607:web:..."
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Project ID *</label>
              <input
                required
                value={projectId}
                onChange={(e) => setProjectId(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Auth Domain</label>
              <input
                required
                value={authDomain}
                onChange={(e) => setAuthDomain(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Storage Bucket</label>
              <input
                value={storageBucket}
                onChange={(e) => setStorageBucket(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Messaging Sender ID</label>
              <input
                value={messagingSenderId}
                onChange={(e) => setMessagingSenderId(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white focus:border-cyan-500 focus:outline-none"
              />
            </div>
          </div>

          <div className="pt-2 flex justify-end gap-2">
            {canClose && onClose && (
              <button
                type="button"
                onClick={onClose}
                className="rounded-lg border border-slate-700 px-4 py-2 text-sm text-slate-300 hover:bg-slate-800"
              >
                Cancelar
              </button>
            )}
            <button
              type="submit"
              className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 hover:bg-cyan-400"
            >
              Guardar y Conectar
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
