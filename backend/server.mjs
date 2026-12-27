import http from 'node:http';
import { pathToFileURL } from 'node:url';

export const DEFAULT_OSRM_BASE_URL = 'https://router.project-osrm.org';
export const DEFAULT_NOMINATIM_BASE_URL = 'https://nominatim.openstreetmap.org';
export const DEFAULT_NOMINATIM_USER_AGENT =
  'ThuePhongTroApp/1.0 (+https://github.com/cantricao/Thue_phong_tro)';
export const DEFAULT_NOMINATIM_MIN_INTERVAL_MS = 1100;

const MAX_BODY_BYTES = 64 * 1024;
const MAX_ADDRESS_LENGTH = 500;
const MAX_MATRIX_DESTINATIONS = 100;
const REQUEST_TIMEOUT_MS = 10_000;

const TRAVEL_MODE_TO_OSRM_PROFILE = new Map([
  ['DRIVE', 'driving'],
  ['TWO_WHEELER', 'driving'],
  ['BICYCLE', 'cycling'],
  ['WALK', 'foot'],
]);

function isValidLatLng(point) {
  return (
    point !== null &&
    typeof point === 'object' &&
    typeof point.latitude === 'number' &&
    Number.isFinite(point.latitude) &&
    point.latitude >= -90 &&
    point.latitude <= 90 &&
    typeof point.longitude === 'number' &&
    Number.isFinite(point.longitude) &&
    point.longitude >= -180 &&
    point.longitude <= 180
  );
}

function normalizeBaseUrl(raw) {
  return String(raw || '').trim().replace(/\/+$/, '');
}

function normalizeOsrmProfile(mode) {
  if (mode === undefined || mode === null || mode === '') {
    return 'driving';
  }
  if (typeof mode !== 'string' || !TRAVEL_MODE_TO_OSRM_PROFILE.has(mode)) {
    return null;
  }
  return TRAVEL_MODE_TO_OSRM_PROFILE.get(mode);
}

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        reject(Object.assign(new Error('Payload too large'), { statusCode: 413 }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      try {
        const text = Buffer.concat(chunks).toString('utf8');
        resolve(text ? JSON.parse(text) : {});
      } catch {
        reject(Object.assign(new Error('Invalid JSON body'), { statusCode: 400 }));
      }
    });
    req.on('error', reject);
  });
}

async function fetchJsonWithTimeout(url, { headers = {}, fetchImpl }) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    // Do not automatically retry HTTP 400, 403, or 429 responses.
    const response = await fetchImpl(url, {
      method: 'GET',
      headers,
      signal: controller.signal,
    });
    const text = await response.text();
    let json;
    try {
      json = text ? JSON.parse(text) : {};
    } catch {
      json = { error: 'Upstream returned non-JSON response' };
    }
    return { status: response.status, body: json };
  } finally {
    clearTimeout(timer);
  }
}

export function createProxyServer({
  osrmBaseUrl = process.env.OSRM_BASE_URL || DEFAULT_OSRM_BASE_URL,
  nominatimBaseUrl = process.env.NOMINATIM_BASE_URL || DEFAULT_NOMINATIM_BASE_URL,
  nominatimUserAgent = process.env.NOMINATIM_USER_AGENT || DEFAULT_NOMINATIM_USER_AGENT,
  nominatimMinIntervalMs = Number.parseInt(
    process.env.NOMINATIM_MIN_INTERVAL_MS || String(DEFAULT_NOMINATIM_MIN_INTERVAL_MS),
    10
  ),
  fetchImpl = globalThis.fetch,
  nowImpl = () => Date.now(),
  sleepImpl = (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
} = {}) {
  const cleanOsrmUrl = normalizeBaseUrl(osrmBaseUrl);
  const cleanNominatimUrl = normalizeBaseUrl(nominatimBaseUrl);
  const geocodeCache = new Map();
  let lastNominatimCallMs = 0;
  let nominatimQueue = Promise.resolve();

  function scheduleNominatim(fn) {
    const task = nominatimQueue.then(async () => {
      const elapsed = nowImpl() - lastNominatimCallMs;
      const waitMs = Math.max(0, nominatimMinIntervalMs - elapsed);
      if (waitMs > 0) {
        await sleepImpl(waitMs);
      }
      lastNominatimCallMs = nowImpl();
      return fn();
    });
    nominatimQueue = task.catch(() => undefined);
    return task;
  }

  return http.createServer(async (req, res) => {
    const url = new URL(req.url || '/', 'http://localhost');

    if (req.method === 'GET' && url.pathname === '/healthz') {
      sendJson(res, 200, { ok: true, provider: 'osrm+nominatim' });
      return;
    }

    if (
      req.method !== 'POST' ||
      (url.pathname !== '/api/routes' && url.pathname !== '/api/route-matrix' && url.pathname !== '/api/geocode')
    ) {
      sendJson(res, 404, { error: 'Not found' });
      return;
    }

    let payload;
    try {
      payload = await readJsonBody(req);
    } catch (err) {
      sendJson(res, err.statusCode || 400, { error: err.message });
      return;
    }

    try {
      if (url.pathname === '/api/geocode') {
        const address = typeof payload.address === 'string' ? payload.address.trim() : '';
        if (!address || address.length > MAX_ADDRESS_LENGTH) {
          sendJson(res, 400, { error: 'Invalid address string' });
          return;
        }
        const cacheKey = address.toLowerCase();
        if (geocodeCache.has(cacheKey)) {
          sendJson(res, 200, geocodeCache.get(cacheKey));
          return;
        }
        // Public Nominatim usage policy: max 1 req/sec, identifying User-Agent, and result caching.
        const query = new URLSearchParams({
          q: address,
          format: 'jsonv2',
          limit: '1',
        });
        const upstreamUrl = `${cleanNominatimUrl}/search?${query.toString()}`;
        const result = await scheduleNominatim(() =>
          fetchJsonWithTimeout(upstreamUrl, {
            headers: {
              Accept: 'application/json',
              'User-Agent': nominatimUserAgent,
            },
            fetchImpl,
          })
        );
        if (result.status !== 200) {
          sendJson(res, result.status, result.body);
          return;
        }
        const items = Array.isArray(result.body) ? result.body : [];
        const mapped = {
          results: items
            .map((item) => {
              const latitude = Number.parseFloat(item?.lat);
              const longitude = Number.parseFloat(item?.lon);
              if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
                return null;
              }
              return {
                placeId: String(item.place_id ?? ''),
                location: { latitude, longitude },
                formattedAddress: String(item.display_name ?? address),
              };
            })
            .filter(Boolean),
        };
        geocodeCache.set(cacheKey, mapped);
        sendJson(res, 200, mapped);
        return;
      }

      const profile = normalizeOsrmProfile(payload.travelMode);
      if (!profile) {
        sendJson(res, 400, { error: 'Unsupported travelMode' });
        return;
      }

      if (url.pathname === '/api/routes') {
        if (!isValidLatLng(payload.origin) || !isValidLatLng(payload.destination)) {
          sendJson(res, 400, { error: 'Invalid origin or destination coordinates' });
          return;
        }
        // OSRM expects coordinates in longitude,latitude order.
        const coords = `${payload.origin.longitude},${payload.origin.latitude};${payload.destination.longitude},${payload.destination.latitude}`;
        const upstreamUrl = `${cleanOsrmUrl}/route/v1/${profile}/${coords}?overview=full&geometries=polyline&alternatives=false`;
        const result = await fetchJsonWithTimeout(upstreamUrl, {
          headers: { Accept: 'application/json' },
          fetchImpl,
        });
        if (result.status !== 200) {
          sendJson(res, result.status, result.body);
          return;
        }
        const osrmRoutes = Array.isArray(result.body?.routes) ? result.body.routes : [];
        sendJson(res, 200, {
          routes: osrmRoutes.map((route) => ({
            distanceMeters: Math.round(Number(route?.distance) || 0),
            duration: `${Math.round(Number(route?.duration) || 0)}s`,
            polyline: {
              encodedPolyline: String(route?.geometry ?? ''),
            },
          })),
        });
        return;
      }

      if (!isValidLatLng(payload.origin) || !Array.isArray(payload.destinations) || payload.destinations.length === 0) {
        sendJson(res, 400, { error: 'Invalid origin or destinations array' });
        return;
      }
      if (payload.destinations.length > MAX_MATRIX_DESTINATIONS) {
        sendJson(res, 400, { error: `Too many destinations (max ${MAX_MATRIX_DESTINATIONS})` });
        return;
      }
      if (!payload.destinations.every(isValidLatLng)) {
        sendJson(res, 400, { error: 'One or more destination coordinates are invalid' });
        return;
      }
      const allCoords = [
        `${payload.origin.longitude},${payload.origin.latitude}`,
        ...payload.destinations.map((dest) => `${dest.longitude},${dest.latitude}`),
      ].join(';');
      const destinationIndices = payload.destinations.map((_, idx) => idx + 1).join(';');
      const upstreamUrl = `${cleanOsrmUrl}/table/v1/${profile}/${allCoords}?sources=0&destinations=${destinationIndices}&annotations=distance,duration`;
      const result = await fetchJsonWithTimeout(upstreamUrl, {
        headers: { Accept: 'application/json' },
        fetchImpl,
      });
      if (result.status !== 200) {
        sendJson(res, result.status, result.body);
        return;
      }
      const distancesRow = result.body?.distances?.[0] ?? [];
      const durationsRow = result.body?.durations?.[0] ?? [];
      const elements = payload.destinations.map((_, idx) => {
        const dist = distancesRow[idx];
        const dur = durationsRow[idx];
        if (typeof dist !== 'number' || typeof dur !== 'number' || !Number.isFinite(dist) || !Number.isFinite(dur)) {
          return {
            originIndex: 0,
            destinationIndex: idx,
            condition: 'ROUTE_NOT_FOUND',
            status: {},
          };
        }
        return {
          originIndex: 0,
          destinationIndex: idx,
          distanceMeters: Math.round(dist),
          duration: `${Math.round(dur)}s`,
          condition: 'ROUTE_EXISTS',
          status: {},
        };
      });
      sendJson(res, 200, elements);
    } catch (err) {
      sendJson(res, 502, { error: err?.name === 'AbortError' ? 'Upstream timeout' : 'Upstream request failed' });
    }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const port = Number.parseInt(process.env.PORT || '8080', 10);
  const server = createProxyServer();
  server.listen(port, () => {
    console.log(`Open-source OSRM + Nominatim proxy listening on port ${port}`);
  });
}
