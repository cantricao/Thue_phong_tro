import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_NOMINATIM_BASE_URL,
  DEFAULT_NOMINATIM_USER_AGENT,
  DEFAULT_OSRM_BASE_URL,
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

test('healthz returns ok with open-source provider info and no API key required', async () => {
  await withServer({}, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/healthz`);
    assert.equal(res.status, 200);
    assert.deepEqual(await res.json(), { ok: true, provider: 'osrm+nominatim' });
  });
});

test('POST /api/routes uses OSRM lon,lat order and maps polyline/distance/duration', async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    return new Response(
      JSON.stringify({
        code: 'Ok',
        routes: [{ distance: 772.4, duration: 165.2, geometry: '_p~iF~ps|U_ulLnnqC' }],
      }),
      { status: 200, headers: { 'Content-Type': 'application/json' } }
    );
  };

  await withServer({ fetchImpl }, async (baseUrl) => {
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
    assert.deepEqual(data, {
      routes: [
        {
          distanceMeters: 772,
          duration: '165s',
          polyline: { encodedPolyline: '_p~iF~ps|U_ulLnnqC' },
        },
      ],
    });
    assert.equal(calls.length, 1);
    assert.equal(
      calls[0].url,
      `${DEFAULT_OSRM_BASE_URL}/route/v1/driving/106.69,10.77;106.7,10.78?overview=full&geometries=polyline&alternatives=false`
    );
  });
});

test('POST /api/route-matrix calls OSRM table API, maps nulls to ROUTE_NOT_FOUND, and does not retry on 429', async () => {
  let callCount = 0;
  const fetchImpl = async (url) => {
    callCount += 1;
    if (callCount === 1) {
      assert.equal(
        url,
        `${DEFAULT_OSRM_BASE_URL}/table/v1/driving/106.69,10.77;106.7,10.78;106.71,10.79?sources=0&destinations=1;2&annotations=distance,duration`
      );
      return new Response(
        JSON.stringify({
          code: 'Ok',
          distances: [[822.2, null]],
          durations: [[160.1, null]],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response(JSON.stringify({ error: 'Rate limited' }), { status: 429 });
  };

  await withServer({ fetchImpl }, async (baseUrl) => {
    const okRes = await fetch(`${baseUrl}/api/route-matrix`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        origin: { latitude: 10.77, longitude: 106.69 },
        destinations: [
          { latitude: 10.78, longitude: 106.70 },
          { latitude: 10.79, longitude: 106.71 },
        ],
      }),
    });
    assert.equal(okRes.status, 200);
    assert.deepEqual(await okRes.json(), [
      {
        originIndex: 0,
        destinationIndex: 0,
        distanceMeters: 822,
        duration: '160s',
        condition: 'ROUTE_EXISTS',
        status: {},
      },
      {
        originIndex: 0,
        destinationIndex: 1,
        condition: 'ROUTE_NOT_FOUND',
        status: {},
      },
    ]);

    const quotaRes = await fetch(`${baseUrl}/api/route-matrix`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        origin: { latitude: 10.77, longitude: 106.69 },
        destinations: [{ latitude: 10.78, longitude: 106.70 }],
      }),
    });
    assert.equal(quotaRes.status, 429);
    assert.equal(callCount, 2);
  });
});

test('POST /api/geocode sends User-Agent, caches results, throttles calls, and does not retry on 429', async () => {
  const calls = [];
  const sleeps = [];
  let fakeNow = 10_000;
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    if (calls.length === 1) {
      return new Response(
        JSON.stringify([
          {
            place_id: 12345,
            lat: '10.7701',
            lon: '106.6902',
            display_name: '7/1 King St #2, HCMC',
          },
        ]),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response(JSON.stringify({ error: 'Rate limited' }), { status: 429 });
  };

  await withServer(
    {
      fetchImpl,
      nominatimMinIntervalMs: 1100,
      nowImpl: () => fakeNow,
      sleepImpl: async (ms) => {
        sleeps.push(ms);
        fakeNow += ms;
      },
    },
    async (baseUrl) => {
      const okRes = await fetch(`${baseUrl}/api/geocode`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ address: '7/1 King St #2+A' }),
      });
      assert.equal(okRes.status, 200);
      assert.deepEqual(await okRes.json(), {
        results: [
          {
            placeId: '12345',
            location: { latitude: 10.7701, longitude: 106.6902 },
            formattedAddress: '7/1 King St #2, HCMC',
          },
        ],
      });
      assert.ok(calls[0].url.startsWith(`${DEFAULT_NOMINATIM_BASE_URL}/search?`));
      assert.equal(calls[0].init.headers['User-Agent'], DEFAULT_NOMINATIM_USER_AGENT);

      // Cached lookup should not hit Nominatim again.
      const cachedRes = await fetch(`${baseUrl}/api/geocode`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ address: '7/1 king st #2+a' }),
      });
      assert.equal(cachedRes.status, 200);
      assert.equal(calls.length, 1);

      // Distinct address should respect the >=1100ms spacing and stop on 429 without retry.
      fakeNow += 200;
      const quotaRes = await fetch(`${baseUrl}/api/geocode`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ address: '123 Main St' }),
      });
      assert.equal(quotaRes.status, 429);
      assert.equal(calls.length, 2);
      assert.deepEqual(sleeps, [900]);
    }
  );
});
