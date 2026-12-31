# Actwire Android proof of concept

Android 9+ (API 28), ARM64, Vulkan 1.1. Built against SDK 35 with the official Blood 0.0.28 `ui.android` BloodView/Vulkan host. The animated status chip, live transcript preview, listener state machine, PCM peak meter, and local speech inference are written in Blood. The speech engine uses pinned BloodASR (English, ~30.4 MB model). Android requires a small Kotlin/JNI host for Activity, permission requests, foreground service, AudioRecord, notifications and WindowManager. This is not a claim of an all-Blood Android OS integration.

## Build on macOS or Linux

Install Blood 0.0.28, JDK 17 or newer, [Kotlin compiler 2.2.21](https://github.com/JetBrains/kotlin/releases/tag/v2.2.21) (unzip the compiler distribution), Android SDK command-line tools and the following components:

```bash
export KOTLIN_HOME="$HOME/tools/kotlinc" # change to your unpacked Kotlin 2.2.21 directory
export ANDROID_HOME="$HOME/Library/Android/sdk" # macOS; change to your own SDK path on Linux
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
sdkmanager "platforms;android-35" "build-tools;36.0.0" "ndk;28.2.13676358" "platform-tools"
sdkmanager --licenses
./apps/android/build.sh
adb install -r apps/android/build/Actwire-dev.apk
adb shell am start -n com.pylotlight.actwire/.MainActivity
```

Set `BLOOD=/path/to/blood` if it is not on PATH; `ANDROID_NDK_HOME` can override the default SDK subdirectory. Build script stages integrity-verified host files from the workspace lock (Blood v0.0.28, commit c3b7430d145ebedb7248e0b92a86780d14c8c211), then builds the separately loaded BloodASR library and bundles the SHA-256-verified English model and upstream notices. Building needs internet access for those pinned inputs; the installed app does not request INTERNET permission. It then links the UI shared library; aapt2, javac (upstream BloodView only), kotlinc (Actwire platform host), d8 (including kotlin-stdlib.jar) and apksigner package a locally signed development APK. The development signing key stays under ignored `build/`. Actwire platform integration is Kotlin; unchanged upstream BloodView/Accessibility/Editor Java sources are required by Blood's native Android host. JNI C is a thin ABI bridge. Kotlin stdlib is Apache-2.0. Build Tools 36.0.0 is required for a Kotlin 2.2-compatible D8 (at least 8.10.21). Upstream Blood and UI source are MIT-licensed (Copyright 2026 Anomaly); include the license notice when distributing upstream-derived binaries. No third-party host files are committed here.

## What the controls do

- **Preview animation**: local UI only, never starts the microphone; tap again to return to idle.
- **Enable floating listener**: grants RECORD_AUDIO (runtime), notifications (Android 13+), and drawing over other apps (special Settings permission). Starts the microphone foreground service from the visible Activity, not from a hidden process.
- Tap the small status chip at the top of the screen: prepares/opens the bundled English model first, then starts actual 16 kHz, mono, signed 16-bit PCM from AudioRecord. The first launch copies the verified public model into app-private no-backup storage and prepares reusable weights there; only public model files are persisted. Listening appears only after successful PCM capture starts.
- The microphone capture thread passes quarter-second chunks through a bounded in-memory queue to a separate serial BloodASR worker. The overlay displays actual committed words plus the changing partial suffix, not synthetic text. The overlay grows only while listening/preparing/finalizing or when there is a result; for readability it shows the last 120 Unicode codepoints. Tap again to stop capture and flush the final transcript; the notification stop disables the service and discards the session.
- Capture expires after 30 seconds; screen-off, service shutdown, or overlay removal stops capture and discards the session. No microphone data or transcript is written to disk, sent across a network, or supplied to a cloud model. PCM buffers are cleared after use. The transcript remains in memory only until the next session, disabling the service, or screen-off. Recognition may lag on a slow device; a full queue stops capture instead of silently dropping speech.
- The chip is a normal application overlay, not a privileged system assistant. Secure/system windows, OEM restrictions, and Android Auto may prevent it from appearing. No accessibility controls, command execution, Android Auto integration, always-on wake word, or LLM are implemented. Speech-to-text is implemented but remains unverified on a physical Android device.

## Verification

- Blood 0.0.28 workspace check and two Android package VM tests (phase mapping / PCM meter): passed.
- Official BloodView Java host compile-checked against Android 35 using ECJ (Java 8 target, host JRE LambdaMetafactory class supplied for lambda bytecode, temporary generated-R stub). All five Actwire Kotlin host sources compile with Kotlin 2.2.21, target JVM 1.8, against SDK 35 and only the above upstream host/generated-R classes; three Android deprecation warnings.
- Blood native codegen for Android ARM64 (emit IR) passed; expected native exports and slice ABI verified in IR. C JNI syntax passed against official OpenJDK JNI headers and the actual generated BloodASR C header.
- All seventeen `@JvmStatic external` methods have matching static JNI descriptors in the compiled JVM class file. D8 8.10.21 from Google Maven successfully dexed the clean Actwire and upstream host classes with Kotlin stdlib against SDK 35 (min API 28).
- JVM transcript delta smoke tests in tests/TranscriptTest.kt passed, including open-suffix updates, committed-word replacement, final flush and invalid offset.
- Shell syntax and missing-SDK exit checked; actual NDK shared-library link, AAPT/zipalignment/signing and physical-device launch have not been verified in the cloud environment (no full SDK/NDK/JDK). No APK is represented as built.

Device gates: install on ARM64 phone, confirm Vulkan initialization, overlay clipping and actual speech preview, first-run model preparation, 30-second bound, partial/final recognition on spoken English, confirm tap/notification/screen lock stop actual microphone capture and no late results appear, verify OS microphone indicator and meter react only to successful reads, test denied/revoked permissions and foreground-service OS/OEM restrictions. Validate hot reload and native ABI symbols before claiming runtime parity.
