# Testing Strategy

This project uses XML Views (no Jetpack Compose), Java 17, Gradle 8.8, and AGP 8.6.1.

## Test Frameworks

- **Local Unit Tests (`app/src/test/`)**: JUnit 4 (`4.13.2`), Robolectric (`4.14.1`, `sdk = 34`), `androidx.test:core` (`1.6.1`), `androidx.test.ext:junit` (`1.2.1`), and Espresso (`3.6.1`).
- **Instrumented Tests (`app/src/androidTest/`)**: `androidx.test.ext:junit` (`1.2.1`), `androidx.test:runner` (`1.6.2`), `androidx.test:rules` (`1.6.1`), and Espresso (`3.6.1`).
- **Code Coverage**: JaCoCo (`0.8.12`) via the `jacocoTestReport` Gradle task (XML and HTML reports).

## Current Test Suites

- `app/src/test/java/com/example/caotri/mapapplication/ExampleUnitTest.java` — Covers `Route` data access, `DirectionFinder.decodePolyLine` edge cases, `MapsActivity.hasAnyLocationPermission` (fine-only, coarse-only, denied, null/empty), and `MapsActivity.selectBestLocation` accuracy selection.
- `app/src/test/java/com/example/caotri/mapapplication/DetailLocationRobolectricTest.java` — Runs `DetailLocation` locally under Robolectric and asserts rendered listing fields and share button visibility using Espresso.
- `app/src/androidTest/java/com/example/caotri/mapapplication/ApplicationTest.java` — Basic AndroidX instrumented context verification test.

## Commands

Run local unit tests and Robolectric/Espresso tests:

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
- If `repo.maven.apache.org` rate-limits downloads (HTTP `429`), use a Gradle init script pointing Maven Central to `https://maven-central.storage-download.googleapis.com/maven2/`.
