import { useEffect, useMemo, useRef, useState } from 'react';
import { User } from 'firebase/auth';
import {
  Bytes,
  collection,
  deleteDoc,
  doc,
  documentId,
  getDoc,
  getDocFromServer,
  getDocs,
  getDocsFromServer,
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
  getRawGlucoseValue,
  getTrendArrowNumber
} from '../lib/glucoseProcessor';
import {
  loadCachedGlucose,
  saveCachedGlucose,
  wipeHistoryCacheDatabase
} from '../lib/historyCache';

function normalizeGlucoseItem(item: GlucoseMeasurement): { key: string; ms: number; raw: number; norm: GlucoseMeasurement } {
  const ms = getMeasurementEpochMs(item);
  const raw = getRawGlucoseValue(item);
  const key = ms > 0 && raw > 0 ? `${Math.floor(ms / 1000)}-${raw}` : (item.id || `${ms}-${raw}`);
  const norm: GlucoseMeasurement =
    typeof item.sort_epoch_ms === 'number' &&
    item.sort_epoch_ms > 1e12 &&
    item.ValueInMgPerDl === raw &&
    item.Value === raw
      ? item
      : {
          ...item,
          sort_epoch_ms: ms,
          ValueInMgPerDl: raw,
          Value: raw
        };
  return { key, ms, raw, norm };
}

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
  const glucoseMapRef = useRef<Map<string, GlucoseMeasurement>>(new Map());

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
      glucoseMapRef.current = new Map();
      setRawGlucose([]);
    }
    prevTargetRef.current = targetKey;

    const syncMode = syncModeRef.current;
    syncModeRef.current = 'cache';
    const { db } = services;
    const basePath = ['users', effectiveUid, 'patients', patientId] as const;

    let historySyncReady = false;
    let hasFull90d = false;
    let liveCount = 0;
    let unsubGlucoseFn: (() => void) | null = null;
    let persistTimer: number | null = null;
    let pendingPersist = false;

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

    const flushCacheNow = (markFull90d: boolean) => {
      if (persistTimer !== null) {
        window.clearTimeout(persistTimer);
        persistTimer = null;
      }
      pendingPersist = false;
      const docs = Array.from(glucoseMapRef.current.values());
      void saveCachedGlucose(effectiveUid, patientId, docs, Date.now(), markFull90d);
    };

    const scheduleCacheFlush = (markFull90d: boolean) => {
      pendingPersist = true;
      if (persistTimer !== null) window.clearTimeout(persistTimer);
      persistTimer = window.setTimeout(() => {
        flushCacheNow(markFull90d);
      }, 2500);
    };

    const mergeGlucoseDocs = (
      incoming: GlucoseMeasurement[],
      persistMode: 'none' | 'debounced' | 'immediate' = 'none',
      markFull90d = false,
      prune90d = false
    ) => {
      const map = glucoseMapRef.current;
      const nowMs = Date.now();
      const cutoff90dMs = nowMs - 90 * 86_400_000;
      const maxValidFutureMs = nowMs + 2 * 60_000;
      let changed = false;

      for (const item of incoming) {
        const { key, ms, raw, norm } = normalizeGlucoseItem(item);
        if (ms <= 0 || raw <= 0 || ms < cutoff90dMs || ms > maxValidFutureMs) continue;
        const existing = map.get(key);
        if (
          !existing ||
          getRawGlucoseValue(existing) !== raw ||
          getTrendArrowNumber(existing) !== getTrendArrowNumber(norm) ||
          existing.calibratedValue !== norm.calibratedValue
        ) {
          map.set(key, norm);
          changed = true;
        }
      }

      if (prune90d) {
        for (const [k, v] of map.entries()) {
          const ms = v.sort_epoch_ms ?? 0;
          const raw = getRawGlucoseValue(v);
          if (ms <= 0 || raw <= 0 || ms < cutoff90dMs || ms > maxValidFutureMs) {
            map.delete(k);
            changed = true;
          }
        }
      }

      if (changed) {
        setRawGlucose(Array.from(map.values()));
      }

      if ((changed || persistMode === 'immediate') && persistMode !== 'none') {
        if (persistMode === 'immediate') {
          flushCacheNow(markFull90d);
        } else {
          scheduleCacheFlush(markFull90d);
        }
      }
    };

    const handleVisibilityOrHide = () => {
      if (pendingPersist && (document.visibilityState === 'hidden' || !document.hasFocus())) {
        flushCacheNow(hasFull90d);
      }
    };
    window.addEventListener('pagehide', handleVisibilityOrHide);
    document.addEventListener('visibilitychange', handleVisibilityOrHide);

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
        hasFull90d = Boolean(cached.full90dSynced);
        mergeGlucoseDocs(cached.docs, 'none', false, true);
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

      // Use documentId() ("<epochSec>-<value>") because Android writes @PropertyName("sort_epoch_ms")
      // without @get:, so Firestore docs from Android may store the field as epochSeconds instead of sort_epoch_ms.
      const liveHistoryQuery = query(
        historyColl,
        where(documentId(), '>=', String(liveStartSec)),
        where(documentId(), '<', '2000000000')
      );

      let initialLiveHandled = false;
      unsubGlucoseFn = onSnapshot(
        liveHistoryQuery,
        (snap) => {
          const docsToProcess = initialLiveHandled
            ? snap.docChanges().filter((c) => c.type !== 'removed').map((c) => c.doc)
            : snap.docs;
          initialLiveHandled = true;
          if (docsToProcess.length > 0) {
            liveCount += docsToProcess.length;
            const items = docsToProcess.map((d) => ({
              id: d.id,
              ...(d.data() as GlucoseMeasurement)
            }));
            mergeGlucoseDocs(items, historySyncReady ? 'debounced' : 'none', hasFull90d);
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

      // If 90d cache is complete and fresh (within 6h) and user didn't click Refresh/Wipe, 0 extra reads!
      const cacheAgeMs = cached?.syncedAtMs ? nowMs - cached.syncedAtMs : Number.MAX_SAFE_INTEGER;
      if (
        syncMode === 'cache' &&
        cached &&
        cached.docs.length > 0 &&
        hasFull90d &&
        newestCachedMs >= cutoff6hMs &&
        cacheAgeMs < 6 * 3600_000
      ) {
        historySyncReady = true;
        setSyncStatus('connected');
        return;
      }

      const stopAtMs =
        cached && cached.docs.length > 0 && hasFull90d && newestCachedMs > cutoff90dMs && syncMode !== 'full'
          ? Math.max(cutoff90dMs, newestCachedMs - 300_000)
          : cutoff90dMs;

      const accumulated: GlucoseMeasurement[] = [];
      const bucketDebug: string[] = [];
      const gapWindows: Array<{ startSec: number; endSec: number }> = [];
      let fetchedAny = false;
      let totalLoaded = 0;
      let newestBucketMs = 0;

      // 1. Fast path: fetch compressed monthly binary buckets in parallel (3-4 docs for 90d, or recent bucket on incremental/gap)
      const needsFullBuckets = syncMode === 'full' || !cached || cached.docs.length === 0 || !hasFull90d;
      const hasMultiDayGap = newestCachedMs > 0 && nowMs - newestCachedMs > 20 * 3600_000;
      if (needsFullBuckets || hasMultiDayGap || syncMode === 'incremental') {
        const daysToFetch = needsFullBuckets
          ? 90
          : syncMode === 'incremental' && !hasMultiDayGap
            ? 2
            : Math.min(90, Math.ceil((nowMs - newestCachedMs) / 86_400_000) + 1);
        const monthKeys = recentMonthKeysUtc(nowMs, daysToFetch);
        const bucketSnaps = await Promise.all(
          monthKeys.map((key) => {
            const ref = doc(bucketsColl, key);
            return (syncMode === 'cache' ? getDoc(ref) : getDocFromServer(ref).catch(() => getDoc(ref))).catch(
              () => null
            );
          })
        );
        for (let idx = 0; idx < monthKeys.length; idx++) {
          if (cancelled) break;
          const key = monthKeys[idx];
          const snap = bucketSnaps[idx];
          const [yy, mm] = key.split('-').map(Number);
          const monthStartMs = Date.UTC(yy, (mm || 1) - 1, 1);
          const monthEndMs = Math.min(nowMs, Date.UTC(yy, mm || 1, 1) - 1);
          const expectedStartMs = Math.max(cutoff90dMs, monthStartMs);

          if (!snap || !snap.exists()) {
            bucketDebug.push(`${key}:missing`);
            if (needsFullBuckets && monthEndMs > expectedStartMs) {
              gapWindows.push({
                startSec: Math.floor(expectedStartMs / 1000),
                endSec: Math.floor(monthEndMs / 1000) + 1
              });
            }
            continue;
          }
          const payload = snap.data()?.payload as Bytes | undefined;
          if (!payload || typeof payload.toUint8Array !== 'function') {
            bucketDebug.push(`${key}:nopayload`);
            if (needsFullBuckets && monthEndMs > expectedStartMs) {
              gapWindows.push({
                startSec: Math.floor(expectedStartMs / 1000),
                endSec: Math.floor(monthEndMs / 1000) + 1
              });
            }
            continue;
          }
          const decoded = await decodeGlucoseBucket(payload.toUint8Array());
          bucketDebug.push(`${key}:${decoded.length}`);
          if (decoded.length > 0) {
            accumulated.push(...decoded);
            fetchedAny = true;
            totalLoaded += decoded.length;

            // Find valid min/max bounds inside decoded bucket to detect truncated/partial buckets
            let minMs = Number.MAX_SAFE_INTEGER;
            let maxMs = 0;
            for (const dItem of decoded) {
              const ms = getMeasurementEpochMs(dItem);
              if (ms > 0 && ms <= maxValidFutureMs) {
                if (ms < minMs) minMs = ms;
                if (ms > maxMs) maxMs = ms;
              }
            }
            if (minMs === Number.MAX_SAFE_INTEGER) minMs = 0;

            const rawMax = Number(snap.data()?.maxEpochSec || 0);
            const declaredMaxMs = rawMax > 1e12 ? rawMax : rawMax > 0 ? rawMax * 1000 : 0;
            const effectiveMaxMs =
              declaredMaxMs > 0 && declaredMaxMs <= maxValidFutureMs
                ? Math.max(maxMs, declaredMaxMs)
                : maxMs;
            if (effectiveMaxMs > newestBucketMs) newestBucketMs = effectiveMaxMs;

            // If full 90d load and bucket does not cover the start of the month (e.g. capped at 5000 docs on upload),
            // backfill the missing earlier window directly from glucose_history.
            if (needsFullBuckets) {
              const toleranceMs = 24 * 3600_000;
              if (minMs === 0 || minMs > expectedStartMs + toleranceMs) {
                gapWindows.push({
                  startSec: Math.floor(expectedStartMs / 1000),
                  endSec: Math.floor(((minMs > 0 ? minMs : monthEndMs) + 300_000) / 1000)
                });
              }
              if (maxMs > 0 && monthEndMs > maxMs + toleranceMs) {
                gapWindows.push({
                  startSec: Math.floor(Math.max(expectedStartMs, maxMs - 300_000) / 1000),
                  endSec: Math.floor(monthEndMs / 1000) + 1
                });
              }
            }
          } else if (needsFullBuckets && monthEndMs > expectedStartMs) {
            gapWindows.push({
              startSec: Math.floor(expectedStartMs / 1000),
              endSec: Math.floor(monthEndMs / 1000) + 1
            });
          }
        }
        if (totalLoaded > 0) {
          setSyncLoadedCount(totalLoaded);
        }
      }

      const tailStartMs =
        syncMode === 'incremental' && hasFull90d && newestCachedMs > cutoff90dMs
          ? Math.max(cutoff90dMs, Math.min(newestCachedMs, newestBucketMs || newestCachedMs) - 300_000)
          : newestBucketMs > 0
            ? Math.max(stopAtMs, newestBucketMs - 300_000)
            : stopAtMs;
      const tailStartSec = Math.floor(Math.min(tailStartMs, nowMs - 300_000) / 1000);
      const maxValidFutureSec = Math.floor(maxValidFutureMs / 1000);
      // Exclusive upper bound so "<epochSec>-<val>" at exact maxValidFutureSec is included
      const upperBoundDocId = String(maxValidFutureSec + 1);

      // Merge any bucket-gap windows with the live tail window into non-overlapping ranges
      const rawWindows = [
        ...gapWindows,
        { startSec: tailStartSec, endSec: maxValidFutureSec + 1 }
      ].sort((a, b) => a.startSec - b.startSec);
      const mergedWindows: Array<{ startSec: number; endSec: number }> = [];
      for (const w of rawWindows) {
        if (w.endSec <= w.startSec) continue;
        const prev = mergedWindows[mergedWindows.length - 1];
        if (prev && w.startSec <= prev.endSec + 300) {
          prev.endSec = Math.max(prev.endSec, w.endSec);
        } else {
          mergedWindows.push({ ...w });
        }
      }

      let tailCount = 0;
      for (const win of mergedWindows) {
        if (cancelled) break;
        let lastDoc: QueryDocumentSnapshot | null = null;
        const winEndDocId = String(Math.min(win.endSec, maxValidFutureSec + 1));
        for (let page = 0; page < 200; page++) {
          if (cancelled) break;
          const q: Query = lastDoc
            ? query(
                historyColl,
                where(documentId(), '>=', String(win.startSec)),
                where(documentId(), '<', winEndDocId),
                startAfter(lastDoc),
                limit(1000)
              )
            : query(
                historyColl,
                where(documentId(), '>=', String(win.startSec)),
                where(documentId(), '<', winEndDocId),
                limit(1000)
              );
          const snap =
            syncMode === 'cache'
              ? await getDocs(q)
              : await getDocsFromServer(q).catch(() => getDocs(q));
          if (cancelled || snap.empty) break;
          const items = snap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as GlucoseMeasurement)
          }));
          const inWindow = items.filter((item) => {
            const ms = getMeasurementEpochMs(item);
            return ms > 0 && ms >= cutoff90dMs && ms <= maxValidFutureMs;
          });
          accumulated.push(...inWindow);
          fetchedAny = true;
          tailCount += inWindow.length;
          totalLoaded += inWindow.length;
          if (page % 3 === 0 || snap.docs.length < 1000) {
            setSyncLoadedCount(totalLoaded);
          }
          lastDoc = snap.docs[snap.docs.length - 1];
          if (snap.docs.length < 1000) break;
          await new Promise((resolve) => setTimeout(resolve, 0));
        }
      }

      // 3. Safety net: if tail returned 0 valid docs (e.g. sensor offline >6h or clock skew), fetch latest valid doc
      if (!cancelled && tailCount === 0) {
        const readLatest = async (q: Query) =>
          (syncMode === 'cache' ? getDocs(q) : getDocsFromServer(q).catch(() => getDocs(q))).catch(
            () => null
          );

        let latestSnap = await readLatest(
          query(
            historyColl,
            where(documentId(), '<', upperBoundDocId),
            orderBy(documentId(), 'desc'),
            limit(5)
          )
        );
        // Fallback if docs don't use "<epochSec>-<value>" IDs
        if (!latestSnap || latestSnap.empty) {
          latestSnap = await readLatest(
            query(
              historyColl,
              where('sort_epoch_ms', '<=', maxValidFutureSec),
              orderBy('sort_epoch_ms', 'desc'),
              limit(5)
            )
          );
        }
        if (latestSnap && !latestSnap.empty) {
          const latestItems = latestSnap.docs
            .map((d) => ({ id: d.id, ...(d.data() as GlucoseMeasurement) }))
            .filter((item) => {
              const ms = getMeasurementEpochMs(item);
              return ms > 0 && getRawGlucoseValue(item) > 0 && ms <= maxValidFutureMs;
            });
          if (latestItems.length > 0) {
            accumulated.push(...latestItems);
            fetchedAny = true;
            totalLoaded += latestItems.length;
          }
        }
      }

      if (!cancelled) {
        setSyncLoadedCount(totalLoaded);
        historySyncReady = true;
        hasFull90d = true;
        if (accumulated.length > 0 || fetchedAny) {
          mergeGlucoseDocs(accumulated, 'immediate', true, true);
        }
        const totalInMap = glucoseMapRef.current.size;
        let oldestInMapMs = Number.MAX_SAFE_INTEGER;
        let newestInMapMs = 0;
        let newestInMapRaw = 0;
        for (const v of glucoseMapRef.current.values()) {
          const ms = v.sort_epoch_ms ?? 0;
          if (ms > 0 && ms < oldestInMapMs) oldestInMapMs = ms;
          if (ms > newestInMapMs) {
            newestInMapMs = ms;
            newestInMapRaw = getRawGlucoseValue(v);
          }
        }
        console.info(
          `[Libre2Clock Sync] mode=${syncMode} buckets=[${bucketDebug.join(',')}] tail=${tailCount} live=${liveCount} total=${totalInMap} oldest=${
            oldestInMapMs < Number.MAX_SAFE_INTEGER ? new Date(oldestInMapMs).toISOString() : 'none'
          } newest=${newestInMapMs ? new Date(newestInMapMs).toISOString() : 'none'} raw=${newestInMapRaw}`
        );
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
      if (pendingPersist) {
        flushCacheNow(hasFull90d);
      } else if (persistTimer !== null) {
        window.clearTimeout(persistTimer);
      }
      window.removeEventListener('pagehide', handleVisibilityOrHide);
      document.removeEventListener('visibilitychange', handleVisibilityOrHide);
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

  const pushGlucoseReadings = async (
    readings: GlucoseMeasurement[],
    updateBuckets: boolean = false
  ) => {
    const services = getFirebaseServices();
    if (!services || !user || !patientId || ownerUidOverride || readings.length === 0) return;

    const basePatient = doc(services.db, 'users', user.uid, 'patients', patientId);
    const coll = collection(basePatient, 'glucose_history');
    const bucketsColl = collection(basePatient, 'glucose_buckets');

    // Only write monthly buckets for full/backup uploads (never overwrite a full month with a 12h/24h poll!)
    if (updateBuckets) {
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
          // Merge with existing bucket readings in Firestore so we never drop historical days
          const mergedMap = new Map<string, GlucoseMeasurement>();
          const existingSnap = await getDoc(doc(bucketsColl, monthKey)).catch(() => null);
          const existingPayload = existingSnap?.data()?.payload as Bytes | undefined;
          if (existingPayload && typeof existingPayload.toUint8Array === 'function') {
            const existingDecoded = await decodeGlucoseBucket(existingPayload.toUint8Array()).catch(() => []);
            for (const ex of existingDecoded) {
              const exMs = getMeasurementEpochMs(ex);
              const exVal = getRawGlucoseValue(ex);
              if (exMs > 0 && exVal > 0) mergedMap.set(`${Math.floor(exMs / 1000)}`, ex);
            }
          }
          for (const it of items) {
            const itMs = getMeasurementEpochMs(it);
            const itVal = getRawGlucoseValue(it);
            if (itMs > 0 && itVal > 0) mergedMap.set(`${Math.floor(itMs / 1000)}`, it);
          }
          const mergedItems = Array.from(mergedMap.values());
          if (mergedItems.length === 0) return;

          const encoded = await encodeGlucoseBucket(mergedItems);
          let minSec = Number.MAX_SAFE_INTEGER;
          let maxSec = 0;
          for (const it of mergedItems) {
            const sec = Math.floor(getMeasurementEpochMs(it) / 1000);
            if (sec < minSec) minSec = sec;
            if (sec > maxSec) maxSec = sec;
          }
          await setDoc(doc(bucketsColl, monthKey), {
            format: 'L2C1_GZIP',
            month: monthKey,
            count: mergedItems.length,
            minEpochSec: minSec === Number.MAX_SAFE_INTEGER ? 0 : minSec,
            maxEpochSec: maxSec,
            updatedAtMs: Date.now(),
            payload: Bytes.fromUint8Array(encoded)
          });
        })
      );
    }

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
      await pushGlucoseReadings(payload.historicalGlucoseArchive as GlucoseMeasurement[], true);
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
      glucoseMapRef.current = new Map();
      setRawGlucose([]);
      setSyncNonce((n) => n + 1);
    }
  };
}
