import http from 'node:http';
import { pathToFileURL } from 'node:url';

export const COMPUTE_ROUTES_URL = 'https://routes.googleapis.com/directions/v2:computeRoutes';
export const COMPUTE_ROUTE_MATRIX_URL = 'https://routes.googleapis.com/distanceMatrix/v2:computeRouteMatrix';
export const GEOCODE_ADDRESS_BASE_URL = 'https://geocode.googleapis.com/v4/geocode/address/';
export const ROUTES_FIELD_MASK = 'routes.duration,routes.distanceMeters,routes.polyline.encodedPolyline';
export const MATRIX_FIELD_MASK = 'originIndex,destinationIndex,duration,distanceMeters,status,condition';
export const GEOCODE_FIELD_MASK = 'results.placeId,results.location,results.formattedAddress';
export const SOLUTION_ID = 'gmp_git_agentskills_v1';

const ALLOWED_TRAVEL_MODES = new Set(['DRIVE', 'WALK', 'BICYCLE', 'TWO_WHEELER', 'TRANSIT']);
const MAX_BODY_BYTES = 64 * 1024;
const MAX_ADDRESS_LENGTH = 500;
const REQUEST_TIMEOUT_MS = 10_000;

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

function normalizeTravelMode(mode) {
  if (mode === undefined || mode === null || mode === '') {
    return 'DRIVE';
  }
  if (typeof mode !== 'string' || !ALLOWED_TRAVEL_MODES.has(mode)) {
    return null;
  }
  return mode;
}

function toWaypoint(point) {
  return {
    location: {
      latLng: {
        latitude: point.latitude,
        longitude: point.longitude,
      },
    },
  };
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

async function callGoogleMapsApi(url, { method = 'POST', fieldMask, body, apiKey, fetchImpl }) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    // Do not automatically retry 400, 403, or 429 responses from Google Maps Platform APIs.
    const headers = {
      'Content-Type': 'application/json',
      'X-Goog-Api-Key': apiKey,
      'X-Goog-FieldMask': fieldMask,
      'X-Goog-Maps-Solution-ID': SOLUTION_ID,
    };
    const init = {
      method,
      headers,
      signal: controller.signal,
    };
    if (body !== undefined) {
      init.body = JSON.stringify(body);
    }
    const response = await fetchImpl(url, init);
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
  apiKey = process.env.GOOGLE_MAPS_SERVER_API_KEY || '',
  fetchImpl = globalThis.fetch,
} = {}) {
  return http.createServer(async (req, res) => {
    const url = new URL(req.url || '/', 'http://localhost');

    if (req.method === 'GET' && url.pathname === '/healthz') {
      sendJson(res, 200, { ok: true });
      return;
    }

    if (
      req.method !== 'POST' ||
      (url.pathname !== '/api/routes' && url.pathname !== '/api/route-matrix' && url.pathname !== '/api/geocode')
    ) {
      sendJson(res, 404, { error: 'Not found' });
      return;
    }

    if (!apiKey || apiKey === 'REPLACE_WITH_RESTRICTED_SERVER_KEY') {
      sendJson(res, 503, { error: 'Server Google Maps API key is not configured' });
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
        // encodeURIComponent encodes spaces (%20), slashes (%2F), hashes (%23), and plus signs (%2B) for Geocoding v4.
        const upstreamUrl = `${GEOCODE_ADDRESS_BASE_URL}${encodeURIComponent(address)}`;
        const result = await callGoogleMapsApi(upstreamUrl, {
          method: 'GET',
          fieldMask: GEOCODE_FIELD_MASK,
          apiKey,
          fetchImpl,
        });
        sendJson(res, result.status, result.body);
        return;
      }

      const travelMode = normalizeTravelMode(payload.travelMode);
      if (!travelMode) {
        sendJson(res, 400, { error: 'Unsupported travelMode' });
        return;
      }

      if (url.pathname === '/api/routes') {
        if (!isValidLatLng(payload.origin) || !isValidLatLng(payload.destination)) {
          sendJson(res, 400, { error: 'Invalid origin or destination coordinates' });
          return;
        }
        const upstreamBody = {
          origin: toWaypoint(payload.origin),
          destination: toWaypoint(payload.destination),
          travelMode,
          routingPreference: travelMode === 'DRIVE' || travelMode === 'TWO_WHEELER' ? 'TRAFFIC_UNAWARE' : undefined,
          computeAlternativeRoutes: false,
          units: 'METRIC',
        };
        const result = await callGoogleMapsApi(COMPUTE_ROUTES_URL, {
          fieldMask: ROUTES_FIELD_MASK,
          body: upstreamBody,
          apiKey,
          fetchImpl,
        });
        sendJson(res, result.status, result.body);
        return;
      }

      if (!isValidLatLng(payload.origin) || !Array.isArray(payload.destinations) || payload.destinations.length === 0) {
        sendJson(res, 400, { error: 'Invalid origin or destinations array' });
        return;
      }
      const maxElements = travelMode === 'TRANSIT' ? 100 : 625;
      if (payload.destinations.length > maxElements) {
        sendJson(res, 400, { error: `Too many destinations (max ${maxElements} for ${travelMode})` });
        return;
      }
      if (!payload.destinations.every(isValidLatLng)) {
        sendJson(res, 400, { error: 'One or more destination coordinates are invalid' });
        return;
      }
      const upstreamBody = {
        origins: [{ waypoint: toWaypoint(payload.origin) }],
        destinations: payload.destinations.map((dest) => ({ waypoint: toWaypoint(dest) })),
        travelMode,
        routingPreference: travelMode === 'DRIVE' || travelMode === 'TWO_WHEELER' ? 'TRAFFIC_UNAWARE' : undefined,
      };
      const result = await callGoogleMapsApi(COMPUTE_ROUTE_MATRIX_URL, {
        fieldMask: MATRIX_FIELD_MASK,
        body: upstreamBody,
        apiKey,
        fetchImpl,
      });
      sendJson(res, result.status, result.body);
    } catch (err) {
      sendJson(res, 502, { error: err?.name === 'AbortError' ? 'Upstream timeout' : 'Upstream request failed' });
    }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const port = Number.parseInt(process.env.PORT || '8080', 10);
  const server = createProxyServer();
  server.listen(port, () => {
    console.log(`Google Maps Platform proxy listening on port ${port}`);
  });
}
