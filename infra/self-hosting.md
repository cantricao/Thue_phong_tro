# Self-Hosting OSRM, Nominatim, and Protomaps

This guide runs the full open-source map stack defined in [docker-compose.yml](../docker-compose.yml) with **zero paid API keys** and no public demo-server rate limits.

## Architecture

| Service | Image | Exposed Port | Purpose |
| --- | --- | --- | --- |
| `osm-download` | `alpine:3.21` | none (one-shot) | Downloads Geofabrik OSM extract once into `osm-data` volume |
| `osrm-prepare` | `ghcr.io/project-osrm/osrm-backend:v6.0.0` | none (one-shot) | Builds MLD graph (`extract`, `partition`, `customize`) once |
| `osrm` | `ghcr.io/project-osrm/osrm-backend:v6.0.0` | internal `5000` | Routing (`/route/v1`) and distance matrix (`/table/v1`) |
| `nominatim` | `mediagis/nominatim:5.3.3` | internal `8080` | Geocoding (`/search`) using `/nominatim/data/<region>.osm.pbf` |
| `pmtiles` | `protomaps/go-pmtiles:v1.31.2` | `127.0.0.1:8081` | Serves TileJSON (`/<region>.json`) and ZXY vector tiles (`/<region>/{z}/{x}/{y}.mvt`) |
| `proxy` | `./backend` (`node:22-alpine`) | `127.0.0.1:8080` | Public API entry point called by the Android app (`NOMINATIM_MIN_INTERVAL_MS=0`) |

## Minimum Sizing (Vietnam extract, ~321 MB `.osm.pbf`)

- **RAM**: 4 GB minimum (8 GB recommended during initial Nominatim + OSRM preprocessing).
- **Disk**: 20 GB SSD/NVMe (shared PBF, OSRM MLD graph, Nominatim PostgreSQL DB, PMTiles archive).

## Quick Start

1. Create `.env` from the template and set a strong `NOMINATIM_PASSWORD` and your public `PMTILES_PUBLIC_URL`:

   ```bash
   cp .env.selfhost.example .env
   ```

2. Extract Vietnam vector tiles into `infra/tiles/vietnam.pmtiles` (replace the build date with the latest daily build from <https://maps.protomaps.com/builds>):

   ```bash
   docker run --rm -v "${PWD}/infra/tiles:/tiles" protomaps/go-pmtiles:v1.31.2 \
     extract https://build.protomaps.com/20261220.pmtiles /tiles/vietnam.pmtiles \
     --bbox=102.1,8.1,109.5,23.5 --download-threads=8
   ```

3. Start the stack:

   ```bash
   docker compose up -d
   docker compose logs -f osm-download osrm-prepare nominatim
   ```

   Wait until `nominatim` reports ready (`docker compose ps` shows `(healthy)`). First boot downloads and imports Vietnam once; later restarts reuse the named volumes (`osm-data`, `nominatim-db`, `nominatim-flatnode`).

4. Verify endpoints locally:

   ```bash
   curl -sf http://127.0.0.1:8080/healthz
   curl -sf http://127.0.0.1:8081/vietnam.json | head -c 300
   ```

## Serving a MapLibre Style JSON for Protomaps

`go-pmtiles serve` exposes **TileJSON and ZXY `.mvt` tiles**, not MapLibre `style.json`, sprites, or glyph PBFs. To use self-hosted Protomaps on Android MapLibre Native:

1. Generate or download a Protomaps basemap style JSON (e.g. from <https://maps.protomaps.com/> → *Get style JSON*) along with the matching `sprites/` and `fonts/` assets.
2. In your `style.json`, point the `protomaps` vector source to your `go-pmtiles` TileJSON URL (or ZXY template):

   ```json
   "sources": {
     "protomaps": {
       "type": "vector",
       "url": "https://tiles.example.com/vietnam.json",
       "attribution": "© OpenStreetMap contributors, Protomaps"
     }
   }
   ```

3. Serve `style.json`, `sprites/`, and `fonts/` over HTTPS from your reverse proxy (Caddy/Nginx) or object storage/CDN (e.g. Cloudflare R2 / S3).
4. Keep OpenFreeMap (`https://tiles.openfreemap.org/styles/liberty`) if you want free hosted vector tiles without managing style/sprite/glyph assets yourself.

## Android App Configuration

Update `local.properties` (gitignored):

```properties
ROUTES_PROXY_BASE_URL=https://api.example.com
MAP_STYLE_URL=https://maps.example.com/style.json
```

(For local Android emulator testing with `PROXY_BIND_ADDR=0.0.0.0`, use `http://10.0.2.2:8080` on a debug build or run behind a local HTTPS proxy.)

## Security, Privacy & Maintenance

- **Terminate TLS** in front of `proxy` (port `8080`) and `pmtiles` (port `8081`); neither `osrm` nor PostgreSQL `5432` is exposed outside `maps-net`.
- **Disable request-body logging** in Caddy/Nginx/load balancers so user coordinates sent to `/api/routes`, `/api/route-matrix`, and `/api/geocode` are not stored on disk.
- **Updating OSM data**: Replace the extract by running `docker compose down`, removing `osm-data` (and `nominatim-db` if re-importing Nominatim cleanly), then `docker compose up -d`.
- **Attribution**: Maps built from OpenStreetMap / Protomaps require visible OSM attribution, which MapLibre Native renders automatically from the style source's `attribution` field.
