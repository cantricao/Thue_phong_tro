# AGENTS.md

Android Google Maps rental-listing app (`com.example.caotri.mapapplication`, AGP `8.6.1`, Gradle `8.8`, Java `17`, `minSdk 24`, `targetSdk 35`, `compileSdk 35`).

- **Testing strategy & commands**: See [docs/testing.md](docs/testing.md).
- **API keys**: Never hardcode Google Maps API keys in source or XML. Configure `MAPS_API_KEY` in `local.properties` (gitignored); `local.defaults.properties` holds the safe placeholder `DEFAULT_API_KEY`.
- **Release shrinking**: R8 (`minifyEnabled true`, `shrinkResources true`, `proguard-android-optimize.txt`) is enabled for the `release` build type in `app/build.gradle`.
