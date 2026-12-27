# AGENTS.md

Android Google Maps rental-listing app (`com.example.caotri.mapapplication`, AGP `9.5.3`, Gradle `9.9.4`, built-in Kotlin `2.2.10`, Compose BOM `2025.12.00`, Navigation 3 `1.2.2`, Adaptive `1.3.0`, Maps Compose `6.7.2`, LocationButton `1.0.0-alpha01`, Java `17`, `minSdk 24`, `targetSdk 37`, `compileSdk 37`).

- **UI architecture**: Single-Activity Jetpack Compose Material 3 (`MapsActivity.kt`, `AppNavigation.kt` with Navigation 3 + `SupportingPaneSceneStrategy`, `MapsScreen.kt`, `DetailLocationScreen.kt`, `MapAppTheme.kt`).
- **Testing strategy & commands**: See [docs/testing.md](docs/testing.md).
- **API keys**: Never hardcode Google Maps API keys in source or XML. Configure `MAPS_API_KEY` (Maps SDK only) and `ROUTES_PROXY_BASE_URL` in `local.properties` (gitignored); `local.defaults.properties` holds safe placeholders.
- **Backend proxy**: `DirectionFinder`, `MatrixFinder`, and `Geocoding` call the zero-dependency Node.js proxy in `backend/server.mjs` (`POST /api/routes`, `POST /api/route-matrix`, `POST /api/geocode`) targeting Routes API v2 (`TRAFFIC_UNAWARE` Essentials) and Geocoding API v4.
- **Release shrinking**: R8 (`minifyEnabled true`, `shrinkResources true`, `proguard-android-optimize.txt`) is enabled for the `release` build type in `app/build.gradle`.
