# MigBuddy

Unofficial Android companion for MigAppka. See [SPEC.md](SPEC.md) and [TODO.md](TODO.md).

## Development setup

- Android Studio 2026.2 (installed build 262.10968.63.2623.17261753).
- JDK 25 (Android Studio bundled JBR 25.0.4.1); Java bytecode target 17.
- Gradle 9.4.1 (checked-in wrapper with distribution SHA-256), Android Gradle Plugin 9.2.0 and built-in Kotlin 2.2.10.
- Android SDK 37.0, Build Tools 36.0.0, minimum Android 10 (API 29), target API 37.
- Jetpack Compose and Material 3. Preferences will use DataStore when WD-008 implements persistence.
- Bundled Poppins font under the [SIL Open Font License 1.1](app/src/main/assets/licenses/Poppins-OFL.txt).
- The provisional application ID is `com.proprock.migbuddy`; confirm with the owner before distributing builds.

Install the SDK and build tools via Android Studio's SDK Manager. Set `ANDROID_HOME` to the SDK directory and `JAVA_HOME` to the bundled JDK or set them via your IDE. On macOS with the standard install locations:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
```

To install, open and execute instrumentation tests on an authorized Android device:

```sh
"$ANDROID_HOME/platform-tools/adb" devices -l
./gradlew :app:installDebug
"$ANDROID_HOME/platform-tools/adb" shell am start -n com.proprock.migbuddy/.MainActivity
./gradlew :app:connectedDebugAndroidTest
```

The launcher opens the passenger screen. The passenger chooses an activation delay of 1–60 seconds (5 by default) with round minus and plus buttons, then the alert methods and alarm sound. Watch my back checks Google Play services, the physical activity and notification permissions, and notification settings before the countdown. After the countdown, a foreground service keeps the session running and Activity Recognition transitions are registered. Reminder sound, vibration and notification content are completed in WD-014–WD-016. Debug and release source sets are reserved for variant-specific code in subsequent tickets. The release APK produced by the baseline is unsigned.

### Debug diagnostics

Debug builds record each session decision (see `diagnostics/Diagnostics.kt`) into a bounded log at `files/diagnostics/log.txt` in the app's private storage, and mirror it to Logcat under `MigBuddyDiagnostics`. The log keeps the newest 2,000 short lines in recording order and evicts the oldest first. Each line starts with the phone's local clock time when it was recorded, `yyyy-MM-dd HH:mm:ss`; a transition delivered at least a second late also shows its own event time. Lines written before WD-032 used monotonic seconds: press Clear Logs once after updating. The log is never uploaded. Release builds record nothing.

See `docs/acceptance-tests.md` for the acceptance map. The default device suite replaces Google Play services with a scripted fake; the live registration test runs only with `-Pandroid.testInstrumentationRunnerArguments.liveServices=true`.

### Device test plan

Choose the cheapest device that can fail for the change:

1. Every change: `./gradlew :app:testDebugUnitTest` (JVM, no device).
2. End of each ticket: the API 29 emulator (minimum SDK, old Play services, manifest foreground-service types) keeps running for the whole stage. Run `connectedDebugAndroidTest` and any manual scenario there.
3. Once per ticket that touches real hardware behavior: the Pixel (API 37, target SDK, `specialUse` service, notification permission, locked screen). Batch all phone checks into one unlocked session and use `installDebug installDebugAndroidTest` with `adb shell am instrument -e class …`. `connectedDebugAndroidTest` uninstalls the app, so do not use it on the phone.
4. End of each stage, before merging: also run the instrumentation suite on the API 32 emulator. Use it earlier only if a ticket changes behavior specific to API 31–32. No API 37 emulator is needed because the Pixel covers that version.

Toolchain reference: [AGP 9.2 compatibility](https://developer.android.com/build/releases/agp-9-2-0-release-notes).

## Initial build evidence (WD-001)

The full build command succeeded both in the working tree and in a clean source copy on 2026-12-20. The clean copy executed all 94 tasks. Debug and unsigned release APKs were generated. `testDebugUnitTest` reported `NO-SOURCE`; lint reported zero errors and eight warnings (newer dependency versions, data extraction rules and the missing custom launcher icon). The debug APK was subsequently installed and launched on a physical Pixel 10 Pro running Android 17 (API 37). ADB reported a successful installation and launch, and the activity manager confirmed MainActivity was resumed.
