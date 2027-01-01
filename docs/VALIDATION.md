# M0 validation ledger

31 December 2026, Linux x86_64 cloud build environment. Official Blood 0.0.28 compiler installed; workspace package lock resolved and pinned. No Xcode or physical Android device connected. This is not an APK or Mac-release qualification.

| Check | Result |
|---|---|
| `blood check` (entire workspace) | Passed |
| `blood test pkg/core --engine vm` | 5/5 passed |
| `blood test apps/macos --engine vm` | 1/1 passed |
| `blood test apps/android --engine vm` | 2/2 passed |
| Separate `experiments/hematite` VM tests | 2/2 passed |
| Mac target LLVM IR (macos-arm64) | Emitted successfully, 75 shards; no Apple SDK link |
| Android target LLVM IR (android-arm64) | Emitted successfully, 73 shards; expected JNI/C-ABI symbols present; no NDK link |
| Shell build script syntax and manifest XML / Info.plist parse | Passed |
| Android upstream BloodView Java host (SDK 35, ECJ with temporary R stub and JRE lambda classpath shim) | Passed, source-only |
| Actwire-owned Kotlin platform host (Kotlin 2.2.21, JVM target 1.8, SDK 35) | Passed clean classpath compilation; three Android deprecation warnings |
| Kotlin + upstream Java + stdlib D8 8.10.21 (min API 28) | DEX compilation passed; ten static JNI method descriptors match registration |
| Android JNI bridge C syntax against OpenJDK JNI headers, strict warnings | Passed, no NDK link |
| Android missing-SDK exit | Correctly exits nonzero |

Native `blood test` on host initially refused because Clang is not installed; VM is a real execution test, not native machine code. Apple app linking/signing and permission/shortcut/window behaviour still need the actual Mac. Android native linking, full APK packaging/signing, install, capture/overlay lifecycle and GPU operation still need the Android SDK/NDK and a physical ARM64 device. Before claiming the POC is usable, run the platform-specific manual tests in the relevant app README.

No cloud credentials, private inputs, model weights, binaries, build caches or signing keys are shipped. No CI workflow is added.

## M1 streaming speech update (31 December 2026)

The original Mac preview HUD was confirmed running by Lochy before this change. The new mic/transcript path has not yet been tried on his Mac. No device-connected Android test was available. The shared engine was built and tested as real native code (not the Blood VM).

| Check | Result |
|---|---|
| Pinned BloodASR source + English model digest | Verified source checkout and exact 30,389,548-byte SHA-256-pinned weights |
| Linux ASR engine build entry (Blood 0.0.28, Clang 19) | Passed, native cdylib with generated C ABI |
| `tools/test-asr.py` against pinned 6.42-second English speech fixture | Passed two independent open/live/final/close cycles; 11 nonempty live partial responses each, exact final transcript; 0.44s model preparation on cloud |
| macOS app Blood check / lint / VM tests | Passed; lint zero findings, 2/2 VM tests |
| Mac app ARM64 release IR | Passed, 75 shards; Apple SDK/native host linking not tested |
| Android app Blood check / VM / ARM64 release IR | Passed, 2/2 tests and 73 shards |
| Android JNI / Kotlin / D8 | Strict C syntax against generated ASR header and JNI; Kotlin 2.2.21 compiled against SDK35, D8 8.10.21 generated dex; 17 exact static JNI descriptors |
| Android transcript reducer | JVM tests passed for interim replacement, committed revisions, final result and invalid offset |
| App build scripts / Info.plist | Shell syntax and plist parsed; Android missing-SDK diagnostic verified |
| ASR native Mac/Android linking | Pending Apple SDK/NDK; no full platform library or package produced in cloud |

The recognition library processes PCM16 in RAM, and UI previews are not an action trigger. The Linux test confirms genuine inference and finalization, not physical-device performance. Follow each platform README to rebuild, exercise explicit microphone consent and test actual partials/final text, normal stop, cancellation, no-network capture, and permission denial before M2 device actions. No CI workflow added.


## M2 voice-to-command update (31 December 2026)

| Check | Result |
|---|---|
| Core Blood tests (VM and Clang 19 native) | 11/11 on each engine, including exact/ambiguous/missing, unsupported, malformed, invalid UTF-8 and short output cases |
| Native C ABI command pipeline (`tools/test-command-pipeline.sh`) | Passed: real synthetic speech → seven partial updates → `Click next.` final → `ready` for unique candidate, `ambiguous` for duplicate, `no_match` for missing |
| Misrecognized synthetic command | `Click refresh` decoded as `Click rethrash`; no matching candidate returned, no action |
| Whole workspace check / Android and Mac VM tests | Passed, 2/2 Android and 5/5 Mac |
| Mac ARM64 app IR and lint | Passed, 73 LLVM shards; zero Mac lint findings; pinned UI menu event ABI checked |
| Android native ARM64 app IR | Passed, 72 shards; 18 JNI method descriptors match |
| Android platform host | All seven Kotlin files compiled SDK35; C passed against JNI + actual ASR header; AAPT2 linked manifest/resources and generated R.java; D8 8.10.21 emitted dex |
| Physical devices / full packages | Pending; no NDK link or Apple SDK link, actual AX action acceptance, permission and UI runtime unverified |

These are actual native Linux inference/selection results, not OS accessibility execution tests. The M2 UI requires explicit separate confirmation and fresh target identity. The platform must report request acceptance separately from observing the outcome. See [M2 commands](COMMANDS.md) for exact test steps.

## Accessibility setup UX follow-up (31 December 2026)

- Mac first-run cue and a contextual setup offer are non-modal and require explicit user action before invoking the standard Apple Accessibility prompt. Trust checks are bounded to the visible setup flow (up to 90 seconds, 500 ms interval), then stop; menu-open status is refreshed. The app cannot tell a denial apart from an unfinished grant, so it says not enabled rather than falsely reporting rejection. Settings opening is best effort.
- Android setup reads the exact enabled service and live connection status, refreshes while the setup Activity is visible and after returning from Settings, and offers a user-clicked setup button after a final command without a grant. Four permission-state assertions passed, SDK35 Kotlin compilation, AAPT2 manifest/resources link and D8 output passed.
- Workspace check, core VM tests (11/11), Android VM tests (2/2), Mac VM tests (7/7), Mac lint (zero findings), Mac ARM64 release LLVM IR (74 shards), and Mac and Android shell script syntax passed. Mac build supports an optional existing signing identity; the native signing behavior and privacy retention require Apple Silicon verification. No TCC modifications, permission automation, new broad Android permission, or queued command replay.


## Mac action test fixture and direct launch follow-up (31 December 2026)

- Mac menu shows the installed app's version and source commit to help identify old resident agents. The build packages an independent native AppKit command fixture with real Next/Previous/Show status controls and visible counter postconditions. It has no network, mic or special permissions.
- Added a finite app-open parser (Calculator, TextEdit, Finder, Notes, Preview, Command Test); no arbitrary executable, URL or launch path. After final transcript + explicit visible confirmation, Mac checks the installed app and calls public NSWorkspace; no Accessibility grant required. Android click matcher unchanged.
- Blood core check and 12/12 VM tests, Mac check, 7/7 VM tests, zero lint findings and ARM64 release IR (74 shards) passed. Shell/plist syntax checked. Apple SDK linking, opening the test app, receiving AXPress and observing the counter are real-device gates; not demonstrated in Linux.


## Android Auto research and parked probe (31 December 2026)

Source review and implementation/test plan are in [ANDROID_AUTO_RESEARCH.md](ANDROID_AUTO_RESEARCH.md). No physical vehicle/phone or DHU session was run. `tools/test-car-probe.sh` passed a synthetic read-only ADB fixture (package/version and assistant fields, Actwire-only opt-in log filtering, basic redaction, invalid label and offline device rejection). Real parked observations and standard test distribution remain gates. No bypass, vehicle-control command, capture upload or device setting change was performed.


## Android manual release workflow (31 December 2026)

Manual-dispatch only; credential-free build, protected signing runner and separate publication. GitHub Actions secret setup/dispatch and a real linked APK are still pending. Exact Google SDK Build Tools 36.0.0 Linux has D8 8.10.9-dev, below the Kotlin 2.2-compatible 8.10.21 requirement. Pinned 36.1.0 instead, which supplies D8 9.0.3-dev in the tested package. That D8 successfully dexed the previously compiled full Kotlin/upstream Java host classes (2.3 MB). `actionlint` 1.7.7, Bash syntax and version-code checks passed. Real Build Tools 36.1.0 signed a deliberately **non-runnable** fixture APK; AAPT metadata, ARM64 ABI, zipalign, apksigner pinned-certificate verification, digest creation and wrong-certificate rejection passed. Mock release history checks accepted a fresh/increasing version and rejected existing tags/releases or changed certificate identity. No real release dispatch, signing secret configuration, complete NDK link or phone installation performed. See [ANDROID_RELEASE.md](ANDROID_RELEASE.md).

## Android native ASR and timing checks (1 January 2027)

Development changes based on `e2e00d6`, using the v0.0.19 package identity for build verification only. Local Apple Silicon host, Blood 0.0.30, NDK 28.2.13676358, SDK 35, Build Tools 36.1.0, JDK 17 and Kotlin 2.2.21. See the [comparison procedure and timing definitions](ANDROID_NATIVE_PERFORMANCE.md#running-the-comparison).

- Blood VM passed 25 core, 3 Android and 10 Mac tests. All 22 Android JVM test programs passed with a real org.json 20250517 test dependency. The C variant selector passed supported, unsupported, fallback and unavailable cases.
- Android cold compilation and warm cache inspection produced matching headers and 16 dynamic function exports in both ARM64 libraries, distinct SONAMEs, zero SDOT/UDOT in baseline and 96 SDOT in the fast engine. The model digest matched and each APK contained one model.
- Blood's generated Android header matched all 15 `actwire_*` exports and their C declarations under NDK Clang for API 28 ARM64. The emitted library matched the development APK byte for byte. All 27 Kotlin native method names and JVM descriptors matched the JNI registration table.
- Verified separate baseline and automatic development APKs. A local verification copy of the dual-engine APK passed canonical signer, package `com.pylotlight.actwire`, version `0.0.19` (19), ARM64-only, ELF segment and ZIP 16 KB alignment checks. No release was published or installed.
- Apple Silicon host builds passed paired VAD and recognition checks. Both engines ignored silence and seeded noise, matched every committed transcript and ended at the same frames across two repetitions each of “Click next”, “Open calculator” and the two-sentence pinned atoms fixture. The short fixtures came from macOS `say` because local FFmpeg lacked Flite. Each engine used its own prepared weights.
- ADB initially listed no device. Physical CPU selection, microphone and lock lifecycle, real app receipts, held-out accuracy, p50/p95 latency, thermal and power comparisons remain open. The host tests do not establish Android speed or accuracy.

## Android emulator smoke test (1 January 2027)

The dedicated `Actwire_API_35_ARM64` Pixel 6 virtual device ran Google APIs API 35 ARM64 revision 9 on emulator 37.3.10 with Hypervisor.Framework and software graphics. Setup required SDK repository access and access to the local Android configuration directory. The existing SDK license was sufficient.

`bash tools/android-emulator.sh smoke apps/android/build/Actwire-dev.apk` passed. The development APK installed and opened onboarding step 1. BloodUI initialized Vulkan on llvmpipe. All five standalone Blood classifier probes returned the expected labels in order (`controls`, `down`, `back`, `pause`, `abstain`). The runner stopped the read-only emulator session and retained artifacts in `target/android-smoke/`.

The screenshot shows a black rectangle behind the ruby preview and partially clipped system status icons. The cause is unconfirmed. The smoke run left permissions unchanged and did not exercise microphone capture, speech inference or accessibility dispatch.

## Android 16 minimum and Blood migration (1 January 2027)

The development build uses SDK 36 for the minimum, target and compilation platform. Both the automatic (`Actwire-dev.apk`) and baseline-only (`Actwire-dev-baseline.apk`) debug APKs report package `com.pylotlight.actwire`, version `0.0.19` (19), ARM64, minimum/target 36, and identical `classes.dex`. The local signing key is distinct from the release key. No release was published. The build verifies APK metadata, ASR exports, ARM dot product, ELF load segment alignment and 16 KB ZIP alignment.

- `blood check` passed. The VM suites passed 32 core, 3 Android and 10 macOS tests, including the speech ring, delayed reads, endpoint/reset, dropped and overlong speech, interim text, single-pass phonetic equivalence, ranking ties and malformed snapshots.
- [Host tests](../tools/test-android-host.sh) passed the C selector and all 22 Kotlin test programs, including actual JNI calls (stack-buffer region fast paths for typical snapshots and 512-sample PCM frames) to a host build of the shared Blood spoken matcher. A separate seeded comparison with the previous Kotlin implementation matched all 13,500 label scores and 1,500 complete shortlists and direct selections, including non-ASCII text.
- On Apple Silicon, the baseline and dot-product engines each reproduced the reference JSON/endpoint path's final transcripts and frame positions with the Android streaming ABI. Silence, seeded noise, repeated synthetic commands and the pinned two-sentence recording all passed.
- The [emulator runner](ANDROID_EMULATOR.md) installed and launched the debug APK on Android 16 (`Actwire_API_36_ARM64`) and Android 17 (`Actwire_API_37_ARM64`) Google APIs ARM64 Pixel 6 AVDs. Both reached onboarding, returned all five expected goal labels (`controls`, `down`, `back`, `pause`, `abstain`), and passed the packaged `ACTWIRE_SMOKE_ATOMS` JNI replay (unique and ambiguous Blood spoken ranking, plus two full passes of the pinned `atoms.wav` fixture with two endpoints each and `dotprod=true`; outputs in `target/android-smoke/api-36/` and `target/android-smoke/api-37/`). The Android 17 software-rendered screenshot still shows a black rectangle behind the ruby preview.
- Live microphone input, routing, physical accessibility actions, screen lock, GPU transparency and handset latency/power still need phone validation.
