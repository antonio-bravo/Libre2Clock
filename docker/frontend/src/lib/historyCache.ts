import { GlucoseMeasurement } from '../types';

const DB_NAME = 'libre2clock_history_cache';
const DB_VERSION = 1;
const STORE_NAME = 'patients';

interface CachedPatientHistory {
  key: string;
  syncedAtMs: number;
  full90dSynced?: boolean;
  cacheVersion?: number;
  docs: GlucoseMeasurement[];
}

export const HISTORY_CACHE_VERSION = 2;

let dbPromise: Promise<IDBDatabase> | null = null;

function openCacheDb(): Promise<IDBDatabase> {
  if (!dbPromise) {
    dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
      const req = indexedDB.open(DB_NAME, DB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(STORE_NAME)) {
          db.createObjectStore(STORE_NAME, { keyPath: 'key' });
        }
      };
      req.onsuccess = () => {
        const db = req.result;
        db.onversionchange = () => {
          db.close();
          dbPromise = null;
        };
        resolve(db);
      };
      req.onerror = () => {
        dbPromise = null;
        reject(req.error);
      };
    });
  }
  return dbPromise;
}

export async function loadCachedGlucose(
  uid: string,
  patientId: string
): Promise<CachedPatientHistory | null> {
  try {
    const db = await openCacheDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const store = tx.objectStore(STORE_NAME);
      const req = store.get(`${uid}_${patientId}`);
      req.onsuccess = () => resolve((req.result as CachedPatientHistory) || null);
      req.onerror = () => reject(req.error);
    });
  } catch {
    return null;
  }
}

export async function saveCachedGlucose(
  uid: string,
  patientId: string,
  docs: GlucoseMeasurement[],
  syncedAtMs: number = Date.now(),
  full90dSynced: boolean = false
): Promise<void> {
  try {
    const db = await openCacheDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      const store = tx.objectStore(STORE_NAME);
      const req = store.put({
        key: `${uid}_${patientId}`,
        syncedAtMs,
        full90dSynced,
        cacheVersion: HISTORY_CACHE_VERSION,
        docs
      } satisfies CachedPatientHistory);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error);
    });
  } catch {
    // Ignore storage quota errors
  }
}

export async function clearCachedGlucose(uid: string, patientId: string): Promise<void> {
  try {
    const db = await openCacheDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      const store = tx.objectStore(STORE_NAME);
      const req = store.delete(`${uid}_${patientId}`);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error);
      tx.oncomplete = () => db.close();
      tx.onerror = () => db.close();
    });
  } catch {
    // Ignore
  }
}

export async function wipeHistoryCacheDatabase(): Promise<void> {
  try {
    if (dbPromise) {
      const db = await dbPromise.catch(() => null);
      db?.close();
      dbPromise = null;
    }
    await new Promise<void>((resolve) => {
      const req = indexedDB.deleteDatabase(DB_NAME);
      req.onsuccess = () => resolve();
      req.onerror = () => resolve();
      req.onblocked = () => resolve();
    });
  } catch {
    // Ignore
  }
}
