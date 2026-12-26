import express from 'express';
import cors from 'cors';
import crypto from 'crypto';
import dns from 'node:dns/promises';
import net from 'node:net';
import path from 'path';
import { fileURLToPath } from 'url';
import { createRemoteJWKSet, jwtVerify } from 'jose';
import { rateLimit } from 'express-rate-limit';
import 'dotenv/config';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
const PORT = process.env.PORT || 3000;

// ==========================================
// SECURITY CONFIGURATION
// ==========================================

// Firebase project(s) whose ID tokens are accepted (comma separated).
// Only non-anonymous sessions (Google sign-in) may use the proxy.
const FIREBASE_PROJECT_IDS = (
  process.env.FIREBASE_PROJECT_ID ||
  process.env.VITE_FIREBASE_PROJECT_ID ||
  'libre2clock'
)
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

// Extra origins allowed to call /api (comma separated). Empty = same-origin only.
const ALLOWED_ORIGINS = (process.env.ALLOWED_ORIGINS || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

// Behind a reverse proxy (Render, Caddy, Traefik) set TRUST_PROXY=1 so rate limits see the real client IP.
app.set('trust proxy', Number(process.env.TRUST_PROXY ?? 1));

const secureTokenJwks = createRemoteJWKSet(
  new URL('https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com')
);

async function requireAuth(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  if (!token) {
    return res.status(401).json({ error: 'Authentication required' });
  }

  let payload;
  let lastError;
  for (const projectId of FIREBASE_PROJECT_IDS) {
    try {
      ({ payload } = await jwtVerify(token, secureTokenJwks, {
        issuer: `https://securetoken.google.com/${projectId}`,
        audience: projectId
      }));
      break;
    } catch (err) {
      lastError = err;
    }
  }
  if (!payload) {
    console.warn('[Auth] Rejected token:', lastError?.message);
    return res.status(401).json({ error: 'Invalid or expired session' });
  }
  if (!payload.sub) {
    return res.status(401).json({ error: 'Invalid session' });
  }
  if (payload.firebase?.sign_in_provider === 'anonymous') {
    return res.status(403).json({ error: 'Anonymous sessions cannot use this service' });
  }

  req.user = { uid: payload.sub, email: payload.email || '' };
  next();
}

const loginLimiter = rateLimit({
  windowMs: 60 * 1000,
  limit: 10,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'Too many login attempts, please wait a minute' }
});

const apiLimiter = rateLimit({
  windowMs: 60 * 1000,
  limit: 120,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'Too many requests, please slow down' }
});

const sosLimiter = rateLimit({
  windowMs: 60 * 1000,
  limit: 20,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'Too many SOS dispatches, please wait a minute' }
});

app.disable('x-powered-by');
app.use(
  cors({
    origin: ALLOWED_ORIGINS.length > 0 ? ALLOWED_ORIGINS : false,
    methods: ['GET', 'POST'],
    allowedHeaders: ['Content-Type', 'Authorization']
  })
);
app.use(express.json({ limit: '100kb' }));

const LIBRE_PRODUCT = 'llu.android';
const LIBRE_VERSION = '4.16.0';
const DEXCOM_APP_ID = 'd86868a4-1909-418b-a812-366d288127cd';

function sha256(str) {
  return crypto.createHash('sha256').update(str, 'utf8').digest('hex');
}

// LibreLinkUp regions are short lowercase codes (eu, us, de, ...). Anything else
// would let the caller choose the host we connect to.
function normalizeLibreRegion(region) {
  if (region === undefined || region === null) return '';
  if (typeof region !== 'string') return null;
  const trimmed = region.trim().toLowerCase();
  if (trimmed === '') return '';
  return /^[a-z]{2,4}$/.test(trimmed) ? trimmed : null;
}

function getLibreBaseUrl(region) {
  const normalized = normalizeLibreRegion(region);
  if (normalized === null) return null;
  if (normalized !== '') {
    return `https://api-${normalized}.libreview.io`;
  }
  return 'https://api.libreview.io';
}

function getDexcomBaseUrl(region) {
  return region === 'US'
    ? 'https://share2.dexcom.com/ShareWebServices/Services'
    : 'https://shareous1.dexcom.com/ShareWebServices/Services';
}

function mapDexcomTrend(trend) {
  switch (trend) {
    case 'DoubleUp':
    case 'SingleUp':
      return 5;
    case 'FortyFiveUp':
      return 4;
    case 'Flat':
      return 3;
    case 'FortyFiveDown':
      return 2;
    case 'SingleDown':
    case 'DoubleDown':
      return 1;
    default:
      return 0;
  }
}

function parseDexcomDate(dtStr) {
  if (!dtStr) return null;
  const match = /Date\((-?\d+)/.exec(dtStr);
  if (!match) return null;
  const ms = Number(match[1]);
  return Number.isFinite(ms) && ms > 0 ? ms : null;
}

// Healthcheck endpoint for Docker & Render.com (público, sin autenticación)
app.get('/api/health', (_req, res) => {
  res.json({
    status: 'ok',
    service: 'libre2clock-web',
    timestamp: new Date().toISOString()
  });
});

// Todo lo demás bajo /api exige una sesión de Firebase válida (no anónima)
app.use('/api', apiLimiter, requireAuth);

// ==========================================
// LIBRELINKUP PROXY ENDPOINTS
// ==========================================

app.post('/api/libre/login', loginLimiter, async (req, res) => {
  try {
    const { email, password, region } = req.body;
    if (!email || !password) {
      return res.status(400).json({ error: 'Email and password are required' });
    }

    let currentRegion = normalizeLibreRegion(region ?? '');
    if (currentRegion === null) {
      return res.status(400).json({ error: 'Invalid region' });
    }
    let url = `${getLibreBaseUrl(currentRegion)}/llu/auth/login`;

    const headers = {
      product: LIBRE_PRODUCT,
      version: LIBRE_VERSION,
      'Content-Type': 'application/json',
      Accept: 'application/json'
    };

    let response = await fetch(url, {
      method: 'POST',
      headers,
      body: JSON.stringify({ email, password })
    });

    let data = await response.json();

    // Handle regional redirect from LibreLinkUp
    if (data?.data?.redirect && data?.data?.region) {
      const redirectedRegion = normalizeLibreRegion(data.data.region);
      if (redirectedRegion === null) {
        return res.status(502).json({ error: 'LibreLinkUp returned an unexpected region' });
      }
      currentRegion = redirectedRegion;
      url = `${getLibreBaseUrl(currentRegion)}/llu/auth/login`;
      response = await fetch(url, {
        method: 'POST',
        headers,
        body: JSON.stringify({ email, password })
      });
      data = await response.json();
    }

    if (!response.ok || data?.status !== 0 || !data?.data?.authTicket?.token) {
      console.warn(`[Libre Login] Failed for ${req.user.uid} (HTTP ${response.status})`);
      return res.status(response.status === 200 ? 401 : response.status).json({
        error: data?.error?.message || 'LibreLinkUp authentication failed'
      });
    }

    res.json({
      token: data.data.authTicket.token,
      expires: data.data.authTicket.expires,
      userId: data.data.user?.id,
      email: data.data.user?.email,
      region: currentRegion || data.data.region || ''
    });
  } catch (err) {
    console.error('[Libre Login Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

app.post('/api/libre/connections', async (req, res) => {
  try {
    const { token, userId, region } = req.body;
    if (!token || !userId) {
      return res.status(400).json({ error: 'token and userId are required' });
    }

    const baseUrl = getLibreBaseUrl(region);
    if (!baseUrl) {
      return res.status(400).json({ error: 'Invalid region' });
    }
    const url = `${baseUrl}/llu/connections`;
    const response = await fetch(url, {
      method: 'GET',
      headers: {
        product: LIBRE_PRODUCT,
        version: LIBRE_VERSION,
        'Content-Type': 'application/json',
        Accept: 'application/json',
        Authorization: `Bearer ${token}`,
        'Account-Id': sha256(userId)
      }
    });

    const data = await response.json();
    if (!response.ok) {
      console.warn(`[Libre Connections] Failed for ${req.user.uid} (HTTP ${response.status})`);
      return res.status(response.status).json({ error: 'Failed to fetch connections' });
    }

    res.json(data);
  } catch (err) {
    console.error('[Libre Connections Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

app.post('/api/libre/graph', async (req, res) => {
  try {
    const { token, userId, region, patientId } = req.body;
    if (!token || !userId || !patientId) {
      return res.status(400).json({ error: 'token, userId, and patientId are required' });
    }

    const baseUrl = getLibreBaseUrl(region);
    if (!baseUrl) {
      return res.status(400).json({ error: 'Invalid region' });
    }
    const url = `${baseUrl}/llu/connections/${encodeURIComponent(patientId)}/graph`;
    const response = await fetch(url, {
      method: 'GET',
      headers: {
        product: LIBRE_PRODUCT,
        version: LIBRE_VERSION,
        'Content-Type': 'application/json',
        Accept: 'application/json',
        Authorization: `Bearer ${token}`,
        'Account-Id': sha256(userId)
      }
    });

    const data = await response.json();
    if (!response.ok) {
      console.warn(`[Libre Graph] Failed for ${req.user.uid} (HTTP ${response.status})`);
      return res.status(response.status).json({ error: 'Failed to fetch glucose graph' });
    }

    // Trim unused LibreLinkUp metadata to minimize transfer size
    const trimmed = {
      data: {
        graphData: data?.data?.graphData || [],
        connection: data?.data?.connection?.glucoseMeasurement
          ? { glucoseMeasurement: data.data.connection.glucoseMeasurement }
          : undefined,
        activeSensors: data?.data?.activeSensors?.[0]?.sensor
          ? [{ sensor: data.data.activeSensors[0].sensor }]
          : []
      }
    };
    res.json(trimmed);
  } catch (err) {
    console.error('[Libre Graph Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

// ==========================================
// DEXCOM SHARE PROXY ENDPOINTS
// ==========================================

app.post('/api/dexcom/login', loginLimiter, async (req, res) => {
  try {
    const { username, password, region = 'OUS' } = req.body;
    if (!username || !password) {
      return res.status(400).json({ error: 'username and password are required' });
    }
    if (region !== 'US' && region !== 'OUS') {
      return res.status(400).json({ error: 'Invalid region' });
    }

    const baseUrl = getDexcomBaseUrl(region);

    // Step 1: AuthenticatePublisherAccount -> accountId
    const authRes = await fetch(`${baseUrl}/General/AuthenticatePublisherAccount`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({
        accountName: username,
        password,
        applicationId: DEXCOM_APP_ID
      })
    });

    if (!authRes.ok) {
      console.warn(`[Dexcom Login] Authentication failed for ${req.user.uid} (HTTP ${authRes.status})`);
      return res.status(authRes.status).json({ error: 'Dexcom authentication failed' });
    }

    const accountId = await authRes.json();
    if (!accountId || accountId === '00000000-0000-0000-0000-000000000000') {
      return res.status(401).json({ error: 'Invalid Dexcom credentials' });
    }

    // Step 2: LoginPublisherAccountById -> sessionId
    const loginRes = await fetch(`${baseUrl}/General/LoginPublisherAccountById`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({
        accountId,
        password,
        applicationId: DEXCOM_APP_ID
      })
    });

    if (!loginRes.ok) {
      console.warn(`[Dexcom Login] Session login failed for ${req.user.uid} (HTTP ${loginRes.status})`);
      return res.status(loginRes.status).json({ error: 'Dexcom session login failed' });
    }

    const sessionId = await loginRes.json();
    res.json({ sessionId, region });
  } catch (err) {
    console.error('[Dexcom Login Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

app.post('/api/dexcom/glucose', async (req, res) => {
  try {
    const { sessionId, region = 'OUS', minutes = 1440, maxCount = 288 } = req.body;
    if (!sessionId) {
      return res.status(400).json({ error: 'sessionId is required' });
    }
    if (region !== 'US' && region !== 'OUS') {
      return res.status(400).json({ error: 'Invalid region' });
    }
    const safeMinutes = Number(minutes);
    const safeMaxCount = Number(maxCount);
    if (!Number.isInteger(safeMinutes) || safeMinutes < 1 || safeMinutes > 1440) {
      return res.status(400).json({ error: 'Invalid minutes' });
    }
    if (!Number.isInteger(safeMaxCount) || safeMaxCount < 1 || safeMaxCount > 288) {
      return res.status(400).json({ error: 'Invalid maxCount' });
    }

    const baseUrl = getDexcomBaseUrl(region);
    const url = `${baseUrl}/Publisher/ReadPublisherLatestGlucoseValues?sessionId=${encodeURIComponent(sessionId)}&minutes=${safeMinutes}&maxCount=${safeMaxCount}`;

    const response = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' }
    });

    if (!response.ok) {
      console.warn(`[Dexcom Glucose] Failed for ${req.user.uid} (HTTP ${response.status})`);
      return res.status(response.status).json({ error: 'Failed to read Dexcom glucose' });
    }

    const rawReadings = await response.json();
    const normalized = (Array.isArray(rawReadings) ? rawReadings : [])
      .map((r) => {
        const epochMs = parseDexcomDate(r.WT || r.ST || r.DT);
        if (epochMs === null) return null;
        return {
          Value: r.Value,
          ValueInMgPerDl: r.Value,
          TrendArrow: mapDexcomTrend(r.Trend),
          Timestamp: new Date(epochMs).toISOString(),
          FactoryTimestamp: new Date(epochMs).toISOString(),
          sort_epoch_ms: epochMs
        };
      })
      .filter(Boolean);

    res.json({ readings: normalized });
  } catch (err) {
    console.error('[Dexcom Glucose Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

// ==========================================
// SOS ALERT DISPATCHER (TELEGRAM & WEBHOOK)
// ==========================================

function isPrivateAddress(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number);
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 169 && b === 254) return true; // link-local / cloud metadata
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
    if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT
    if (a >= 224) return true; // multicast / reserved
    return false;
  }
  const v = ip.toLowerCase();
  if (v === '::1' || v === '::') return true;
  if (v.startsWith('::ffff:')) return isPrivateAddress(v.slice(7));
  if (v.startsWith('fc') || v.startsWith('fd')) return true; // unique local
  if (v.startsWith('fe80')) return true; // link-local
  return false;
}

// Solo se admiten webhooks públicos y por HTTPS: evita que este servidor
// pueda usarse para alcanzar servicios internos (SSRF).
async function validateWebhookUrl(raw) {
  let url;
  try {
    url = new URL(String(raw));
  } catch {
    return null;
  }
  if (url.protocol !== 'https:') return null;
  if (url.username || url.password) return null;

  const host = url.hostname.replace(/^\[|\]$/g, '');
  if (net.isIP(host)) {
    return isPrivateAddress(host) ? null : url;
  }
  let addresses;
  try {
    addresses = await dns.lookup(host, { all: true });
  } catch {
    return null;
  }
  if (addresses.length === 0 || addresses.some((a) => isPrivateAddress(a.address))) {
    return null;
  }
  return url;
}

app.post('/api/sos/dispatch', sosLimiter, async (req, res) => {
  try {
    const {
      message,
      glucoseRaw,
      glucoseCalibrated,
      threshold,
      telegramBotToken,
      telegramChatId,
      webhookUrl
    } = req.body;

    if (!message || typeof message !== 'string' || message.length > 4000) {
      return res.status(400).json({ error: 'message is required' });
    }

    const results = { telegram: null, webhook: null };

    if (telegramBotToken && telegramChatId) {
      if (!/^\d{6,}:[A-Za-z0-9_-]{30,}$/.test(String(telegramBotToken))) {
        return res.status(400).json({ error: 'Invalid Telegram bot token' });
      }
      const tgUrl = `https://api.telegram.org/bot${telegramBotToken}/sendMessage`;
      const tgRes = await fetch(tgUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          chat_id: String(telegramChatId),
          text: message,
          parse_mode: 'HTML'
        })
      });
      results.telegram = { ok: tgRes.ok, status: tgRes.status };
      if (!tgRes.ok) {
        console.warn(`[SOS Dispatch] Telegram failed for ${req.user.uid} (HTTP ${tgRes.status})`);
      }
    }

    if (webhookUrl) {
      const target = await validateWebhookUrl(webhookUrl);
      if (!target) {
        return res.status(400).json({ error: 'webhookUrl must be a public https URL' });
      }
      const whRes = await fetch(target, {
        method: 'POST',
        redirect: 'error',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          event: 'LIBRE2CLOCK_SOS',
          message,
          glucoseRaw,
          glucoseCalibrated,
          threshold,
          timestamp: new Date().toISOString()
        })
      });
      results.webhook = { ok: whRes.ok, status: whRes.status };
      if (!whRes.ok) {
        console.warn(`[SOS Dispatch] Webhook failed for ${req.user.uid} (HTTP ${whRes.status})`);
      }
    }

    res.json({ dispatched: true, results });
  } catch (err) {
    console.error('[SOS Dispatch Error]', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

// ==========================================
// STATIC FRONTEND SERVING (SPA)
// ==========================================

const publicDir = path.join(__dirname, 'public');
app.use(
  '/assets',
  express.static(path.join(publicDir, 'assets'), {
    maxAge: '1y',
    immutable: true,
    etag: true
  })
);
app.use(
  express.static(publicDir, {
    etag: true,
    setHeaders: (res, filePath) => {
      if (filePath.endsWith('.html') || filePath.endsWith('.webmanifest')) {
        res.setHeader('Cache-Control', 'no-cache');
      }
    }
  })
);

app.use((_req, res) => {
  res.setHeader('Cache-Control', 'no-cache');
  res.sendFile(path.join(publicDir, 'index.html'));
});

app.listen(PORT, () => {
  console.log(`Libre2Clock Web Container running on http://0.0.0.0:${PORT}`);
});
