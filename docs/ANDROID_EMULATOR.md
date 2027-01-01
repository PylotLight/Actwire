# Run Actwire on Android 16 and 17 from this Mac

Run these commands in the Actwire checkout on the Apple Silicon host. Both virtual devices are installed. The `android` HemVM profile builds APKs in Linux. The Android Emulator runs directly on macOS with Hypervisor.Framework.

## Reuse the installed devices

```bash
cd /Users/lochy/repos/Personal/Actwire
bash tools/android-emulator.sh smoke
ACTWIRE_EMULATOR_API=37 bash tools/android-emulator.sh smoke
```

Run one command at a time. Both use port 5580 and default to `apps/android/build/Actwire-dev.apk`. To check another ARM64 build, append its path after `smoke`. For a visible, interactive session, close the smoke test first and launch the emulator separately.

```bash
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
"$ANDROID_HOME/emulator/emulator" -list-avds
"$ANDROID_HOME/emulator/emulator" -avd Actwire_API_37_ARM64 -port 5580 -no-snapshot -read-only
```

After boot, use a second terminal in the checkout. The explicit serial keeps these commands on the emulator. Close the emulator window to discard changes.

```bash
adb -s emulator-5580 install -r apps/android/build/Actwire-dev.apk
adb -s emulator-5580 shell am start -W -n com.pylotlight.actwire/.MainActivity
```

| Android | Virtual device under `~/.android/avd/` | Google APIs ARM64 image | Smoke output |
| --- | --- | --- | --- |
| 16, minimum | `Actwire_API_36_ARM64` | `android-36` | `target/android-smoke/api-36/` |
| 17 | `Actwire_API_37_ARM64` | `android-37.0` | `target/android-smoke/api-37/` |

The API 35 device can remain installed for earlier builds. Current builds require at least API 36.

## Build a fresh APK

Use Bash for the toolchain functions. This command uses the pinned compilers already available on this Mac and a local development key.

```bash
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
bash -c 'set -e; source apps/android/toolchain.sh; android_toolchain check; ACTWIRE_VERSION_NAME=0.0.19 ./apps/android/build.sh'
```

For a new machine see the [build prerequisites](../apps/android/README.md#build-on-macos-or-linux). A development signature cannot update a release-signed installation.

## Recreate a missing device

Setup needs Google SDK repository access, existing SDK licenses or interactive license review, and write access to the SDK and the current user's Android configuration. Use Terminal on the Mac if a restricted session cannot see the AVDs or start ADB.

```bash
bash tools/android-emulator.sh setup
ACTWIRE_EMULATOR_API=37 bash tools/android-emulator.sh setup
```

Setup reuses an existing AVD by name. Use `37` in commands. The script maps that to Google's `37.0` package and checks that the running guest reports API 37. The SDK root defaults to the Homebrew path above and can be overridden with `ANDROID_HOME`.

## Replay speech without recording

Build the local development APK first so the Kotlin classes and APK match. Use the public [BloodASR fixture](ASR.md) from the pinned donor checkout. The runner checks its SHA-256 before starting the emulator. The following example stores the fixture under the ignored build directory.

```bash
curl -fL https://raw.githubusercontent.com/SaddexRnx/BloodASR/0ff88a0c09c547f6d0f14ae1c81e01301e784fdc/bench/atoms.wav -o apps/android/build/atoms.wav
ACTWIRE_SMOKE_ATOMS=apps/android/build/atoms.wav bash tools/android-emulator.sh smoke
ACTWIRE_EMULATOR_API=37 ACTWIRE_SMOKE_ATOMS=apps/android/build/atoms.wav bash tools/android-emulator.sh smoke
```

This optional test runs a separate process with the development APK's classes, model and native libraries. It checks one unique and one ambiguous spoken match, then replays the public recording twice on a single decoder handle. Check `speech.log` for the selected engine and the endpoint checks. The test has no access to the app's private data and does not drive the microphone or perform accessibility actions.

## Check the result

The [runner](../tools/android-emulator.sh) builds the goal probe, boots a temporary headless Pixel 6 session with software graphics, verifies the name, ABI and API, installs the APK and launches onboarding. It checks the UI package and process, then runs five independent classifier probes. It stops its own emulator on exit. A busy port or serial is a reason to close the existing session first.

Look for `Android smoke passed` and check the corresponding output directory. Each run reuses that directory.

- `window.png` and `window.xml` show the captured screen and UI hierarchy.
- `goals.tsv` records the expected results in order, `controls`, `down`, `back`, `pause`, `abstain`.
- `emulator.log` contains boot and rendering diagnostics. If boot fails, check `"$ANDROID_HOME/emulator/emulator" -accel-check`.

The headless run uses no audio and grants no permissions. Verify microphone capture, accessibility clicks, overlay behavior, lock handling and latency separately on a phone. See the [validation ledger](VALIDATION.md).
