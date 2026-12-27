# AGENTS.md

Android MapLibre rental-listing app (`com.example.caotri.mapapplication`, AGP `9.5.3`, Gradle `9.9.4`, built-in Kotlin `2.2.10`, Compose BOM `2025.12.00`, Navigation 3 `1.2.2`, Adaptive `1.3.0`, MapLibre Native `13.8.1`, LocationButton `1.0.0-alpha01`, Java `17`, `minSdk 24`, `targetSdk 37`, `compileSdk 37`).

- **UI architecture**: Single-Activity Jetpack Compose Material 3 (`MapsActivity.kt`, `AppNavigation.kt` with Navigation 3 + `SupportingPaneSceneStrategy`, `MapsScreen.kt` wrapping MapLibre `MapView` with `GeoJsonSource`/`CircleLayer`/`LineLayer`, `DetailLocationScreen.kt`, `MapAppTheme.kt`).
- **Testing strategy & commands**: See [docs/testing.md](docs/testing.md).
- **Map styles & proxy**: No paid API keys required. Configure `MAP_STYLE_URL` (defaults to OpenFreeMap `https://tiles.openfreemap.org/styles/liberty`; also supports self-hosted Protomaps `.pmtiles` styles) and `ROUTES_PROXY_BASE_URL` in `local.properties` (gitignored); `local.defaults.properties` holds safe defaults.
- **Backend proxy**: `DirectionFinder`, `MatrixFinder`, and `Geocoding` call the zero-dependency Node.js proxy in `backend/server.mjs` (`POST /api/routes`, `POST /api/route-matrix`, `POST /api/geocode`) backed by open-source **OSRM** and **Nominatim** (with in-memory geocode caching, `User-Agent`, and `>= 1100 ms` rate limiting). For self-hosted production OSRM/Nominatim/Protomaps, see `docker-compose.yml` and `infra/self-hosting.md`.
- **Release shrinking**: R8 (`minifyEnabled true`, `shrinkResources true`, `proguard-android-optimize.txt`) is enabled for the `release` build type in `app/build.gradle`.
