# Actwire Android proof of concept

Android 9+ (API 28), ARM64, Vulkan 1.1. Built against SDK 35 with the official Blood 0.0.28 `ui.android` BloodView/Vulkan host. The animated status chip, listener state machine, and PCM peak meter are written in Blood. Android requires a small Kotlin/JNI host for Activity, permission requests, foreground service, AudioRecord, notifications and WindowManager. This is not a claim of an all-Blood Android OS integration.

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

Set `BLOOD=/path/to/blood` if it is not on PATH; `ANDROID_NDK_HOME` can override the default SDK subdirectory. Build script stages integrity-verified host files from the workspace lock (Blood v0.0.28, commit c3b7430d145ebedb7248e0b92a86780d14c8c211), then links the shared library; aapt2, javac (upstream BloodView only), kotlinc (Actwire platform host), d8 (including kotlin-stdlib.jar) and apksigner package a locally signed development APK. The development signing key stays under ignored `build/`. Actwire platform integration is Kotlin; unchanged upstream BloodView/Accessibility/Editor Java sources are required by Blood's native Android host. JNI C is a thin ABI bridge. Kotlin stdlib is Apache-2.0. Build Tools 36.0.0 is required for a Kotlin 2.2-compatible D8 (at least 8.10.21). Upstream Blood and UI source are MIT-licensed (Copyright 2026 Anomaly); include the license notice when distributing upstream-derived binaries. No third-party host files are committed here.

## What the controls do

- **Preview animation**: local UI only, never starts the microphone; tap again to return to idle.
- **Enable floating listener**: grants RECORD_AUDIO (runtime), notifications (Android 13+), and drawing over other apps (special Settings permission). Starts the microphone foreground service from the visible Activity, not from a hidden process.
- Tap the small status chip at the top of the screen: requests actual 16-bit PCM from AudioRecord. Listening appears only when PCM is successfully read. Tap again to stop, or use the persistent notification stop action.
- Capture expires after 30 seconds and stops on screen-off, service shutdown, or when the overlay is removed. No microphone data is written to disk, sent across a network, or passed to a model; the only output of the temporary PCM is the Blood peak-meter calculation.
- The chip is a normal application overlay, not a privileged system assistant. Secure/system windows, OEM restrictions, and Android Auto may prevent it from appearing. No accessibility controls, command execution, Android Auto integration, always-on wake word, ASR or LLM are implemented.

## Verification

- Blood 0.0.28 workspace check and two Android package VM tests (phase mapping / PCM meter): passed.
- Official BloodView Java host compile-checked against Android 35 using ECJ (Java 8 target, host JRE LambdaMetafactory class supplied for lambda bytecode, temporary generated-R stub). All four Actwire Kotlin host sources compile with Kotlin 2.2.21, target JVM 1.8, against SDK 35 and only the above upstream host/generated-R classes; three Android deprecation warnings.
- Blood native codegen for Android ARM64 (emit IR) passed; expected native exports and slice ABI verified in IR. C JNI syntax passed against official OpenJDK JNI headers.
- All ten `@JvmStatic external` methods have matching static JNI descriptors in the compiled JVM class file. D8 8.10.21 from Google Maven successfully dexed the clean Actwire and upstream host classes with Kotlin stdlib against SDK 35 (min API 28).
- Shell syntax and missing-SDK exit checked; actual NDK shared-library link, AAPT/zipalignment/signing and physical-device launch have not been verified in the cloud environment (no full SDK/NDK/JDK). No APK is represented as built.

Device gates: install on ARM64 phone, confirm Vulkan initialization and translucent overlay clipping, ensure tap toggles/notification stop and screen lock stop actual microphone capture, verify OS microphone indicator and meter react only to successful reads, test denied/revoked permissions and foreground-service OS/OEM restrictions. Validate hot reload and native ABI symbols before claiming runtime parity.
