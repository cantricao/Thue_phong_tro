# Testing Strategy

This project is a **single-Activity pure Jetpack Compose Material 3** app (`MapsActivity.kt`, `AppNavigation.kt` with Navigation 3 `1.2.2` + `SupportingPaneSceneStrategy` `1.3.0`, `MapsScreen.kt` with `org.maplibre.gl:android-sdk:13.8.1` + `locationbutton-compose:1.0.0-alpha01`, `DetailLocationScreen.kt`), Java/Kotlin 17, Gradle 9.9.4, AGP 9.5.3 (built-in Kotlin 2.2.10), `compileSdk 37`, `targetSdk 37`, plus a zero-dependency Node.js open-source proxy (`backend/` using OSRM + Nominatim).

## Test Frameworks

- **Local Unit & Compose UI Tests (`app/src/test/`)**: JUnit 4 (`4.13.2`), Robolectric (`4.14.1`, `sdk = 34`), Compose BOM (`2025.12.00`), `androidx.compose.ui:ui-test-junit4`, `androidx.test:core` (`1.6.1`), `androidx.test.ext:junit` (`1.2.1`), and Espresso (`3.6.1`).
- **Instrumented Tests (`app/src/androidTest/`)**: `androidx.test.ext:junit` (`1.2.1`), `androidx.test:runner` (`1.6.2`), `androidx.test:rules` (`1.6.1`), Espresso (`3.6.1`), and `androidx.compose.ui:ui-test-junit4`.
- **Backend Proxy Tests (`backend/`)**: Node.js built-in test runner (`node --test server.test.mjs`).
- **Code Coverage**: JaCoCo (`0.8.12`) via the `jacocoTestReport` Gradle task (XML and HTML reports covering both Java and Kotlin classes).

## Current Test Suites

- `app/src/test/java/com/example/caotri/mapapplication/ExampleUnitTest.java` — Covers `Route` data access, `DirectionFinder` / `MatrixFinder` proxy response parsing, `Geocoding` proxy response parsing, `MapsActivity.hasAnyLocationPermission`, `MapsActivity.shouldPromptOpenSettings`, and `MapsActivity.selectBestLocation`.
- `app/src/test/java/com/example/caotri/mapapplication/DetailLocationComposeTest.kt` — Runs `DetailLocationScreen` locally under Robolectric with `createComposeRule()`, verifies rendered listing fields, `onShareClick` / `onDirectionsClick` callbacks, `formatAreaText` superscript formatting, Navigation 3 `Parcelable` route round-trips (`MapRoute`, `ListingDetailRoute`), and `MapsActivity.MATRIX_BATCH_SIZE == 50`.
- `app/src/androidTest/java/com/example/caotri/mapapplication/ApplicationTest.java` — Basic AndroidX instrumented context verification test.
- `backend/server.test.mjs` — Covers `/healthz`, `POST /api/routes` (OSRM `lon,lat` order), `POST /api/route-matrix` (OSRM table API + null handling), and `POST /api/geocode` (Nominatim `User-Agent`, in-memory caching, `>= 1100 ms` rate limiting), and no auto-retry on HTTP `429`.

## Commands

Run local unit tests and Robolectric Compose UI tests:

```bash
./gradlew testDebugUnitTest
```

Generate JaCoCo XML/HTML coverage reports (output under `app/build/reports/jacoco/jacocoTestReport/`):

```bash
./gradlew jacocoTestReport
```

Compile instrumented tests (requires an emulator or physical device to execute `connectedDebugAndroidTest`):

```bash
./gradlew compileDebugAndroidTestJavaWithJavac
```

Build and verify R8 minification & resource shrinking for release:

```bash
./gradlew assembleRelease
```

## Notes

- No DI framework (Hilt/Koin) or screenshot-testing plugin is currently installed.
- If `repo.maven.apache.org` rate-limits downloads (HTTP `429`), use a Gradle init script pointing Maven Central to `https://maven-central.storage-download.googleapis.com/maven2/` and forwarding `robolectric.dependency.repo.url` to `Test` tasks.
