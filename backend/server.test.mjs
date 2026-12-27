import test from 'node:test';
import assert from 'node:assert/strict';
import {
  COMPUTE_ROUTES_URL,
  COMPUTE_ROUTE_MATRIX_URL,
  GEOCODE_ADDRESS_BASE_URL,
  GEOCODE_FIELD_MASK,
  MATRIX_FIELD_MASK,
  ROUTES_FIELD_MASK,
  SOLUTION_ID,
  createProxyServer,
} from './server.mjs';

async function withServer(options, fn) {
  const server = createProxyServer(options);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  try {
    await fn(`http://127.0.0.1:${port}`);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

test('healthz returns ok without requiring an API key', async () => {
  await withServer({ apiKey: '' }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/healthz`);
    assert.equal(res.status, 200);
    assert.deepEqual(await res.json(), { ok: true });
  });
});

test('POST /api/routes forwards request with required Routes API headers and field mask', async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    return new Response(
      JSON.stringify({
        routes: [{ distanceMeters: 772, duration: '165s', polyline: { encodedPolyline: 'abc' } }],
      }),
      { status: 200, headers: { 'Content-Type': 'application/json' } }
    );
  };

  await withServer({ apiKey: 'test-server-key', fetchImpl }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/routes`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        origin: { latitude: 10.77, longitude: 106.69 },
        destination: { latitude: 10.78, longitude: 106.70 },
        travelMode: 'DRIVE',
      }),
    });
    assert.equal(res.status, 200);
    const data = await res.json();
    assert.equal(data.routes[0].distanceMeters, 772);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, COMPUTE_ROUTES_URL);
    assert.equal(calls[0].init.headers['X-Goog-Api-Key'], 'test-server-key');
    assert.equal(calls[0].init.headers['X-Goog-FieldMask'], ROUTES_FIELD_MASK);
    assert.equal(calls[0].init.headers['X-Goog-Maps-Solution-ID'], SOLUTION_ID);
    assert.equal(JSON.parse(calls[0].init.body).routingPreference, 'TRAFFIC_UNAWARE');
  });
});

test('POST /api/route-matrix validates coordinates and does not retry on HTTP 429', async () => {
  let callCount = 0;
  let lastBody = null;
  const fetchImpl = async (url, init) => {
    callCount += 1;
    lastBody = JSON.parse(init.body);
    assert.equal(url, COMPUTE_ROUTE_MATRIX_URL);
    assert.equal(init.headers['X-Goog-FieldMask'], MATRIX_FIELD_MASK);
    return new Response(JSON.stringify({ error: { message: 'Quota exceeded' } }), { status: 429 });
  };

  await withServer({ apiKey: 'test-server-key', fetchImpl }, async (baseUrl) => {
    const badRes = await fetch(`${baseUrl}/api/route-matrix`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ origin: { latitude: 999, longitude: 0 }, destinations: [] }),
    });
    assert.equal(badRes.status, 400);
    assert.equal(callCount, 0);

    const quotaRes = await fetch(`${baseUrl}/api/route-matrix`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        origin: { latitude: 10.77, longitude: 106.69 },
        destinations: [{ latitude: 10.78, longitude: 106.70 }],
      }),
    });
    assert.equal(quotaRes.status, 429);
    assert.equal(callCount, 1);
    assert.equal(lastBody.routingPreference, 'TRAFFIC_UNAWARE');
  });
});

test('POST /api/geocode encodes special characters, sets Geocoding v4 headers, and does not retry on 429', async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    if (calls.length === 1) {
      return new Response(
        JSON.stringify({
          results: [
            {
              placeId: 'ChIJ123',
              location: { latitude: 10.77, longitude: 106.69 },
              formattedAddress: '7/1 King St #2, HCMC',
            },
          ],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response(JSON.stringify({ error: { message: 'Rate limited' } }), { status: 429 });
  };

  await withServer({ apiKey: 'test-server-key', fetchImpl }, async (baseUrl) => {
    const badRes = await fetch(`${baseUrl}/api/geocode`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ address: '   ' }),
    });
    assert.equal(badRes.status, 400);
    assert.equal(calls.length, 0);

    const okRes = await fetch(`${baseUrl}/api/geocode`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ address: '7/1 King St #2+A' }),
    });
    assert.equal(okRes.status, 200);
    const data = await okRes.json();
    assert.equal(data.results[0].location.latitude, 10.77);
    assert.equal(calls[0].url, `${GEOCODE_ADDRESS_BASE_URL}7%2F1%20King%20St%20%232%2BA`);
    assert.equal(calls[0].init.method, 'GET');
    assert.equal(calls[0].init.headers['X-Goog-Api-Key'], 'test-server-key');
    assert.equal(calls[0].init.headers['X-Goog-FieldMask'], GEOCODE_FIELD_MASK);
    assert.equal(calls[0].init.headers['X-Goog-Maps-Solution-ID'], SOLUTION_ID);

    const quotaRes = await fetch(`${baseUrl}/api/geocode`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ address: '123 Main St' }),
    });
    assert.equal(quotaRes.status, 429);
    assert.equal(calls.length, 2);
  });
});
