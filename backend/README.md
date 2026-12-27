# Free Open-Source Map Proxy (OSRM + Nominatim)

Zero-dependency Node.js (>= 20) HTTP proxy powering routing, distance matrices, and geocoding **with zero paid API keys** alongside **MapLibre Native + OpenFreeMap / Protomaps** vector tiles on Android:

- `POST /api/routes` → **OSRM** `GET /route/v1/{profile}/{lon1},{lat1};{lon2},{lat2}`
- `POST /api/route-matrix` → **OSRM** `GET /table/v1/{profile}/...`
- `POST /api/geocode` → **Nominatim** `GET /search?format=jsonv2&limit=1&q=...` (in-memory cache + `>= 1100 ms` rate limiter + custom `User-Agent`)
- `GET /healthz` → `{ "ok": true, "provider": "osrm+nominatim" }`

## Setup

```bash
npm start
```

Configure the Android app in `local.properties` (gitignored):

```properties
# OpenFreeMap (free, no key, no usage limits): liberty | bright | positron
MAP_STYLE_URL=https://tiles.openfreemap.org/styles/liberty
# Or self-hosted Protomaps / PMTiles style JSON:
# MAP_STYLE_URL=https://maps.example.com/style.json

# Backend proxy URL (use http://10.0.2.2:8080 on Android emulator for local dev)
ROUTES_PROXY_BASE_URL=https://your-proxy.example.com
```

## Public Endpoint Usage Policies & Production Notes

- **OpenFreeMap** ([openfreemap.org](https://openfreemap.org/)): Free, open-source vector tiles with no API key or view limits; OpenStreetMap/OpenMapTiles attribution is required and displayed automatically by MapLibre Native. You can also self-host OpenFreeMap or **Protomaps** (`.pmtiles`).
- **Nominatim Usage Policy** ([operations.osmfoundation.org/policies/nominatim](https://operations.osmfoundation.org/policies/nominatim/)): The public `nominatim.openstreetmap.org` server is strictly limited to **at most 1 request per second** across your whole app, requires a unique identifying **`User-Agent`**, requires caching results, and prohibits client-side autocomplete or bulk/scheduled scraping. For production apps with real user traffic, **self-host Nominatim or Photon** (or use a commercial OpenStreetMap provider) via `NOMINATIM_BASE_URL`.
- **OSRM Demo Server**: `router.project-osrm.org` is a fair-use demo instance with no SLA. For production traffic, **self-host OSRM or Valhalla** via `OSRM_BASE_URL`.
- **Self-Hosting Stack**: Use [docker-compose.yml](../docker-compose.yml) and [infra/self-hosting.md](../infra/self-hosting.md) to run self-hosted OSRM, Nominatim, Protomaps (`go-pmtiles`), and this proxy together.
- **Privacy**: `server.mjs` does not log, store, or share user coordinates beyond forwarding requests upstream. Disable request-body logging in any front-end reverse proxy/load balancer.

## Test

```bash
npm test
```
