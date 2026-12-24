import { useEffect, useMemo, useRef, useState } from 'react';
import { User } from 'firebase/auth';
import {
  Bytes,
  collection,
  deleteDoc,
  doc,
  documentId,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  setDoc,
  startAfter,
  where,
  writeBatch,
  type Query,
  type QueryDocumentSnapshot
} from 'firebase/firestore';
import { getFirebaseServices } from '../lib/firebase';
import {
  CapillaryMeasurement,
  CloudSettings,
  FollowerInfo,
  GlucoseMeasurement,
  InsulinDose,
  SensorLog,
  ShareInviteInfo
} from '../types';
import {
  decodeGlucoseBucket,
  encodeGlucoseBucket,
  monthKeyUtc,
  recentMonthKeysUtc
} from '../lib/glucoseBinaryCodec';
import {
  buildCalibrationContext,
  getCalibratedValue,
  getMeasurementEpochMs,
  getRawGlucoseValue
} from '../lib/glucoseProcessor';
import {
  clearCachedGlucose,
  loadCachedGlucose,
  saveCachedGlucose,
  wipeHistoryCacheDatabase
} from '../lib/historyCache';

export function useCloudSync(user: User | null, patientId: string, ownerUidOverride?: string) {
  const [settings, setSettings] = useState<CloudSettings>({});
  const [rawGlucose, setRawGlucose] = useState<GlucoseMeasurement[]>([]);
  const [doses, setDoses] = useState<InsulinDose[]>([]);
  const [capillaries, setCapillaries] = useState<CapillaryMeasurement[]>([]);
  const [sensorLogs, setSensorLogs] = useState<SensorLog[]>([]);
  const [followers, setFollowers] = useState<FollowerInfo[]>([]);
  const [shareInvites, setShareInvites] = useState<ShareInviteInfo[]>([]);
  const [discoveredPatients, setDiscoveredPatients] = useState<string[]>([]);
  const [syncStatus, setSyncStatus] = useState<'idle' | 'syncing' | 'connected' | 'error'>('idle');
  const [syncError, setSyncError] = useState<string | null>(null);
  const [syncLoadedCount, setSyncLoadedCount] = useState(0);
  const [isRevoked, setIsRevoked] = useState(false);
  const [syncNonce, setSyncNonce] = useState(0);
  const syncModeRef = useRef<'cache' | 'incremental' | 'full'>('cache');
  const prevTargetRef = useRef<string>('');

  const effectiveUid = ownerUidOverride || user?.uid || '';

  // Watch follower access when in read-only follower mode
  useEffect(() => {
    const services = getFirebaseServices();
    if (!services || !user || !ownerUidOverride) {
      setIsRevoked(false);
      return;
    }
    setIsRevoked(false);
    const followerDocRef = doc(services.db, 'users', ownerUidOverride, 'followers', user.uid);
    const unsub = onSnapshot(
      followerDocRef,
      (snap) => {
        if (!snap.exists() || snap.data()?.active === false) {
          setIsRevoked(true);
        }
      },
      (err) => {
        if (err?.code === 'permission-denied') {
          setIsRevoked(true);
        }
      }
    );
    return () => unsub();
  }, [user, ownerUidOverride]);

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
    setSyncLoadedCount(0);
    const targetKey = `${effectiveUid}_${patientId}`;
    if (prevTargetRef.current && prevTargetRef.current !== targetKey) {
      setRawGlucose([]);
    }
    prevTargetRef.current = targetKey;

    const syncMode = syncModeRef.current;
    syncModeRef.current = 'cache';
    const { db } = services;
    const basePath = ['users', effectiveUid, 'patients', patientId] as const;

    let historySyncReady = false;
    let unsubGlucoseFn: (() => void) | null = null;

    const unsubSettings = onSnapshot(
      doc(db, ...basePath, 'config', 'settings'),
      (snap) => {
        if (snap.exists()) {
          setSettings(snap.data() as CloudSettings);
        }
        if (historySyncReady) {
          setSyncStatus('connected');
        }
      },
      (err) => {
        setSyncError(err.message);
        setSyncStatus('error');
      }
    );

    const historyColl = collection(db, ...basePath, 'glucose_history');
    const bucketsColl = collection(db, ...basePath, 'glucose_buckets');

    const getDocKey = (item: GlucoseMeasurement) => {
      const ms = getMeasurementEpochMs(item);
      const raw = getRawGlucoseValue(item);
      if (ms > 0 && raw > 0) return `${Math.floor(ms / 1000)}-${raw}`;
      return item.id || `${ms}-${raw}`;
    };

    const mergeGlucoseDocs = (
      incoming: GlucoseMeasurement[],
      persistToCache = false,
      markFull90d = false
    ) => {
      if (incoming.length === 0 && !persistToCache) return;
      setRawGlucose((prev) => {
        const cutoff90dMs = Date.now() - 90 * 86_400_000;
        const map = new Map<string, GlucoseMeasurement>();
        for (const item of prev) {
          map.set(getDocKey(item), item);
        }
        for (const item of incoming) {
          map.set(getDocKey(item), item);
        }
        const merged = Array.from(map.values()).filter((item) => {
          const ms = getMeasurementEpochMs(item);
          return ms === 0 || ms >= cutoff90dMs;
        });
        if (persistToCache) {
          saveCachedGlucose(effectiveUid, patientId, merged, Date.now(), markFull90d || historySyncReady);
        }
        return merged;
      });
    };

    // Load from IndexedDB first (<10ms), then attach minimal real-time listener + delta gap-fill
    let cancelled = false;
    (async () => {
      const nowMs = Date.now();
      const cutoff90dMs = nowMs - 90 * 86_400_000;
      const cutoff6hMs = nowMs - 6 * 3600_000;
      const cutoff6hSec = Math.floor(cutoff6hMs / 1000);
      const maxValidFutureMs = nowMs + 2 * 60_000;

      const cached = await loadCachedGlucose(effectiveUid, patientId);
      if (cancelled) return;

      let newestCachedMs = 0;
      if (cached && cached.docs.length > 0) {
        mergeGlucoseDocs(cached.docs, false);
        for (const docItem of cached.docs) {
          const ms = getMeasurementEpochMs(docItem);
          if (ms > newestCachedMs && ms <= maxValidFutureMs && getRawGlucoseValue(docItem) > 0) {
            newestCachedMs = ms;
          }
        }
      }

      // Anchor real-time listener to newest cached reading (if within 6h) to minimize Firestore reads
      const liveStartSec =
        newestCachedMs >= cutoff6hMs
          ? Math.max(cutoff6hSec, Math.floor(newestCachedMs / 1000) - 300)
          : Math.floor(cutoff6hSec / 900) * 900;

      const liveHistoryQuery = query(
        historyColl,
        where(documentId(), '>=', String(liveStartSec)),
        where(documentId(), '<', '2000000000')
      );

      unsubGlucoseFn = onSnapshot(
        liveHistoryQuery,
        (snap) => {
          const items = snap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as GlucoseMeasurement)
          }));
          if (items.length > 0) {
            mergeGlucoseDocs(items, historySyncReady, historySyncReady);
          }
          if (historySyncReady && !snap.metadata.fromCache) {
            setSyncStatus('connected');
          }
        },
        (err) => {
          setSyncError(err.message);
          setSyncStatus('error');
        }
      );

      // If cache is already fresh (within 6h) and user didn't click Refresh/Wipe, we're done with 0 extra reads!
      if (syncMode === 'cache' && cached && cached.docs.length > 0 && newestCachedMs >= cutoff6hMs) {
        historySyncReady = true;
        setSyncStatus('connected');
        return;
      }

      const stopAtMs =
        cached && cached.docs.length > 0 && newestCachedMs > cutoff90dMs && syncMode !== 'full'
          ? Math.max(cutoff90dMs, newestCachedMs - 300_000)
          : cutoff90dMs;
      const startSec = Math.floor(stopAtMs / 1000);

      const accumulated: GlucoseMeasurement[] = [];
      let fetchedAny = false;
      let totalLoaded = 0;
      let newestBucketMs = 0;

      // 1. Fast path: fetch compressed monthly binary buckets in parallel (3-4 docs for 90d, or only missed months)
      const needsFullBuckets = syncMode === 'full' || !cached || cached.docs.length === 0;
      const hasMultiDayGap = newestCachedMs > 0 && nowMs - newestCachedMs > 86_400_000;
      if (needsFullBuckets || hasMultiDayGap) {
        const daysToFetch = needsFullBuckets
          ? 90
          : Math.min(90, Math.ceil((nowMs - newestCachedMs) / 86_400_000) + 1);
        const monthKeys = recentMonthKeysUtc(nowMs, daysToFetch);
        const bucketSnaps = await Promise.all(
          monthKeys.map((key) => getDoc(doc(bucketsColl, key)).catch(() => null))
        );
        for (const snap of bucketSnaps) {
          if (cancelled) break;
          if (!snap || !snap.exists()) continue;
          const payload = snap.data()?.payload as Bytes | undefined;
          if (!payload || typeof payload.toUint8Array !== 'function') continue;
          const decoded = await decodeGlucoseBucket(payload.toUint8Array());
          if (decoded.length > 0) {
            accumulated.push(...decoded);
            fetchedAny = true;
            totalLoaded += decoded.length;
            const maxSec = Number(snap.data()?.maxEpochSec || 0);
            const maxMs = maxSec > 0 ? maxSec * 1000 : getMeasurementEpochMs(decoded[decoded.length - 1]);
            if (maxMs > newestBucketMs) newestBucketMs = maxMs;
          }
        }
        if (totalLoaded > 0) {
          setSyncLoadedCount(totalLoaded);
        }
      }

      const tailStartSec =
        newestBucketMs > 0
          ? Math.floor(Math.max(stopAtMs, newestBucketMs - 300_000) / 1000)
          : startSec;

      let lastDoc: QueryDocumentSnapshot | null = null;
      for (let page = 0; page < 200; page++) {
        if (cancelled) break;
        const q: Query = lastDoc
          ? query(
              historyColl,
              where(documentId(), '>=', String(tailStartSec)),
              where(documentId(), '<', '2000000000'),
              startAfter(lastDoc),
              limit(1000)
            )
          : query(
              historyColl,
              where(documentId(), '>=', String(tailStartSec)),
              where(documentId(), '<', '2000000000'),
              limit(1000)
            );
        const snap = await getDocs(q);
        if (cancelled || snap.empty) break;
        const items = snap.docs.map((d) => ({
          id: d.id,
          ...(d.data() as GlucoseMeasurement)
        }));
        const inWindow = items.filter((item) => {
          const ms = getMeasurementEpochMs(item);
          return ms === 0 || ms >= cutoff90dMs;
        });
        accumulated.push(...inWindow);
        fetchedAny = true;
        totalLoaded += inWindow.length;
        if (page % 3 === 0 || snap.docs.length < 1000) {
          setSyncLoadedCount(totalLoaded);
        }
        lastDoc = snap.docs[snap.docs.length - 1];
        if (snap.docs.length < 1000) break;
        await new Promise((resolve) => setTimeout(resolve, 0));
      }

      // 3. Safety net: if still no recent reading (e.g. sensor offline >6h), fetch the single latest doc
      if (!cancelled && accumulated.length === 0 && newestCachedMs === 0) {
        const latestSnap = await getDocs(
          query(historyColl, where(documentId(), '<', '2000000000'), orderBy(documentId(), 'desc'), limit(1))
        ).catch(() => null);
        if (latestSnap && !latestSnap.empty) {
          const latestItems = latestSnap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as GlucoseMeasurement)
          }));
          accumulated.push(...latestItems);
          fetchedAny = true;
          totalLoaded += latestItems.length;
        }
      }

      if (!cancelled) {
        setSyncLoadedCount(totalLoaded);
        historySyncReady = true;
        if (accumulated.length > 0 || fetchedAny) {
          mergeGlucoseDocs(accumulated, true, true);
        }
        setSyncStatus('connected');
      }
    })().catch((err) => {
      if (!cancelled) {
        setSyncError(`Error cargando historial 90d: ${err instanceof Error ? err.message : String(err)}`);
        setSyncStatus('error');
      }
    });

    const unsubDoses = onSnapshot(
      collection(db, ...basePath, 'insulin_doses'),
      (snap) => {
        const items = snap.docs
          .map((d) => d.data() as InsulinDose)
          .filter((d) => !d.isDeleted)
          .sort((a, b) => (b.timestamp || '').localeCompare(a.timestamp || ''));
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

    const unsubFollowers = !ownerUidOverride
      ? onSnapshot(
          collection(db, 'users', user.uid, 'followers'),
          (snap) => {
            const items = snap.docs.map((d) => ({
              uid: d.id,
              ...(d.data() as Omit<FollowerInfo, 'uid'>)
            }));
            setFollowers(items);
          },
          () => {}
        )
      : () => {};

    const unsubInvites = !ownerUidOverride
      ? onSnapshot(
          query(collection(db, 'share_invites'), where('ownerUid', '==', user.uid)),
          (snap) => {
            const items = snap.docs
              .map((d) => ({ code: d.id, ...(d.data() as Omit<ShareInviteInfo, 'code'>) }))
              .sort((a, b) => (b.createdAtMs ?? 0) - (a.createdAtMs ?? 0));
            setShareInvites(items);
          },
          () => {}
        )
      : () => {};

    return () => {
      cancelled = true;
      unsubSettings();
      unsubGlucoseFn?.();
      unsubDoses();
      unsubCaps();
      unsubSensors();
      unsubFollowers();
      unsubInvites();
    };
  }, [user, effectiveUid, patientId, syncNonce]);

  // Apply calibration rules to all glucose readings (matching Android GlucoseProcessor.kt)
  const calibratedGlucose = useMemo(() => {
    const activeSensor = sensorLogs.find((s) => !s.endDate && !s.isDeleted) || sensorLogs[0];
    const activeSensorSn = activeSensor?.serialNumber ?? null;
    const isDefaultOffset =
      (settings.glucoseOffset ?? 0) === 0 &&
      (!settings.glucoseOffsetRanges || settings.glucoseOffsetRanges.length === 0) &&
      !settings.autoAdjustEnabled &&
      (settings.autoRangeOffsetMode ?? 'OFF') === 'OFF';
    const ctx = isDefaultOffset
      ? null
      : buildCalibrationContext(settings, capillaries, sensorLogs, activeSensorSn);

    return rawGlucose
      .map((m) => {
        const ms = getMeasurementEpochMs(m);
        const raw = getRawGlucoseValue(m);
        const calibrated =
          isDefaultOffset && typeof m.calibratedValue === 'number' && m.calibratedValue > 0
            ? m.calibratedValue
            : getCalibratedValue(raw, ms, settings, capillaries, ctx ?? undefined);
        return {
          ...m,
          sort_epoch_ms: ms,
          ValueInMgPerDl: raw,
          Value: raw,
          calibratedValue: calibrated
        };
      })
      .sort((a, b) => (b.sort_epoch_ms ?? 0) - (a.sort_epoch_ms ?? 0));
  }, [rawGlucose, settings, capillaries, sensorLogs]);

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

  const updateInsulinDose = async (dose: InsulinDose) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) return;
    const payload: InsulinDose = {
      ...dose,
      updatedAtMs: Date.now(),
      isDeleted: false
    };
    await setDoc(
      doc(services.db, 'users', user.uid, 'patients', patientId, 'insulin_doses', dose.id),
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

    const basePatient = doc(services.db, 'users', user.uid, 'patients', patientId);
    const coll = collection(basePatient, 'glucose_history');
    const bucketsColl = collection(basePatient, 'glucose_buckets');

    // Group by UTC month and upload compressed binary buckets
    const byMonth = new Map<string, GlucoseMeasurement[]>();
    for (const m of readings) {
      const ms = getMeasurementEpochMs(m);
      const val = getRawGlucoseValue(m);
      if (!ms || !val) continue;
      const key = monthKeyUtc(ms);
      const list = byMonth.get(key);
      if (list) list.push(m);
      else byMonth.set(key, [m]);
    }
    await Promise.all(
      Array.from(byMonth.entries()).map(async ([monthKey, items]) => {
        const encoded = await encodeGlucoseBucket(items);
        let minSec = Number.MAX_SAFE_INTEGER;
        let maxSec = 0;
        for (const it of items) {
          const sec = Math.floor(getMeasurementEpochMs(it) / 1000);
          if (sec < minSec) minSec = sec;
          if (sec > maxSec) maxSec = sec;
        }
        await setDoc(doc(bucketsColl, monthKey), {
          format: 'L2C1_GZIP',
          month: monthKey,
          count: items.length,
          minEpochSec: minSec === Number.MAX_SAFE_INTEGER ? 0 : minSec,
          maxEpochSec: maxSec,
          updatedAtMs: Date.now(),
          payload: Bytes.fromUint8Array(encoded)
        });
      })
    );

    // Also push recent 24h to glucose_history for real-time listeners
    const liveCutoffMs = Date.now() - 86_400_000;
    const recentReadings = readings.filter((m) => getMeasurementEpochMs(m) >= liveCutoffMs);
    const chunks: GlucoseMeasurement[][] = [];
    for (let i = 0; i < recentReadings.length; i += 400) {
      chunks.push(recentReadings.slice(i, i + 400));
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
            sort_epoch_ms: epochSec
          },
          { merge: true }
        );
      }
      await batch.commit();
    }
  };

  const redeemShareInvite = async (code: string, userOverride?: User) => {
    const services = getFirebaseServices();
    const activeUser = userOverride || user;
    if (!services || !activeUser) throw new Error('Debes iniciar sesión primero');
    const normalized = code.trim().toUpperCase();
    const inviteRef = doc(services.db, 'share_invites', normalized);

    return runTransaction(services.db, async (tx) => {
      const snap = await tx.get(inviteRef);
      if (!snap.exists()) throw new Error('Código de invitación no encontrado');
      const invite = snap.data() as {
        ownerUid: string;
        patientId: string;
        patientName?: string;
        label?: string;
        isUsed?: boolean;
        active?: boolean;
        expiresAtMs?: number | null;
        multiUse?: boolean;
      };
      if (invite.active === false) {
        throw new Error('Esta invitación ya no está activa');
      }
      if (invite.isUsed && !invite.multiUse) {
        throw new Error('Este código de un solo uso ya fue utilizado');
      }
      if (invite.expiresAtMs && invite.expiresAtMs < Date.now()) {
        throw new Error('Este código de invitación ha caducado');
      }

      const followerRef = doc(services.db, 'users', invite.ownerUid, 'followers', activeUser.uid);
      tx.set(
        followerRef,
        {
          uid: activeUser.uid,
          followerUid: activeUser.uid,
          email: activeUser.email || '',
          displayName:
            activeUser.displayName ||
            invite.label ||
            (invite.multiUse ? 'Contenedor Web (Solo Lectura)' : 'Seguidor Web'),
          label: invite.label || 'Contenedor Web',
          active: true,
          addedAt: Date.now(),
          createdAtMs: Date.now()
        },
        { merge: true }
      );
      if (!invite.multiUse) {
        tx.set(
          inviteRef,
          {
            isUsed: true,
            usedByUid: activeUser.uid,
            usedAtMs: Date.now()
          },
          { merge: true }
        );
      }

      return {
        patientUid: invite.ownerUid,
        patientId: invite.patientId,
        patientName: invite.patientName || invite.label
      };
    });
  };

  const generateShareInvite = async (multiUse: boolean = false): Promise<string> => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) {
      throw new Error('No autorizado para generar invitaciones');
    }
    const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    let code = '';
    for (let i = 0; i < 6; i++) {
      code += chars[Math.floor(Math.random() * chars.length)];
    }
    await setDoc(doc(services.db, 'share_invites', code), {
      code,
      ownerUid: user.uid,
      patientId,
      patientName: settings.patientName || user.displayName || 'Paciente',
      createdAtMs: Date.now(),
      isUsed: false,
      multiUse
    });
    return code;
  };

  const revokeFollower = async (followerUid: string) => {
    const services = getFirebaseServices();
    if (!services || !user || ownerUidOverride) return;
    await deleteDoc(doc(services.db, 'users', user.uid, 'followers', followerUid));
  };

  const deleteShareInvite = async (code: string) => {
    const services = getFirebaseServices();
    if (!services || !user || ownerUidOverride) return;
    await deleteDoc(doc(services.db, 'share_invites', code));
  };

  const restoreBackupPayload = async (payload: Record<string, unknown>) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride) {
      throw new Error('No autorizado para restaurar datos');
    }
    const base = ['users', user.uid, 'patients', patientId] as const;

    // 1. Settings
    const settingsKeys = [
      'glucoseOffset',
      'glucoseOffsetRanges',
      'autoAdjustEnabled',
      'autoRangeOffsetMode',
      'rapidDurationMins',
      'slowDurationMins',
      'icRuleConstant',
      'isfRuleConstant',
      'manualTdi',
      'manualIsf',
      'tdiCalculationDays',
      'targetGlucose',
      'lowGlucoseThreshold',
      'highGlucoseThreshold',
      'deductIobForBolus',
      'glucoseUnit',
      'bolusTimeProfiles',
      'patientName'
    ];
    const nextSettings: Record<string, unknown> = { settingsUpdatedAtMs: Date.now() };
    for (const k of settingsKeys) {
      if (payload[k] !== undefined) nextSettings[k] = payload[k];
    }
    await setDoc(doc(services.db, ...base, 'config', 'settings'), nextSettings, { merge: true });

    // 2. Insulin doses
    if (Array.isArray(payload.insulinDoses)) {
      const dosesArr = payload.insulinDoses as InsulinDose[];
      for (let i = 0; i < dosesArr.length; i += 400) {
        const batch = writeBatch(services.db);
        for (const d of dosesArr.slice(i, i + 400)) {
          if (!d.id) continue;
          batch.set(doc(services.db, ...base, 'insulin_doses', d.id), d, { merge: true });
        }
        await batch.commit();
      }
    }

    // 3. Capillary readings
    if (Array.isArray(payload.capillaryReadings)) {
      const capArr = payload.capillaryReadings as CapillaryMeasurement[];
      for (let i = 0; i < capArr.length; i += 400) {
        const batch = writeBatch(services.db);
        for (const c of capArr.slice(i, i + 400)) {
          if (!c.id) continue;
          batch.set(doc(services.db, ...base, 'capillary_readings', c.id), c, { merge: true });
        }
        await batch.commit();
      }
    }

    // 4. Sensor logs
    if (Array.isArray(payload.sensorLogs)) {
      const senArr = payload.sensorLogs as SensorLog[];
      for (let i = 0; i < senArr.length; i += 400) {
        const batch = writeBatch(services.db);
        for (const s of senArr.slice(i, i + 400)) {
          if (!s.serialNumber) continue;
          batch.set(doc(services.db, ...base, 'sensor_logs', s.serialNumber), s, { merge: true });
        }
        await batch.commit();
      }
    }

    // 5. Glucose archive
    if (Array.isArray(payload.historicalGlucoseArchive)) {
      await pushGlucoseReadings(payload.historicalGlucoseArchive as GlucoseMeasurement[]);
    }
  };

  return {
    settings,
    glucose: calibratedGlucose,
    doses,
    capillaries,
    sensorLogs,
    followers,
    shareInvites,
    discoveredPatients,
    syncStatus,
    syncError,
    syncLoadedCount,
    isReadOnly: Boolean(ownerUidOverride),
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
    forceResyncHistory: async () => {
      if (effectiveUid && patientId) {
        syncModeRef.current = 'incremental';
        setSyncNonce((n) => n + 1);
      }
    },
    wipeIndexedDbAndResync: async () => {
      syncModeRef.current = 'full';
      await wipeHistoryCacheDatabase();
      setRawGlucose([]);
      setSyncNonce((n) => n + 1);
    }
  };
}
