# MigBuddy completed work

## Stage 1

- [x] **WD-001 — Create a reproducible Android project** (SPEC §3, AC 1–13)

  **Needs** none. Confirm the application ID before using it in public builds. Check the installed Android Studio, JDK and SDK. Record compatible Gradle, plugin and Kotlin versions and the latest stable target supported by that toolchain. Confirm the proposed minimum SDK and UI stack. Compare alternatives and obtain agreement before adding dependencies beyond the agreed stack.

  Create the Gradle wrapper, one app module, a launcher activity, resource folders and local, device, debug and release source sets. Add the required `com.google.android.gms:play-services-location` dependency. Document setup and the actual commands in README.md.

  **Verify** from a clean checkout with `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug`. Install the debug build on a phone and open the launcher. Document `./gradlew :app:connectedDebugAndroidTest` for later device tests. Distinguish empty suites from passing tests.

  **Evidence:** project scaffold and wrapper created on `feature/stage-1-platform`. All 94 Gradle tasks executed successfully in a clean source copy; debug and unsigned release APKs built, unit test task reported `NO-SOURCE`, and lint reported 0 errors and 8 warnings (dependency upgrades, backup rules and icon). Installed the debug APK on a physical Pixel 10 Pro (Android 17 / API 37). ADB installation succeeded and `am start -W` returned `Status: ok`; `dumpsys activity` confirmed `MainActivity` was the top resumed activity. Application ID is provisional until owner confirmation for public builds.
