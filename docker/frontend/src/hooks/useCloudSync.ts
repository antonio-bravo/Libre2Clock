import { useEffect, useMemo, useState } from 'react';
import { User } from 'firebase/auth';
import {
  collection,
  doc,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  orderBy,
  query,
  setDoc,
  writeBatch
} from 'firebase/firestore';
import { getFirebaseServices } from '../lib/firebase';
import {
  CapillaryMeasurement,
  CloudSettings,
  GlucoseMeasurement,
  InsulinDose,
  SensorLog
} from '../types';
import {
  getCalibratedValue,
  getMeasurementEpochMs,
  getRawGlucoseValue
} from '../lib/glucoseProcessor';

export function useCloudSync(user: User | null, patientId: string, ownerUidOverride?: string) {
  const [settings, setSettings] = useState<CloudSettings>({});
  const [rawGlucose, setRawGlucose] = useState<GlucoseMeasurement[]>([]);
  const [doses, setDoses] = useState<InsulinDose[]>([]);
  const [capillaries, setCapillaries] = useState<CapillaryMeasurement[]>([]);
  const [sensorLogs, setSensorLogs] = useState<SensorLog[]>([]);
  const [discoveredPatients, setDiscoveredPatients] = useState<string[]>([]);
  const [syncStatus, setSyncStatus] = useState<'idle' | 'syncing' | 'connected' | 'error'>('idle');
  const [syncError, setSyncError] = useState<string | null>(null);

  const effectiveUid = ownerUidOverride || user?.uid || '';

  // Discover existing patientIds under users/{uid}/patients
  useEffect(() => {
    const services = getFirebaseServices();
    if (!services || !effectiveUid) {
      setDiscoveredPatients([]);
      return;
    }

    getDocs(collection(services.db, 'users', effectiveUid, 'patients'))
      .then((snap) => {
        const ids = snap.docs.map((d) => d.id);
        setDiscoveredPatients(ids);
      })
      .catch(() => {
        // Ignore if permissions or empty
      });
  }, [effectiveUid]);

  // Subscribe to Firestore collections in real time
  useEffect(() => {
    const services = getFirebaseServices();
    if (!services || !user || !effectiveUid || !patientId) {
      setSyncStatus('idle');
      return;
    }

    setSyncStatus('syncing');
    setSyncError(null);
    const { db } = services;
    const basePath = ['users', effectiveUid, 'patients', patientId] as const;

    const unsubSettings = onSnapshot(
      doc(db, ...basePath, 'config', 'settings'),
      (snap) => {
        if (snap.exists()) {
          setSettings(snap.data() as CloudSettings);
        }
        setSyncStatus('connected');
      },
      (err) => {
        setSyncError(err.message);
        setSyncStatus('error');
      }
    );

    const historyQuery = query(
      collection(db, ...basePath, 'glucose_history'),
      orderBy('sort_epoch_ms', 'desc'),
      limit(2500)
    );
    const unsubGlucose = onSnapshot(
      historyQuery,
      (snap) => {
        const items = snap.docs.map((d) => ({
          id: d.id,
          ...(d.data() as GlucoseMeasurement)
        }));
        setRawGlucose(items);
        setSyncStatus('connected');
      },
      (err) => {
        setSyncError(err.message);
        setSyncStatus('error');
      }
    );

    const unsubDoses = onSnapshot(
      collection(db, ...basePath, 'insulin_doses'),
      (snap) => {
        const items = snap.docs
          .map((d) => d.data() as InsulinDose)
          .filter((d) => !d.isDeleted)
          .sort((a, b) => b.timestamp.localeCompare(a.timestamp));
        setDoses(items);
      },
      (err) => setSyncError(err.message)
    );

    const unsubCaps = onSnapshot(
      collection(db, ...basePath, 'capillary_readings'),
      (snap) => {
        const items = snap.docs
          .map((d) => d.data() as CapillaryMeasurement)
          .filter((c) => !c.isDeleted)
          .sort((a, b) => b.timestamp.localeCompare(a.timestamp));
        setCapillaries(items);
      },
      (err) => setSyncError(err.message)
    );

    const unsubSensors = onSnapshot(
      collection(db, ...basePath, 'sensor_logs'),
      (snap) => {
        const items = snap.docs
          .map((d) => d.data() as SensorLog)
          .filter((s) => !s.isDeleted)
          .sort((a, b) => b.startDate.localeCompare(a.startDate));
        setSensorLogs(items);
      },
      (err) => setSyncError(err.message)
    );

    return () => {
      unsubSettings();
      unsubGlucose();
      unsubDoses();
      unsubCaps();
      unsubSensors();
    };
  }, [user, effectiveUid, patientId]);

  // Apply calibration rules to all glucose readings
  const calibratedGlucose = useMemo(() => {
    return rawGlucose
      .map((m) => {
        const ms = getMeasurementEpochMs(m);
        const raw = getRawGlucoseValue(m);
        const calibrated = getCalibratedValue(raw, ms, settings, capillaries);
        return {
          ...m,
          sort_epoch_ms: ms,
          ValueInMgPerDl: raw,
          Value: raw,
          calibratedValue: calibrated
        };
      })
      .sort((a, b) => (b.sort_epoch_ms ?? 0) - (a.sort_epoch_ms ?? 0));
  }, [rawGlucose, settings, capillaries]);

  const addInsulinDose = async (dose: Omit<InsulinDose, 'id' | 'updatedAtMs'>) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    const id = crypto.randomUUID();
    const payload: InsulinDose = {
      ...dose,
      id,
      updatedAtMs: Date.now(),
      isDeleted: false
    };
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'insulin_doses', id),
      payload,
      { merge: true }
    );
  };

  const deleteInsulinDose = async (dose: InsulinDose) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'insulin_doses', dose.id),
      { ...dose, isDeleted: true, updatedAtMs: Date.now() },
      { merge: true }
    );
  };

  const addCapillaryReading = async (reading: Omit<CapillaryMeasurement, 'id' | 'updatedAtMs'>) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    const id = crypto.randomUUID();
    const payload: CapillaryMeasurement = {
      ...reading,
      id,
      updatedAtMs: Date.now(),
      isDeleted: false
    };
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'capillary_readings', id),
      payload,
      { merge: true }
    );
  };

  const deleteCapillaryReading = async (reading: CapillaryMeasurement) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'capillary_readings', reading.id),
      { ...reading, isDeleted: true, updatedAtMs: Date.now() },
      { merge: true }
    );
  };

  const saveCloudSettings = async (nextSettings: CloudSettings) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'config', 'settings'),
      { ...nextSettings, settingsUpdatedAtMs: Date.now() },
      { merge: true }
    );
  };

  const saveSensorLog = async (sensor: SensorLog) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride || !sensor.serialNumber) return;
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'sensor_logs', sensor.serialNumber),
      { ...sensor, updatedAtMs: Date.now(), isDeleted: false },
      { merge: true }
    );
  };

  const deleteSensorLog = async (sensor: SensorLog) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride || !sensor.serialNumber) return;
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'sensor_logs', sensor.serialNumber),
      { ...sensor, isDeleted: true, updatedAtMs: Date.now() },
      { merge: true }
    );
  };

  const pushGlucoseReadings = async (readings: GlucoseMeasurement[]) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride || readings.length === 0) return;

    const coll = collection(services.db, 'users', user.uid, 'patients', patientId, 'glucose_history');
    const chunks: GlucoseMeasurement[][] = [];
    for (let i = 0; i < readings.length; i += 400) {
      chunks.push(readings.slice(i, i + 400));
    }

    for (const chunk of chunks) {
      const batch = writeBatch(services.db);
      for (const m of chunk) {
        const ms = getMeasurementEpochMs(m);
        const val = getRawGlucoseValue(m);
        if (!ms || !val) continue;
        const epochSec = Math.floor(ms / 1000);
        const docRef = doc(coll, `${epochSec}-${val}`);
        batch.set(
          docRef,
          {
            ...m,
            Value: val,
            ValueInMgPerDl: val,
            sort_epoch_ms: ms
          },
          { merge: true }
        );
      }
      await batch.commit();
    }
  };

  const redeemShareInvite = async (code: string) => {
    const services = getFirebaseServices();
    if (!services || !user) throw new Error('Debes iniciar sesión primero');
    const normalized = code.trim().toUpperCase();
    const inviteRef = doc(services.db, 'share_invites', normalized);
    const snap = await getDoc(inviteRef);
    if (!snap.exists()) throw new Error('Código de invitación no encontrado');
    const invite = snap.data() as {
      ownerUid: string;
      patientId: string;
      patientName?: string;
      isUsed?: boolean;
    };
    if (invite.isUsed) throw new Error('Este código ya fue utilizado');

    await setDoc(
      doc(services.db, 'users', invite.ownerUid, 'followers', user.uid),
      {
        uid: user.uid,
        email: user.email || '',
        displayName: user.displayName || 'Seguidor Web',
        active: true,
        addedAt: Date.now()
      },
      { merge: true }
    );
    await setDoc(inviteRef, { isUsed: true }, { merge: true });

    return {
      patientUid: invite.ownerUid,
      patientId: invite.patientId,
      patientName: invite.patientName
    };
  };

  return {
    settings,
    glucose: calibratedGlucose,
    doses,
    capillaries,
    sensorLogs,
    discoveredPatients,
    syncStatus,
    syncError,
    isReadOnly: Boolean(ownerUidOverride),
    addInsulinDose,
    deleteInsulinDose,
    addCapillaryReading,
    deleteCapillaryReading,
    saveCloudSettings,
    saveSensorLog,
    deleteSensorLog,
    pushGlucoseReadings,
    redeemShareInvite
  };
}
