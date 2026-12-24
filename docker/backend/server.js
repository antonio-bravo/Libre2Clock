import express from 'express';
import cors from 'cors';
import crypto from 'crypto';
import path from 'path';
import zlib from 'zlib';
import { fileURLToPath } from 'url';
import 'dotenv/config';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
const PORT = process.env.PORT || 3000;

app.disable('x-powered-by');
app.use(cors());
app.use(express.json());

const COMPRESSIBLE_RE = /^(text\/|application\/(javascript|json|manifest\+json)|image\/svg\+xml)/i;

// Zero-dependency Brotli / Gzip response compression
app.use((req, res, next) => {
  const accept = req.headers['accept-encoding'] || '';
  const algo = accept.includes('br') ? 'br' : accept.includes('gzip') ? 'gzip' : null;
  if (!algo || req.method === 'HEAD') return next();

  let compressor = null;
  let decided = false;
  const origWriteHead = res.writeHead.bind(res);
  const origWrite = res.write.bind(res);
  const origEnd = res.end.bind(res);

  const initCompressorIfEligible = () => {
    if (decided) return;
    decided = true;
    if (res.statusCode === 204 || res.statusCode === 304) return;
    if (res.getHeader('Content-Encoding')) return;
    const ct = String(res.getHeader('Content-Type') || '');
    if (!COMPRESSIBLE_RE.test(ct)) return;
    const len = Number(res.getHeader('Content-Length') || 0);
    if (len > 0 && len < 1024) return;

    res.removeHeader('Content-Length');
    res.setHeader('Content-Encoding', algo);
    res.setHeader('Vary', 'Accept-Encoding');
    compressor =
      algo === 'br'
        ? zlib.createBrotliCompress({ params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 4 } })
        : zlib.createGzip({ level: 6 });

    compressor.on('data', (chunk) => origWrite(chunk));
    compressor.on('end', () => origEnd());
  };

  res.writeHead = (statusCode, ...args) => {
    res.statusCode = statusCode;
    initCompressorIfEligible();
    return origWriteHead(statusCode, ...args);
  };

  res.write = (chunk, encoding, cb) => {
    initCompressorIfEligible();
    if (compressor) return compressor.write(chunk, encoding, cb);
    return origWrite(chunk, encoding, cb);
  };

  res.end = (chunk, encoding, cb) => {
    initCompressorIfEligible();
    if (compressor) {
      if (chunk) compressor.write(chunk, encoding);
      compressor.end(cb);
      return res;
    }
    return origEnd(chunk, encoding, cb);
  };

  next();
});

const LIBRE_PRODUCT = 'llu.android';
const LIBRE_VERSION = '4.16.0';
const DEXCOM_APP_ID = 'd86868a4-1909-418b-a812-366d288127cd';

function sha256(str) {
  return crypto.createHash('sha256').update(str, 'utf8').digest('hex');
}

function getLibreBaseUrl(region) {
  if (region && typeof region === 'string' && region.trim() !== '') {
    return `https://api-${region.trim().toLowerCase()}.libreview.io`;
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
      return 3;
  }
}

function parseDexcomDate(dtStr) {
  if (!dtStr) return Date.now();
  const match = /Date\((\d+)/.exec(dtStr);
  return match ? Number(match[1]) : Date.now();
}

// Healthcheck endpoint for Docker & Render.com
app.get('/api/health', (_req, res) => {
  res.json({
    status: 'ok',
    service: 'libre2clock-web',
    timestamp: new Date().toISOString()
  });
});

// ==========================================
// LIBRELINKUP PROXY ENDPOINTS
// ==========================================

app.post('/api/libre/login', async (req, res) => {
  try {
    const { email, password, region } = req.body;
    if (!email || !password) {
      return res.status(400).json({ error: 'Email and password are required' });
    }

    let currentRegion = region || '';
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
      currentRegion = data.data.region;
      url = `${getLibreBaseUrl(currentRegion)}/llu/auth/login`;
      response = await fetch(url, {
        method: 'POST',
        headers,
        body: JSON.stringify({ email, password })
      });
      data = await response.json();
    }

    if (!response.ok || data?.status !== 0 || !data?.data?.authTicket?.token) {
      return res.status(response.status === 200 ? 401 : response.status).json({
        error: data?.error?.message || 'LibreLinkUp authentication failed',
        details: data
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
    res.status(500).json({ error: err.message || 'Internal server error' });
  }
});

app.post('/api/libre/connections', async (req, res) => {
  try {
    const { token, userId, region } = req.body;
    if (!token || !userId) {
      return res.status(400).json({ error: 'token and userId are required' });
    }

    const url = `${getLibreBaseUrl(region)}/llu/connections`;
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
      return res.status(response.status).json({ error: 'Failed to fetch connections', details: data });
    }

    res.json(data);
  } catch (err) {
    console.error('[Libre Connections Error]', err);
    res.status(500).json({ error: err.message || 'Internal server error' });
  }
});

app.post('/api/libre/graph', async (req, res) => {
  try {
    const { token, userId, region, patientId } = req.body;
    if (!token || !userId || !patientId) {
      return res.status(400).json({ error: 'token, userId, and patientId are required' });
    }

    const url = `${getLibreBaseUrl(region)}/llu/connections/${encodeURIComponent(patientId)}/graph`;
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
      return res.status(response.status).json({ error: 'Failed to fetch glucose graph', details: data });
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
    res.status(500).json({ error: err.message || 'Internal server error' });
  }
});

// ==========================================
// DEXCOM SHARE PROXY ENDPOINTS
// ==========================================

app.post('/api/dexcom/login', async (req, res) => {
  try {
    const { username, password, region = 'OUS' } = req.body;
    if (!username || !password) {
      return res.status(400).json({ error: 'username and password are required' });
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
      const errText = await authRes.text();
      return res.status(authRes.status).json({ error: 'Dexcom authentication failed', details: errText });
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
      const errText = await loginRes.text();
      return res.status(loginRes.status).json({ error: 'Dexcom session login failed', details: errText });
    }

    const sessionId = await loginRes.json();
    res.json({ sessionId, region });
  } catch (err) {
    console.error('[Dexcom Login Error]', err);
    res.status(500).json({ error: err.message || 'Internal server error' });
  }
});

app.post('/api/dexcom/glucose', async (req, res) => {
  try {
    const { sessionId, region = 'OUS', minutes = 1440, maxCount = 288 } = req.body;
    if (!sessionId) {
      return res.status(400).json({ error: 'sessionId is required' });
    }

    const baseUrl = getDexcomBaseUrl(region);
    const url = `${baseUrl}/Publisher/ReadPublisherLatestGlucoseValues?sessionId=${encodeURIComponent(sessionId)}&minutes=${minutes}&maxCount=${maxCount}`;

    const response = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' }
    });

    if (!response.ok) {
      const errText = await response.text();
      return res.status(response.status).json({ error: 'Failed to read Dexcom glucose', details: errText });
    }

    const rawReadings = await response.json();
    const normalized = (Array.isArray(rawReadings) ? rawReadings : []).map((r) => {
      const epochMs = parseDexcomDate(r.WT || r.ST || r.DT);
      return {
        Value: r.Value,
        ValueInMgPerDl: r.Value,
        TrendArrow: mapDexcomTrend(r.Trend),
        Timestamp: new Date(epochMs).toISOString(),
        FactoryTimestamp: new Date(epochMs).toISOString(),
        sort_epoch_ms: epochMs
      };
    });

    res.json({ readings: normalized });
  } catch (err) {
    console.error('[Dexcom Glucose Error]', err);
    res.status(500).json({ error: err.message || 'Internal server error' });
  }
});

// ==========================================
// SOS ALERT DISPATCHER (TELEGRAM & WEBHOOK)
// ==========================================

app.post('/api/sos/dispatch', async (req, res) => {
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

    if (!message) {
      return res.status(400).json({ error: 'message is required' });
    }

    const results = { telegram: null, webhook: null };

    if (telegramBotToken && telegramChatId) {
      const tgUrl = `https://api.telegram.org/bot${encodeURIComponent(telegramBotToken)}/sendMessage`;
      const tgRes = await fetch(tgUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          chat_id: telegramChatId,
          text: message,
          parse_mode: 'HTML'
        })
      });
      const tgData = await tgRes.json();
      results.telegram = { ok: tgRes.ok, status: tgRes.status, response: tgData };
    }

    if (webhookUrl) {
      const whRes = await fetch(webhookUrl, {
        method: 'POST',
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
    }

    res.json({ dispatched: true, results });
  } catch (err) {
    console.error('[SOS Dispatch Error]', err);
    res.status(500).json({ error: err.message || 'Internal server error' });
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
