# AGENTS.md

Android Google Maps rental-listing app (`com.example.caotri.mapapplication`, AGP `8.6.1`, Gradle `8.8`, Kotlin `2.0.21`, Compose BOM `2025.02.00`, Java `17`, `minSdk 24`, `targetSdk 35`, `compileSdk 35`).

- **UI architecture**: Hybrid — `MapsActivity` uses XML Views (`activity_maps.xml`); `DetailLocation` uses Jetpack Compose Material 3 (`DetailLocationScreen.kt`, `MapAppTheme.kt`).
- **Testing strategy & commands**: See [docs/testing.md](docs/testing.md).
- **API keys**: Never hardcode Google Maps API keys in source or XML. Configure `MAPS_API_KEY` and `ROUTES_PROXY_BASE_URL` in `local.properties` (gitignored); `local.defaults.properties` holds safe placeholders.
- **Routes API proxy**: `DirectionFinder` and `MatrixFinder` call the zero-dependency Node.js proxy in `backend/server.mjs` (`POST /api/routes`, `POST /api/route-matrix`) instead of legacy Directions/Distance Matrix endpoints.
- **Release shrinking**: R8 (`minifyEnabled true`, `shrinkResources true`, `proguard-android-optimize.txt`) is enabled for the `release` build type in `app/build.gradle`.
