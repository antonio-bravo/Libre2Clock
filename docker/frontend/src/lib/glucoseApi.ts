import { GlucoseMeasurement, GlucoseSourceProvider } from '../types';
import { getFirebaseServices } from './firebase';

export interface DirectSourceSession {
  provider: GlucoseSourceProvider;
  // LibreLinkUp
  token?: string;
  userId?: string;
  libreRegion?: string;
  patientId?: string;
  // Dexcom Share
  sessionId?: string;
  dexcomRegion?: 'OUS' | 'US';
}

const SOURCE_STORAGE_KEY = 'libre2clock_direct_source';

/**
 * Cabeceras para llamar al proxy (/api/*): incluyen el ID token de Firebase.
 * El proxy rechaza peticiones sin sesión válida (y las sesiones anónimas).
 */
export async function apiHeaders(): Promise<Record<string, string>> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  const currentUser = getFirebaseServices()?.auth.currentUser;
  if (currentUser) {
    try {
      headers.Authorization = `Bearer ${await currentUser.getIdToken()}`;
    } catch {
      // Sin token: el proxy responderá 401
    }
  }
  return headers;
}

export function loadDirectSourceSession(): DirectSourceSession | null {
  // sessionStorage: el token del sensor solo vive mientras la pestaña está abierta
  const raw = sessionStorage.getItem(SOURCE_STORAGE_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

export function saveDirectSourceSession(session: DirectSourceSession | null): void {
  if (!session) {
    sessionStorage.removeItem(SOURCE_STORAGE_KEY);
  } else {
    sessionStorage.setItem(SOURCE_STORAGE_KEY, JSON.stringify(session));
  }
}

export async function loginLibre(email: string, password: string, region?: string) {
  const res = await fetch('/api/libre/login', {
    method: 'POST',
    headers: await apiHeaders(),
    body: JSON.stringify({ email, password, region })
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Error al iniciar sesión en LibreLinkUp');
  return data as { token: string; userId: string; region: string; email?: string; expires?: number };
}

export async function fetchLibreConnections(token: string, userId: string, region?: string) {
  const res = await fetch('/api/libre/connections', {
    method: 'POST',
    headers: await apiHeaders(),
    body: JSON.stringify({ token, userId, region })
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Error al obtener conexiones');
  return (data.data || []) as Array<{
    patientId: string;
    firstName?: string;
    lastName?: string;
    glucoseMeasurement?: GlucoseMeasurement;
    sensor?: { sn?: string; a?: number };
  }>;
}

export async function fetchLibreGraph(
  token: string,
  userId: string,
  patientId: string,
  region?: string
) {
  const res = await fetch('/api/libre/graph', {
    method: 'POST',
    headers: await apiHeaders(),
    body: JSON.stringify({ token, userId, patientId, region })
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Error al leer gráfica LibreLinkUp');
  const graphData: GlucoseMeasurement[] = data?.data?.graphData || [];
  const current: GlucoseMeasurement | undefined = data?.data?.connection?.glucoseMeasurement;
  const activeSensor = data?.data?.activeSensors?.[0]?.sensor;
  const combined = current ? [...graphData, current] : graphData;
  return { readings: combined, activeSensor };
}

export async function loginDexcom(username: string, password: string, region: 'OUS' | 'US') {
  const res = await fetch('/api/dexcom/login', {
    method: 'POST',
    headers: await apiHeaders(),
    body: JSON.stringify({ username, password, region })
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Error al iniciar sesión en Dexcom Share');
  return data as { sessionId: string; region: 'OUS' | 'US' };
}

export async function fetchDexcomGlucose(sessionId: string, region: 'OUS' | 'US') {
  const res = await fetch('/api/dexcom/glucose', {
    method: 'POST',
    headers: await apiHeaders(),
    body: JSON.stringify({ sessionId, region, minutes: 1440, maxCount: 288 })
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Error al leer glucosa de Dexcom');
  return (data.readings || []) as GlucoseMeasurement[];
}
