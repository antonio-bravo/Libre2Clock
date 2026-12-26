import React, { Suspense, lazy, useEffect, useMemo, useState } from 'react';
import {
  onAuthStateChanged,
  signInAnonymously,
  signInWithPopup,
  signOut,
  type User
} from 'firebase/auth';
import {
  Activity,
  Cloud,
  Cpu,
  Droplet,
  FileBarChart,
  LogIn,
  LogOut,
  Menu,
  RefreshCw,
  Settings,
  Sliders,
  Syringe,
  Trash2,
  UserPlus,
  X
} from 'lucide-react';
import { getFirebaseServices, isFirebaseConfigured } from './lib/firebase';
import { useCloudSync } from './hooks/useCloudSync';
import {
  DirectSourceSession,
  apiHeaders,
  fetchDexcomGlucose,
  fetchLibreGraph,
  loadDirectSourceSession,
  saveDirectSourceSession
} from './lib/glucoseApi';
import { formatDate } from './lib/dateFormat';
import { getLatestValidGlucoseIndex, getMeasurementEpochMs, getRawGlucoseValue, isMeasurementStale } from './lib/glucoseProcessor';
import { FirebaseSetupModal } from './components/FirebaseSetupModal';
import { DirectSourceModal } from './components/DirectSourceModal';
import { Dashboard } from './components/Dashboard';
import { SosConfig, VoiceAlarmConfig, type GlucoseUnit } from './types';
import { playAlarmBeep, speakGlucoseAlert } from './lib/voiceAlarm';
import { useI18n } from './lib/i18n';

const InsulinHub = lazy(() =>
  import('./components/InsulinHub').then((m) => ({ default: m.InsulinHub }))
);
const CapillaryScreen = lazy(() =>
  import('./components/CapillaryScreen').then((m) => ({ default: m.CapillaryScreen }))
);
const AgpReportScreen = lazy(() =>
  import('./components/AgpReportScreen').then((m) => ({ default: m.AgpReportScreen }))
);
const SensorLogsScreen = lazy(() =>
  import('./components/SensorLogsScreen').then((m) => ({ default: m.SensorLogsScreen }))
);
const SettingsScreen = lazy(() =>
  import('./components/SettingsScreen').then((m) => ({ default: m.SettingsScreen }))
);

type Tab = 'dashboard' | 'insulin' | 'capillary' | 'agp' | 'sensors' | 'settings';

const DEFAULT_SOS: SosConfig = {
  enabled: false,
  thresholdMgDl: 60,
  cooldownMinutes: 15,
  includeLocation: true,
  telegramBotToken: '',
  telegramChatId: '',
  webhookUrl: ''
};

const DEFAULT_VOICE: VoiceAlarmConfig = {
  soundEnabled: false,
  ttsEnabled: false,
  cooldownMinutes: 10
};

export function App() {
  const { lang, setLang, t } = useI18n();
  const [fbConfigured, setFbConfigured] = useState(isFirebaseConfigured());
  const [showFbModal, setShowFbModal] = useState(!isFirebaseConfigured());
  const [user, setUser] = useState<User | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [authError, setAuthError] = useState<string | null>(null);

  const [patientId, setPatientId] = useState(
    () => localStorage.getItem('libre2clock_patient_id') || 'default'
  );
  const [followOwnerUid, setFollowOwnerUid] = useState<string | undefined>(
    () => localStorage.getItem('libre2clock_follow_uid') || undefined
  );
  const [inviteCode, setInviteCode] = useState('');
  const [inviteMsg, setInviteMsg] = useState<string | null>(null);

  const [activeTab, setActiveTab] = useState<Tab>('dashboard');
  const [directSource, setDirectSource] = useState<DirectSourceSession | null>(() =>
    loadDirectSourceSession()
  );
  const [showDirectModal, setShowDirectModal] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [confirmWipeCache, setConfirmWipeCache] = useState(false);
  const [wipingCache, setWipingCache] = useState(false);
  const [localUnitOverride, setLocalUnitOverride] = useState<GlucoseUnit | null>(() => {
    const saved = localStorage.getItem('libre2clock_unit_override');
    return saved === 'MG_DL' || saved === 'MMOL_L' ? saved : null;
  });
  const [sosConfig, setSosConfig] = useState<SosConfig>(() => {
    // sessionStorage: el token de Telegram solo vive mientras la pestaña está abierta.
    // Si había una config antigua en localStorage, se migra una vez y se borra de allí.
    try {
      const saved = sessionStorage.getItem('libre2clock_sos_config');
      if (saved) return { ...DEFAULT_SOS, ...JSON.parse(saved) };
      const legacy = localStorage.getItem('libre2clock_sos_config');
      if (legacy) {
        const migrated = { ...DEFAULT_SOS, ...JSON.parse(legacy) };
        sessionStorage.setItem('libre2clock_sos_config', JSON.stringify(migrated));
        localStorage.removeItem('libre2clock_sos_config');
        return migrated;
      }
      return DEFAULT_SOS;
    } catch {
      return DEFAULT_SOS;
    }
  });
  const [voiceConfig, setVoiceConfig] = useState<VoiceAlarmConfig>(() => {
    try {
      const saved = localStorage.getItem('libre2clock_voice_config');
      return saved ? { ...DEFAULT_VOICE, ...JSON.parse(saved) } : DEFAULT_VOICE;
    } catch {
      return DEFAULT_VOICE;
    }
  });

  // Listen to Firebase Auth state
  useEffect(() => {
    if (!fbConfigured) {
      setAuthLoading(false);
      return;
    }
    const services = getFirebaseServices();
    if (!services) {
      setAuthLoading(false);
      return;
    }
    const unsub = onAuthStateChanged(services.auth, (u) => {
      setUser(u);
      setAuthLoading(false);
    });
    return () => unsub();
  }, [fbConfigured]);

  const {
    settings,
    glucose,
    doses,
    capillaries,
    sensorLogs,
    followers,
    shareInvites,
    discoveredPatients,
    syncStatus,
    syncError,
    syncLoadedCount,
    isReadOnly,
    isRevoked,
    addInsulinDose,
    updateInsulinDose,
    deleteInsulinDose,
    addCapillaryReading,
    deleteCapillaryReading,
    saveCloudSettings,
    saveSensorLog,
    deleteSensorLog,
    pushGlucoseReadings,
    redeemShareInvite,
    generateShareInvite,
    revokeFollower,
    deleteShareInvite,
    restoreBackupPayload,
    forceResyncHistory,
    wipeIndexedDbAndResync
  } = useCloudSync(user, patientId, followOwnerUid);

  // Auto-exit follower mode if owner revokes access
  useEffect(() => {
    if (!isRevoked || !followOwnerUid) return;
    localStorage.removeItem('libre2clock_follow_uid');
    localStorage.removeItem('libre2clock_patient_id');
    setFollowOwnerUid(undefined);
    setPatientId('default');
    setInviteMsg(
      t(
        'Tu acceso como seguidor ha sido revocado por el propietario.',
        'Your follower access has been revoked by the owner.'
      )
    );
  }, [isRevoked, followOwnerUid]);

  // Auto-select first discovered patientId if current is 'default' and another exists
  useEffect(() => {
    if (
      discoveredPatients.length > 0 &&
      !discoveredPatients.includes(patientId) &&
      patientId === 'default'
    ) {
      const first = discoveredPatients[0];
      setPatientId(first);
      localStorage.setItem('libre2clock_patient_id', first);
    }
  }, [discoveredPatients, patientId]);

  // Optional Direct Polling (LibreLinkUp / Dexcom Share) every 60s
  useEffect(() => {
    if (!directSource || !user || isReadOnly) return;

    const poll = async () => {
      try {
        if (
          directSource.provider === 'LIBRE_LINK_UP' &&
          directSource.token &&
          directSource.userId &&
          directSource.patientId
        ) {
          const { readings } = await fetchLibreGraph(
            directSource.token,
            directSource.userId,
            directSource.patientId,
            directSource.libreRegion
          );
          await pushGlucoseReadings(readings);
        } else if (
          directSource.provider === 'DEXCOM_SHARE' &&
          directSource.sessionId &&
          directSource.dexcomRegion
        ) {
          const readings = await fetchDexcomGlucose(
            directSource.sessionId,
            directSource.dexcomRegion
          );
          await pushGlucoseReadings(readings);
        }
      } catch (err) {
        console.warn('[Direct Polling Error]', err);
      }
    };

    poll();
    const id = setInterval(poll, 60000);
    return () => clearInterval(id);
  }, [directSource, user, isReadOnly]);

  const handleGoogleSignIn = async () => {
    const services = getFirebaseServices();
    if (!services) {
      setShowFbModal(true);
      return;
    }
    setAuthError(null);
    try {
      await signInWithPopup(services.auth, services.googleProvider);
    } catch (err: any) {
      console.error('Error al iniciar sesión con Google:', err);
      const code = err?.code || '';
      const msg = err?.message || '';
      if (code === 'auth/unauthorized-domain' || msg.includes('auth/unauthorized-domain')) {
        const currentHost = window.location.hostname;
        setAuthError(
          `⚠️ Dominio o IP no autorizado en Firebase ("${currentHost}").\n\n` +
          `Para solucionarlo:\n` +
          `1. Entra en Firebase Console (console.firebase.google.com) → tu proyecto.\n` +
          `2. Ve a Authentication → pestaña Settings → Authorized domains (Dominios autorizados).\n` +
          `3. Haz clic en "Añadir dominio" y añade: ${currentHost}`
        );
      } else {
        setAuthError(err instanceof Error ? err.message : 'Error al iniciar sesión con Google');
      }
    }
  };

  const handleAnonymousCodeLogin = async (rawCode: string) => {
    const services = getFirebaseServices();
    if (!services) {
      setShowFbModal(true);
      return;
    }
    const clean = rawCode.trim().toUpperCase();
    if (!clean) return;
    setAuthError(null);
    try {
      const activeUser = services.auth.currentUser || (await signInAnonymously(services.auth)).user;
      const res = await redeemShareInvite(clean, activeUser);
      setFollowOwnerUid(res.patientUid);
      setPatientId(res.patientId);
      localStorage.setItem('libre2clock_follow_uid', res.patientUid);
      localStorage.setItem('libre2clock_patient_id', res.patientId);
      setInviteCode('');
      setInviteMsg(`Conectado en modo solo lectura (${res.patientName || res.patientId})`);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : 'Código de acceso inválido');
    }
  };

  // Auto-connect if ?code=XXXXXX is present in the URL
  useEffect(() => {
    if (!fbConfigured || authLoading) return;
    const params = new URLSearchParams(window.location.search);
    const urlCode = params.get('code');
    if (urlCode && !user) {
      handleAnonymousCodeLogin(urlCode);
    }
  }, [fbConfigured, authLoading, user]);

  const handleSignOut = async () => {
    const services = getFirebaseServices();
    if (services) await signOut(services.auth);
    localStorage.removeItem('libre2clock_follow_uid');
    localStorage.removeItem('libre2clock_patient_id');
    saveDirectSourceSession(null);
    setDirectSource(null);
    // El token de Telegram y el webhook no deben sobrevivir a la sesión
    sessionStorage.removeItem('libre2clock_sos_config');
    sessionStorage.removeItem('libre2clock_sos_last_sent');
    localStorage.removeItem('libre2clock_sos_config');
    localStorage.removeItem('libre2clock_sos_last_sent');
    setSosConfig(DEFAULT_SOS);
    setFollowOwnerUid(undefined);
    setPatientId('default');
  };

  const handleRedeemInvite = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!inviteCode.trim()) return;
    try {
      const res = await redeemShareInvite(inviteCode);
      setFollowOwnerUid(res.patientUid);
      setPatientId(res.patientId);
      localStorage.setItem('libre2clock_follow_uid', res.patientUid);
      localStorage.setItem('libre2clock_patient_id', res.patientId);
      setInviteCode('');
      setInviteMsg(`Conectado como seguidor de ${res.patientName || res.patientId}`);
    } catch (err) {
      setInviteMsg(err instanceof Error ? err.message : 'Código inválido');
    }
  };

  const latestIdx = getLatestValidGlucoseIndex(glucose);
  const latest = glucose[latestIdx];
  const latestRaw = latest ? getRawGlucoseValue(latest) : 0;
  const latestCal = latest?.calibratedValue ?? latestRaw;
  const latestIsStale = !latest || isMeasurementStale(latest, 15);

  // Automatic SOS Alert Monitor
  useEffect(() => {
    if (!user) return;
    if (latestIsStale || !sosConfig.enabled || !latestCal || latestCal > sosConfig.thresholdMgDl) return;
    if (!sosConfig.telegramBotToken && !sosConfig.webhookUrl) return;

    const lastSent = Number(sessionStorage.getItem('libre2clock_sos_last_sent') || '0');
    const cooldownMs = Math.max(5, sosConfig.cooldownMinutes) * 60000;
    if (Date.now() - lastSent < cooldownMs) return;

    sessionStorage.setItem('libre2clock_sos_last_sent', String(Date.now()));

    const sendAlert = async (mapsLink?: string) => {
      const locLine = mapsLink ? `\n📍 Ubicación: ${mapsLink}` : '';
      try {
        await fetch('/api/sos/dispatch', {
          method: 'POST',
          headers: await apiHeaders(),
          body: JSON.stringify({
            message: `🚨 <b>ALERTA SOS HIPOGLUCEMIA</b>\nGlucosa actual: <b>${latestCal} mg/dL</b> (Sensor: ${latestRaw} mg/dL)\nUmbral configurado: ${sosConfig.thresholdMgDl} mg/dL${locLine}`,
            glucoseRaw: latestRaw,
            glucoseCalibrated: latestCal,
            threshold: sosConfig.thresholdMgDl,
            telegramBotToken: sosConfig.telegramBotToken,
            telegramChatId: sosConfig.telegramChatId,
            webhookUrl: sosConfig.webhookUrl
          })
        });
      } catch (err) {
        console.warn('[SOS Auto Dispatch Error]', err);
      }
    };

    if (sosConfig.includeLocation && 'geolocation' in navigator) {
      navigator.geolocation.getCurrentPosition(
        (pos) => sendAlert(`https://maps.google.com/?q=${pos.coords.latitude},${pos.coords.longitude}`),
        () => sendAlert(),
        { timeout: 5000 }
      );
    } else {
      sendAlert();
    }
  }, [user, latestCal, latestRaw, latestIsStale, sosConfig]);

  // Browser Sound & Voice (TTS) Alarm Monitor
  useEffect(() => {
    if (latestIsStale || (!voiceConfig.soundEnabled && !voiceConfig.ttsEnabled) || !latestCal) return;
    const low = settings.lowGlucoseThreshold ?? 70;
    const high = settings.highGlucoseThreshold ?? 180;
    const isLow = latestCal < low;
    const isHigh = latestCal > high;
    if (!isLow && !isHigh) return;

    const lastAlarm = Number(localStorage.getItem('libre2clock_voice_last_sent') || '0');
    const cooldownMs = Math.max(1, voiceConfig.cooldownMinutes) * 60000;
    if (Date.now() - lastAlarm < cooldownMs) return;

    localStorage.setItem('libre2clock_voice_last_sent', String(Date.now()));
    if (voiceConfig.soundEnabled) playAlarmBeep(isLow);
    if (voiceConfig.ttsEnabled) speakGlucoseAlert(latestCal, isLow, settings.glucoseUnit ?? 'MG_DL');
  }, [latestCal, latestIsStale, voiceConfig, settings]);

  const effectiveUnit: GlucoseUnit = (isReadOnly && localUnitOverride) ? localUnitOverride : (settings.glucoseUnit ?? localUnitOverride ?? 'MG_DL');
  const effectiveSettings = useMemo(
    () => ({ ...settings, glucoseUnit: effectiveUnit }),
    [settings, effectiveUnit]
  );

  if (authLoading) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-slate-950 text-slate-400">
        {t('Cargando Libre2Clock Web...', 'Loading Libre2Clock Web...')}
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      {showFbModal && (
        <FirebaseSetupModal
          canClose={fbConfigured}
          onClose={() => setShowFbModal(false)}
          onSaved={() => {
            setFbConfigured(true);
            setShowFbModal(false);
            window.location.reload();
          }}
        />
      )}

      {showDirectModal && (
        <DirectSourceModal
          current={directSource}
          onClose={() => setShowDirectModal(false)}
          onConnected={(session, discoveredPid) => {
            saveDirectSourceSession(session);
            setDirectSource(session);
            if (discoveredPid) {
              setPatientId(discoveredPid);
              localStorage.setItem('libre2clock_patient_id', discoveredPid);
            }
            setShowDirectModal(false);
          }}
        />
      )}

      {/* Top Header */}
      <header className="no-print sticky top-0 z-30 border-b border-slate-800/80 bg-slate-950/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-2 px-4 py-3">
          <div className="flex items-center gap-3">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-cyan-500/15 text-cyan-400">
              <Activity className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-base font-bold tracking-tight text-white">Libre2Clock Web</h1>
              <div className="flex items-center gap-2 text-[11px] text-slate-400">
                <span
                  className={`inline-block h-2 w-2 rounded-full ${
                    syncStatus === 'connected'
                      ? 'bg-emerald-400'
                      : syncStatus === 'syncing'
                        ? 'bg-amber-400 animate-pulse'
                        : syncStatus === 'error'
                          ? 'bg-rose-500'
                          : 'bg-slate-600'
                  }`}
                />
                <span>
                  {syncStatus === 'connected'
                    ? `${t('Firestore Sync Activo', 'Firestore Sync Active')} (${glucose.length} ${t('lect.', 'rdgs.')}${
                        glucose.length > 0
                          ? ` • ${t('desde', 'since')} ${formatDate(getMeasurementEpochMs(glucose[glucose.length - 1]))}`
                          : ''
                      })`
                    : syncStatus === 'syncing'
                      ? `${t('Sincronizando...', 'Syncing...')}${
                          syncLoadedCount > 0
                            ? ` (${syncLoadedCount} ${t('lect.', 'rdgs.')})`
                            : glucose.length > 0
                              ? ` (${glucose.length} ${t('lect.', 'rdgs.')})`
                              : ''
                        }`
                      : syncStatus === 'error'
                        ? t('Error de Sync', 'Sync Error')
                        : t('Desconectado', 'Disconnected')}
                </span>
                {directSource && (
                  <span className="rounded bg-cyan-500/15 px-1.5 py-0.5 text-[10px] text-cyan-300">
                    + Polling {directSource.provider === 'LIBRE_LINK_UP' ? 'Libre' : 'Dexcom'}
                  </span>
                )}
              </div>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <button
              onClick={() => setLang(lang === 'es' ? 'en' : 'es')}
              className="rounded-xl border border-slate-800 bg-slate-900 px-2.5 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-800"
              title={t('Cambiar idioma (Español / English)', 'Switch language (Español / English)')}
            >
              {lang === 'es' ? 'ES' : 'EN'}
            </button>
            {user && (
              <>
                <button
                  onClick={() => {
                    const nextUnit: GlucoseUnit = effectiveUnit === 'MG_DL' ? 'MMOL_L' : 'MG_DL';
                    setLocalUnitOverride(nextUnit);
                    localStorage.setItem('libre2clock_unit_override', nextUnit);
                    if (!isReadOnly) {
                      void saveCloudSettings({
                        ...settings,
                        glucoseUnit: nextUnit
                      });
                    }
                  }}
                  className="rounded-xl border border-slate-800 bg-slate-900 px-2.5 py-1.5 text-xs font-semibold text-cyan-300 hover:bg-slate-800"
                  title={t('Cambiar unidad mg/dL ↔ mmol/L', 'Switch unit mg/dL ↔ mmol/L')}
                >
                  {effectiveUnit === 'MG_DL' ? 'mg/dL' : 'mmol/L'}
                </button>
                <button
                  onClick={() => {
                    void forceResyncHistory();
                  }}
                  disabled={syncStatus === 'syncing'}
                  className="hidden sm:flex items-center gap-1.5 rounded-xl border border-slate-800 bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-slate-200 transition hover:bg-slate-800 disabled:opacity-50"
                  title={t('Descargar solo las lecturas que falten desde Firestore', 'Download only missing readings from Firestore')}
                  aria-label={t('Descargar lecturas que falten desde Firestore', 'Download missing readings from Firestore')}
                >
                  <RefreshCw
                    className={`h-3.5 w-3.5 text-cyan-400 ${syncStatus === 'syncing' ? 'animate-spin' : ''}`}
                  />
                  <span>{t('Refrescar', 'Refresh')}</span>
                </button>
                <button
                  onClick={() => setConfirmWipeCache(true)}
                  disabled={syncStatus === 'syncing'}
                  className="hidden md:flex items-center gap-1.5 rounded-xl border border-amber-500/30 bg-amber-500/10 px-2.5 py-1.5 text-xs font-medium text-amber-200 transition hover:bg-amber-500/20 disabled:opacity-50"
                  title={t('Borrar base de datos IndexedDB del navegador y descargar todo de nuevo', 'Wipe browser IndexedDB cache and re-download all history')}
                  aria-label={t('Borrar caché IndexedDB y descargar todo de nuevo', 'Wipe IndexedDB cache and re-download all')}
                >
                  <Trash2 className="h-3.5 w-3.5 text-amber-400" />
                  <span>{t('Borrar caché', 'Wipe cache')}</span>
                </button>
                <button
                  onClick={() => setShowDirectModal(true)}
                  className="hidden items-center gap-1.5 rounded-xl border border-slate-800 bg-slate-900 px-3 py-1.5 text-xs text-slate-300 hover:bg-slate-800 md:flex"
                  title={t('Conectar LibreLinkUp / Dexcom directo', 'Connect LibreLinkUp / Dexcom direct')}
                >
                  <RefreshCw className="h-3.5 w-3.5 text-cyan-400" />
                  {t('Fuente Directa', 'Direct Source')}
                </button>
                <button
                  onClick={handleSignOut}
                  className="hidden md:flex items-center gap-1.5 rounded-xl border border-rose-500/30 bg-rose-500/10 px-3 py-1.5 text-xs font-medium text-rose-300 hover:bg-rose-500/20"
                  title={`${t('Cerrar sesión', 'Sign out')} (${user.email || 'Google'})`}
                >
                  <LogOut className="h-3.5 w-3.5" />
                  <span>{t('Cerrar sesión', 'Sign out')}</span>
                </button>
              </>
            )}
            <button
              onClick={() => setShowFbModal(true)}
              className="hidden md:flex rounded-xl border border-slate-800 bg-slate-900 p-2 text-slate-400 hover:bg-slate-800 hover:text-white"
              title={t('Configuración Firebase', 'Firebase Settings')}
            >
              <Settings className="h-4 w-4" />
            </button>
            <button
              onClick={() => setMobileMenuOpen(true)}
              className="flex md:hidden rounded-xl border border-slate-800 bg-slate-900 p-2 text-slate-200 hover:bg-slate-800"
              aria-label={t('Abrir menú', 'Open menu')}
            >
              <Menu className="h-4 w-4" />
            </button>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto max-w-6xl px-4 py-6">
        {!user ? (
          <div className="mx-auto mt-12 max-w-md rounded-3xl border border-slate-800 bg-slate-900/70 p-8 text-center shadow-2xl">
            <div className="mx-auto mb-4 flex h-14 w-14 items-center justify-center rounded-2xl bg-cyan-500/15 text-cyan-400">
              <Cloud className="h-7 w-7" />
            </div>
            <h2 className="text-xl font-bold text-white">
              {t('Inicia sesión con Google', 'Sign in with Google')}
            </h2>
            <p className="mt-2 text-sm text-slate-400">
              {t(
                'Conecta la misma cuenta de Google que usas en la app Android Libre2Clock para leer y sincronizar tu glucosa, insulina, capilares e informes AGP en tiempo real.',
                'Connect the same Google account you use in the Libre2Clock Android app to read and sync your glucose, insulin, capillaries, and AGP reports in real time.'
              )}
            </p>

            {authError && (
              <div className="mt-4 rounded-xl border border-rose-500/40 bg-rose-500/10 p-3.5 text-left text-xs leading-relaxed text-rose-300 whitespace-pre-line">
                {authError}
              </div>
            )}

            <button
              onClick={handleGoogleSignIn}
              className="mt-6 flex w-full items-center justify-center gap-2 rounded-xl bg-white px-5 py-3 text-sm font-semibold text-slate-950 transition hover:bg-slate-200"
            >
              <LogIn className="h-4 w-4" />
              {t('Continuar con Google', 'Continue with Google')}
            </button>

            <div className="my-6 flex items-center gap-3 text-xs text-slate-500">
              <div className="h-px flex-1 bg-slate-800" />
              <span>{t('o acceso solo lectura', 'or read-only access')}</span>
              <div className="h-px flex-1 bg-slate-800" />
            </div>

            <form
              onSubmit={(e) => {
                e.preventDefault();
                handleAnonymousCodeLogin(inviteCode);
              }}
              className="flex gap-2"
            >
              <input
                value={inviteCode}
                onChange={(e) => setInviteCode(e.target.value)}
                placeholder={t('Código multiuso / seguidor', 'Multi-use / follower code')}
                className="flex-1 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2.5 text-sm text-white uppercase focus:border-cyan-500 focus:outline-none"
              />
              <button
                type="submit"
                className="rounded-xl border border-cyan-500/40 bg-cyan-500/15 px-4 py-2.5 text-sm font-semibold text-cyan-300 hover:bg-cyan-500/25"
              >
                {t('Entrar', 'Enter')}
              </button>
            </form>
          </div>
        ) : (
          <div className="space-y-6">
            {/* Patient Selector + Navigation */}
            <div className="no-print flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
              <nav className="flex flex-wrap gap-1.5 rounded-2xl border border-slate-800 bg-slate-900/80 p-1.5">
                {[
                  { id: 'dashboard', label: t('Dashboard', 'Dashboard'), icon: Activity },
                  { id: 'insulin', label: t('Insulina & Bolo', 'Insulin & Bolus'), icon: Syringe },
                  { id: 'capillary', label: t('Capilares', 'Capillaries'), icon: Droplet },
                  { id: 'agp', label: t('Informes', 'Reports'), icon: FileBarChart },
                  { id: 'sensors', label: t('Sensores', 'Sensors'), icon: Cpu },
                  { id: 'settings', label: t('Ajustes & SOS', 'Settings & SOS'), icon: Sliders }
                ].map((item) => {
                  const Icon = item.icon;
                  const active = activeTab === item.id;
                  return (
                    <button
                      key={item.id}
                      onClick={() => setActiveTab(item.id as Tab)}
                      className={`flex items-center gap-2 rounded-xl px-3.5 py-2 text-xs font-semibold transition ${
                        active
                          ? 'bg-cyan-500 text-slate-950 shadow'
                          : 'text-slate-400 hover:bg-slate-800 hover:text-white'
                      }`}
                    >
                      <Icon className="h-4 w-4" />
                      {item.label}
                    </button>
                  );
                })}
              </nav>

              {/* Patient ID selector / Caregiver mode */}
              <div className="flex flex-wrap items-center gap-2">
                {followOwnerUid ? (
                  <button
                    onClick={() => {
                      setFollowOwnerUid(undefined);
                      localStorage.removeItem('libre2clock_follow_uid');
                    }}
                    className="rounded-xl border border-amber-500/40 bg-amber-500/10 px-3 py-1.5 text-xs text-amber-300"
                  >
                    {t('Modo Seguidor (Salir)', 'Follower Mode (Exit)')}
                  </button>
                ) : (
                  <div className="flex items-center gap-2 rounded-xl border border-slate-800 bg-slate-900 px-3 py-1.5 text-xs">
                    <span className="text-slate-400">{t('Paciente ID:', 'Patient ID:')}</span>
                    {discoveredPatients.length > 0 ? (
                      <select
                        value={patientId}
                        onChange={(e) => {
                          setPatientId(e.target.value);
                          localStorage.setItem('libre2clock_patient_id', e.target.value);
                        }}
                        className="bg-transparent font-medium text-white focus:outline-none"
                      >
                        {discoveredPatients.map((pid) => (
                          <option key={pid} value={pid} className="bg-slate-900">
                            {pid}
                          </option>
                        ))}
                      </select>
                    ) : (
                      <input
                        value={patientId}
                        onChange={(e) => {
                          setPatientId(e.target.value);
                          localStorage.setItem('libre2clock_patient_id', e.target.value);
                        }}
                        className="w-72 sm:w-80 bg-transparent font-mono text-xs font-medium text-white focus:outline-none"
                      />
                    )}
                  </div>
                )}

                <form onSubmit={handleRedeemInvite} className="flex items-center gap-1">
                  <input
                    value={inviteCode}
                    onChange={(e) => setInviteCode(e.target.value)}
                    placeholder="Código seguidor"
                    className="w-28 rounded-xl border border-slate-800 bg-slate-900 px-2.5 py-1.5 text-xs text-white focus:border-cyan-500 focus:outline-none"
                  />
                  <button
                    type="submit"
                    className="rounded-xl border border-slate-800 bg-slate-900 p-1.5 text-slate-400 hover:text-cyan-400"
                    title="Canjear código de invitación"
                  >
                    <UserPlus className="h-4 w-4" />
                  </button>
                </form>
              </div>
            </div>

            {inviteMsg && (
              <div className="rounded-xl border border-cyan-500/30 bg-cyan-500/10 px-4 py-2 text-xs text-cyan-300">
                {inviteMsg}
              </div>
            )}

            {syncError && (
              <div className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-2 text-xs text-rose-300">
                Error de Firestore: {syncError}
              </div>
            )}

            <Suspense
              fallback={
                <div className="rounded-3xl border border-slate-800 bg-slate-900/50 p-10 text-center text-sm text-slate-400">
                  {t('Cargando módulo...', 'Loading module...')}
                </div>
              }
            >
              {activeTab === 'dashboard' && (
                <Dashboard
                  glucose={glucose}
                  doses={doses}
                  capillaries={capillaries}
                  settings={effectiveSettings}
                  sensorLogs={sensorLogs}
                />
              )}
              {activeTab === 'insulin' && (
                <InsulinHub
                  doses={doses}
                  settings={effectiveSettings}
                  currentRawGlucose={latestRaw}
                  currentCalGlucose={latestCal}
                  isGlucoseStale={latestIsStale}
                  isReadOnly={isReadOnly}
                  onAddDose={addInsulinDose}
                  onUpdateDose={updateInsulinDose}
                  onDeleteDose={deleteInsulinDose}
                />
              )}
              {activeTab === 'capillary' && (
                <CapillaryScreen
                  capillaries={capillaries}
                  currentRawGlucose={latestRaw}
                  sensorLogs={sensorLogs}
                  unit={effectiveUnit}
                  isReadOnly={isReadOnly}
                  onAddCapillary={addCapillaryReading}
                  onDeleteCapillary={deleteCapillaryReading}
                />
              )}
              {activeTab === 'agp' && <AgpReportScreen glucose={glucose} doses={doses} settings={effectiveSettings} />}
              {activeTab === 'sensors' && (
                <SensorLogsScreen
                  sensorLogs={sensorLogs}
                  capillaries={capillaries}
                  glucose={glucose}
                  settings={effectiveSettings}
                  isReadOnly={isReadOnly}
                  onSaveSensor={saveSensorLog}
                  onDeleteSensor={deleteSensorLog}
                />
              )}
              {activeTab === 'settings' && (
                <SettingsScreen
                  settings={effectiveSettings}
                  sosConfig={sosConfig}
                  voiceConfig={voiceConfig}
                  glucose={glucose}
                  doses={doses}
                  capillaries={capillaries}
                  sensorLogs={sensorLogs}
                  followers={followers}
                  shareInvites={shareInvites}
                  isReadOnly={isReadOnly}
                  onSaveCloudSettings={saveCloudSettings}
                  onSaveSosConfig={(next) => {
                    setSosConfig(next);
                    sessionStorage.setItem('libre2clock_sos_config', JSON.stringify(next));
                  }}
                  onSaveVoiceConfig={(next) => {
                    setVoiceConfig(next);
                    localStorage.setItem('libre2clock_voice_config', JSON.stringify(next));
                  }}
                  onGenerateInvite={generateShareInvite}
                  onRevokeFollower={revokeFollower}
                  onDeleteShareInvite={deleteShareInvite}
                  onRestoreBackup={restoreBackupPayload}
                  onForceResyncHistory={forceResyncHistory}
                  onWipeIndexedDb={wipeIndexedDbAndResync}
                  userEmail={user.email || undefined}
                  onSignOut={handleSignOut}
                />
              )}
            </Suspense>
          </div>
        )}
      </main>

      {mobileMenuOpen && (
        <div className="fixed inset-0 z-50 flex justify-end bg-slate-950/80 backdrop-blur-sm md:hidden">
          <div className="flex h-full w-72 flex-col border-l border-slate-800 bg-slate-900 p-5 shadow-2xl">
            <div className="flex items-center justify-between border-b border-slate-800 pb-3">
              <div className="flex items-center gap-2">
                <Activity className="h-5 w-5 text-cyan-400" />
                <span className="font-bold text-white">Libre2Clock</span>
              </div>
              <button
                onClick={() => setMobileMenuOpen(false)}
                className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-800 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            {user && (
              <div className="mt-4 space-y-1.5">
                <div className="px-2 text-[11px] font-semibold uppercase tracking-wider text-slate-500">
                  {t('Navegación', 'Navigation')}
                </div>
                {[
                  { id: 'dashboard', label: t('Dashboard', 'Dashboard'), icon: Activity },
                  { id: 'insulin', label: t('Insulina & Bolo', 'Insulin & Bolus'), icon: Syringe },
                  { id: 'capillary', label: t('Capilares', 'Capillaries'), icon: Droplet },
                  { id: 'agp', label: t('Informes', 'Reports'), icon: FileBarChart },
                  { id: 'sensors', label: t('Sensores', 'Sensors'), icon: Cpu },
                  { id: 'settings', label: t('Ajustes & SOS', 'Settings & SOS'), icon: Sliders }
                ].map((item) => {
                  const Icon = item.icon;
                  const active = activeTab === item.id;
                  return (
                    <button
                      key={item.id}
                      onClick={() => {
                        setActiveTab(item.id as Tab);
                        setMobileMenuOpen(false);
                      }}
                      className={`flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-xs font-semibold transition ${
                        active
                          ? 'bg-cyan-500 text-slate-950'
                          : 'text-slate-300 hover:bg-slate-800'
                      }`}
                    >
                      <Icon className="h-4 w-4" />
                      {item.label}
                    </button>
                  );
                })}
              </div>
            )}

            <div className="mt-auto space-y-2 border-t border-slate-800 pt-4">
              {user && (
                <>
                  <button
                    onClick={() => {
                      void forceResyncHistory();
                      setMobileMenuOpen(false);
                    }}
                    className="flex w-full items-center gap-2.5 rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-xs text-slate-200"
                  >
                    <RefreshCw className="h-4 w-4 text-cyan-400" />
                    {t('Refrescar historial', 'Refresh history')}
                  </button>
                  <button
                    onClick={() => {
                      setMobileMenuOpen(false);
                      setConfirmWipeCache(true);
                    }}
                    className="flex w-full items-center gap-2.5 rounded-xl border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-200"
                  >
                    <Trash2 className="h-4 w-4 text-amber-400" />
                    {t('Borrar caché', 'Wipe cache')}
                  </button>
                  <button
                    onClick={() => {
                      setMobileMenuOpen(false);
                      setShowDirectModal(true);
                    }}
                    className="flex w-full items-center gap-2.5 rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-xs text-slate-200"
                  >
                    <RefreshCw className="h-4 w-4 text-cyan-400" />
                    {t('Fuente Directa', 'Direct Source')}
                  </button>
                </>
              )}
              <button
                onClick={() => {
                  setMobileMenuOpen(false);
                  setShowFbModal(true);
                }}
                className="flex w-full items-center gap-2.5 rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-xs text-slate-200"
              >
                <Settings className="h-4 w-4 text-slate-400" />
                {t('Configuración Firebase', 'Firebase Settings')}
              </button>
              {user && (
                <button
                  onClick={() => {
                    setMobileMenuOpen(false);
                    void handleSignOut();
                  }}
                  className="flex w-full items-center gap-2.5 rounded-xl border border-rose-500/30 bg-rose-500/10 px-3 py-2 text-xs font-medium text-rose-300"
                >
                  <LogOut className="h-4 w-4" />
                  {t('Cerrar sesión', 'Sign out')}
                </button>
              )}
            </div>
          </div>
        </div>
      )}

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
                    await wipeIndexedDbAndResync();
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
    </div>
  );
}

export default App;
