import { initializeApp, getApps, type FirebaseApp } from 'firebase/app';
import { getAuth, GoogleAuthProvider, type Auth } from 'firebase/auth';
import {
  getFirestore,
  initializeFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  type Firestore
} from 'firebase/firestore';

export interface FirebaseWebConfig {
  apiKey: string;
  authDomain: string;
  projectId: string;
  storageBucket: string;
  messagingSenderId: string;
  appId: string;
}

const STORAGE_KEY = 'libre2clock_firebase_config';

export function getFirebaseConfig(): FirebaseWebConfig {
  const saved = localStorage.getItem(STORAGE_KEY);
  let parsed: Partial<FirebaseWebConfig> = {};
  if (saved) {
    try {
      parsed = JSON.parse(saved);
    } catch {
      parsed = {};
    }
  }

  return {
    apiKey: parsed.apiKey || import.meta.env.VITE_FIREBASE_API_KEY || '',
    authDomain: parsed.authDomain || import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || 'libre2clock.firebaseapp.com',
    projectId: parsed.projectId || import.meta.env.VITE_FIREBASE_PROJECT_ID || 'libre2clock',
    storageBucket: parsed.storageBucket || import.meta.env.VITE_FIREBASE_STORAGE_BUCKET || 'libre2clock.firebasestorage.app',
    messagingSenderId: parsed.messagingSenderId || import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || '172410610607',
    appId: parsed.appId || import.meta.env.VITE_FIREBASE_APP_ID || ''
  };
}

export function saveFirebaseConfig(config: FirebaseWebConfig): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(config));
}

export function isFirebaseConfigured(): boolean {
  const cfg = getFirebaseConfig();
  return Boolean(cfg.apiKey && cfg.projectId && cfg.appId);
}

let appInstance: FirebaseApp | null = null;
let authInstance: Auth | null = null;
let dbInstance: Firestore | null = null;

export function getFirebaseServices(): { app: FirebaseApp; auth: Auth; db: Firestore; googleProvider: GoogleAuthProvider } | null {
  if (!isFirebaseConfigured()) return null;

  if (!appInstance) {
    const cfg = getFirebaseConfig();
    appInstance = getApps().length > 0 ? getApps()[0] : initializeApp(cfg);
    authInstance = getAuth(appInstance);
    try {
      dbInstance = initializeFirestore(appInstance, {
        localCache: persistentLocalCache({
          tabManager: persistentMultipleTabManager()
        })
      });
    } catch {
      dbInstance = getFirestore(appInstance);
    }
  }

  const googleProvider = new GoogleAuthProvider();
  googleProvider.setCustomParameters({ prompt: 'select_account' });

  return {
    app: appInstance,
    auth: authInstance!,
    db: dbInstance!,
    googleProvider
  };
}
