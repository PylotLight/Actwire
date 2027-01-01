# Android architecture decision and performance roadmap

**Decision:** retain the official Blood Android host, not migrate to Expo, Plasma or Bone Native.  
**Audit:** 1 January 2027; Actwire v0.0.19 source at [229a79b](https://github.com/PylotLight/Actwire/tree/229a79b5f4ee42e9def2281a80fb2b001185b838). Android uses Blood 0.0.29.  
**Status:** source audit and implementation plan. No new runtime benchmarks or physical-device qualification were performed for this document.

## 1. Why this architecture

Actwire is a continuously available, explicitly activated **system-wide control layer**, not primarily a conventional foreground mobile app. The performance-sensitive paths are microphone capture, streaming VAD/ASR, semantic control discovery and dispatch, optional OCR, and the tiny animated overlay. Choose native APIs that make those paths reliable and cheap; do not optimize language percentages at the expense of latency, battery or correctness.

| Option | Architecture and evidence | Decision |
| --- | --- | --- |
| [Upstream Blood ui.android 0.0.29](https://github.com/anomalyco/blood/blob/v0.0.29/pkg/ui/android/README.md) | Blood Surface/Scene with C23 host, Vulkan 1.1; embeddable translucent BloodView, renderer-owned event thread, frame pacing, idle sleep, native text and accessibility projection. Also supports a no-Java NativeActivity APK for ordinary isolated activity UI. | **Keep.** Already integrated with overlay lifecycle and shared desktop core; no new runtime needed. No-Java Activity alone is not a global accessibility service. |
| [Blood Native Expo](https://github.com/erkamyaman/blood-native) | Compiled Blood logic with Fabric/React Native and Expo modules for native views; Expo Go uses JavaScript. Project reports 7.2 ms vs 93.7 ms on a 50,000-name search (simulator, 5-run median on M4, versus RN memo), the source of its ~13× headline; not an Android device or Actwire benchmark. Some hand-tuned RN workloads are faster than its Blood implementation. Reported Android Pint release has a 384 KB app logic library inside a roughly 30 MB app. | Do not adopt for Actwire. Adds runtime and dependencies without demonstrated benefit for accessibility/audio/overlay. |
| [Blood Native Plasma](https://github.com/erkamyaman/blood-native/blob/main/docs/STANDALONE-COVERAGE.md) | Experimental standalone alternative: Blood layout, Java/Swift native-view hosts, no React Native/Expo/JS/Yoga. Emulator tour and many layouts tested; physical-device Plasma validation pending at audit. Own-app screen reader support is not access to other apps. | Useful reference for settings and platform bindings; not a replacement for Service/WindowManager/AccessibilityService. Avoid a second UI system until measured benefit. |
| [Bone Native](https://github.com/tuancookiez-hub/bone-native) | Blood UI with native platform bindings and generated Android bytecode, minimal app packaging. Published same-screen demo: 0.39 MB APK, 30 MB memory, median 0.56 s cold start in an x86 emulator translating ARM64; native Kotlin 0.03 MB and 25 MB. Different workload, older version, not phone measurements. | Interesting source donor if generating system adapter bytecode eventually becomes maintainable. No proven drop-in parity for Actwire global services, notification, lock, permission, media or ASR lifecycle. |
| [blood-android-lib](https://github.com/godynheil/blood-android-lib) | Device-verified JNI arithmetic/parser/checksum samples and experimental Android SDK wrappers, including direct-buffer and native-handle patterns. Older Blood pin and incomplete APIs. | Reference for robust ABI ownership and direct buffers; not a platform framework dependency. |

Blood Native and Bone Native documented Blood 0.0.28 at review. No performance ratio from their UI demos establishes a speed advantage for Actwire. Prefer official Blood packages and selective donor code behind our own interfaces.

## 2. Current source inventory

| Area | Current implementation | Desired boundary |
| --- | --- | --- |
| APK/build | [build.sh](../apps/android/build.sh), pinned [toolchain](../apps/android/toolchain.env): ARM64 release native Blood shared libraries, Android SDK 35, Kotlin 2.2.21, minimal javac/D8/aapt2 packaging, Vulkan renderer, no React/Expo runtime. | Retain deterministic signed Komi APK and HemVM build. Consider R8/stripping only if measurement proves benefit and JNI registration/16 KB alignment still pass. |
| UI | [main.blood](../apps/android/src/main.blood) draws the status ruby in official Vulkan; [StatusChip](../apps/android/kotlin/com/pylotlight/actwire/StatusChip.kt) wraps BloodView, handles native touch/accessibility and status updates. Home/settings/onboarding and adjacent HUD/edge surfaces still have Kotlin native views. | Blood-driven visual state, shared tokens, optional matching Blood-rendered screens. Retain native platform touch, accessibility and window management. |
| Speech | [CaptureService](../apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt) (~1,680 lines at audit) handles audio capture, buffering, VAD orchestration, action scheduling, overlay and lifecycle. [listener_jni.c](../apps/android/host/listener_jni.c) binds the native Blood core/ASR. [LocalAsr](../apps/android/kotlin/com/pylotlight/actwire/LocalAsr.kt) stages checksum-verified ~30.4 MB English model and assembles JSON transcript suffixes; prepared model file is cached. | Portable speech reducer, frame queue, endpoint, transcript and sequence state in Blood. Android still owns microphone access/routing, lifecycle and typed ABI. |
| Commands | [listener_native.blood](../apps/android/src/listener_native.blood), [decision.blood](../pkg/core/decision.blood), [workflow.blood](../pkg/core/workflow.blood), [goals.blood](../pkg/core/goals.blood) implement listener state, exact/ranked matching, typed plans and goal hints. Kotlin [SpokenMatch](../apps/android/kotlin/com/pylotlight/actwire/SpokenMatch.kt) and workflow policy also contain portable logic. | One shared Blood matcher/planner/pure policy contract used by Mac and Android, uniform Unicode/phonetic handling and abstention. |
| Accessibility | [ActwireAccessibilityService](../apps/android/kotlin/com/pylotlight/actwire/ActwireAccessibilityService.kt) (~830 lines): real Android service, bounded native window/node queries, Telegram discovery, verification and dispatch. | Android supplies sanitized typed snapshots and freshness/permission checks; Blood ranks normalized candidates, not raw Android objects. |
| OCR | [VisualOcr](../apps/android/kotlin/com/pylotlight/actwire/VisualOcr.kt) uses API34+ active-window screenshot; worker scales/inverts as needed and instantiates Tesseract4Android for each scan. [Visual fallback](VISUAL_FALLBACK.md) documents licensing and limitations. | Optional local OCR engine abstraction, Blood candidate geometry and interpretation; benchmark native OCR donors only after license and ARM64 validation. |
| Platform | [AndroidManifest](../apps/android/AndroidManifest.xml) declares Activity, microphone foreground service, AccessibilityService, Quick Settings TileService, Android permission gates. | Keep minimal Kotlin/Android framework entry points and C/JNI where necessary. NativeActivity, AAudio or generated bytecode cannot replace OS consent/lifecycle contracts. |

Design rule: move **portable work** into Blood; leave OS-owned service APIs, permission/lifecycle, focus, media routing, WindowManager and AccessibilityNodeInfo operations at the native boundary. No new JS runtime and no raw privileged-input shortcut. The app has no runtime INTERNET permission. Keep protected and secure screens excluded and consequential/visual-only actions reviewable; never weaken freshness, lock or cancellation checks for speed.

## 3. Intended shape

```mermaid
flowchart LR
    MIC[Android microphone / optional AAudio adapter] --> RING[Bounded Blood PCM ring]
    RING --> ASR[BloodASR baseline or dotprod]
    ASR --> VAD[Blood VAD/endpoints/transcript]
    VAD -->|final only| CORE[Shared Blood command engine]
    AX[Android native accessibility adapter] -->|typed eligible snapshot| CORE
    OCR[Opt-in local OCR adapter] -->|bounded visual candidates| CORE
    CORE -->|typed action + generation| GATE[Native freshness and execution gate]
    GATE --> AND[Android OS APIs]
    AND -->|receipt / fresh state| CORE
    CORE --> HUD[Blood UI and event-based HUD]
    CORE -.-> MAC[Same portable core on macOS]
```

The diagram is the **target**, not a claim that all boxes are already pure Blood. Integrate incrementally and preserve the existing stable APK identity and user behavior.

## 4. Ordered implementation

### P0. Instrument before changing behavior; enable ARM dot-product ASR

**Evidence:** [tools/build-asr.sh](../tools/build-asr.sh) selects ARMv8 baseline for Android (`arm=false`, `-march=armv8-a`), while the Mac build enables ARM dot product. The [pinned BloodASR Android build script](https://github.com/SaddexRnx/BloodASR/blob/0ff88a0c09c547f6d0f14ae1c81e01301e784fdc/tools/build-android.sh) builds baseline and ARM dot-product variants, validates emitted SDOT instructions, and chooses the compatible engine at runtime.

- Build baseline and `armv8-a+dotprod` release variants with unique filenames/SONAMEs and equivalent exported ABI. Keep target, compiler version, architecture flags, donor/patch hashes in the build cache key; share the validated model asset without duplicating it. Confirm prepared-weight cache compatibility between variants or version it explicitly.
- Select via platform CPU capability at runtime (NDK [CPU features](https://developer.android.com/ndk/guides/cpu-features), e.g. auxv/HWCAP on ARM64); never load/invoke unsupported code. Keep baseline fallback. Verify SDOT in the fast lib and no unsupported instruction in the baseline; do not globally require dot-product. Confirm native library and APK 16 KB alignment, stable package/version/signer, and match baseline accuracy.
- Add monotonic stage timers before/after native ASR model initialization, VAD endpoint, final transcript, matching, fresh snapshot, dispatch request/verified receipt, rearm. Log numerical timings/counters only by default; no audio, recognized words, private labels, screenshot data or message content added to reports.
- Run identical 16 kHz PCM fixtures (silence, noise, short commands, repeated commands) through both variants, and measure actual handset speech/thermal behavior. CPU gain is a hypothesis until verified; Linux/x86 measurements from BloodASR do not transfer directly to ARM phones.

### P1. Reduce speech data movement and decision dead time

**Evidence:** CaptureService reads 512-sample PCM blocks (32 ms at 16 kHz). Nonblocking reads can sleep 12 ms when empty; a bounded 64-frame queue is roughly 2.05 s of audio. Producer allocates `chunk.copyOf()` each full frame; VAD pre-roll copies frames; JNI can copy primitive arrays. Inference batches up to 4096 samples (~256 ms); final dispatch pauses capture acceptance, drains the queue and requires quiet on rearm. This accounts for recorded discarded-audio counters during decisions, but actual time by stage remains unmeasured.

- Start with reusable bounded buffers/direct native views, no per-frame allocation; compare an ownership-checked single-producer/single-consumer Blood ring and coarse JNI transfers against the current path. Preserve overflow detection, zeroing/discard, session/epoch invalidation and explicit Stop. Do not store raw mic data or let stale audio trigger a later screen action.
- Benchmark [AAudio](https://developer.android.com/ndk/guides/audio/aaudio/aaudio) via a narrow Blood FFI adapter versus current AudioRecord (API level 28+). Prefer shared low-latency input; verify actual callback burst, device sample rate, resampling, voice-recognition processing, Bluetooth/route change, mic permission and silenced-stream handling. Retain AudioRecord fallback; callback performs bounded enqueue only, never inference, allocation or UI work.
- Port the endpoint/rearm and transcript suffix assembly to Blood with parity tests; replace high-frequency JSON conversion with a bounded typed ABI only after transcript correctness is established. Keep the explicitly requested mic session; consider warming model state only when consented/armed, with measured memory cost and safe release on stop/lock/pressure.
- Decouple final speech and action scheduling without allowing speculative, uncommitted recognition to dispatch: preserve ordered committed utterances, bounded queue, UI freshness per step and clear busy/rearm feedback. Screen/foreground shifts abort stale steps; no retry after unknown/accepted click result. Test interruption, compound command and long-handler scenarios. Do not blindly replay dropped frames or increase latency via an unbounded queue.

### P2. Shared decision engine and normalized observations

- Extract pure policies (normalized labels, phonetic score, duplicate/ambiguity handling, rank/margin, number grammar, queue scheduling and workflow state) into `pkg/core` or future `pkg/decision`/ `pkg/speech`. Use existing [Blood ABI](../apps/android/src/listener_native.blood) and keep behavior consistent with [command fixtures](COMMANDS.md) and [model roadmap](MODELS.md).
- Native adapter emits immutable bounded window/candidate records with generation, role, enabled/visible flags, safe label, opaque stable handle and bounds. Do not send raw private text, password/editable values or screen screenshots into the general matcher. Retain only state needed for a single action. Native scans and revalidation remain authoritative, especially Telegram custom views.
- Profile Android Binder/node traversal vs pure ranking separately. Cache only safe app-launch metadata with package-change invalidation; maintain fresh target checks, and avoid continuous tree walking. Build a synthetic overlapping/duplicate/changed-window fixture suite and match on Mac. Keep ordinary strong matches direct, ambiguity abstaining, and explicit review for consequential actions.
- Keep large LLM or visual reasoning outside the ordinary hot path. Goal hints and typed plans already exist; any learned ranker must improve measured coverage at equal false-action rate.

### P3. Visual fallback and UI efficiency

- OCR is opt-in, only after no semantic match or explicit scan. Current Tesseract initialization and model integrity check are repeated in each recognition; separate model/engine warmup from inference and measure worker-local reuse. Bound lifetime, clear image/text/iterator state after each request and release on service shutdown, memory pressure or idle expiry. Do not retain snapshots; preserve secure screenshot errors, stale generation checks and separate required visual review. Test region cropping/downsampling/inversion on synthetic screenshots, Telegram title rows and dark mode; do not reduce accuracy or bypass recheck. Keep Tesseract until a permissively licensed pure Blood OCR backend with real ARM64 results beats it on quality/latency/RAM.
- Ruby already uses translucent BloodView, disabled animation boosting, low frame-rate, and animation invalidation only while active; do not replace a working Vulkan renderer on aesthetic grounds. Measure baseline idle wakeups, GPU texture/atlas allocations, compositor cost, CPU and frame stats during listening and drag (upstream text atlases can be sizeable; allocated memory is not yet measured here). Coalesce level/transcript updates, avoid unnecessary redraws or UI event copies, release unnecessary preview/surface contexts. Respect Reduce Motion. If profiling proves a static native/low-power idle icon cheaper, test a tiny idle surface versus persistent Vulkan; do not remove the Blood animated experience.
- Standardize the home/settings/onboarding with shared Blood tokens/reducers and accessible components once behavior is stable. Port screens incrementally; native Views may be cheaper for a static control than another GPU context. Keep no competing render frameworks.

## 5. Build and release comparison

| Measurement (recorded 1 January 2027) | Time | Scope |
| --- | ---: | --- |
| [v0.0.16 GitHub Actions #10](https://github.com/PylotLight/Actwire/actions/runs/53067106230) | 2m 57s | Full manual CI including preflight, build, separate signing and publish. |
| Same CI build job | 1m 46s | Toolchain setup/download, aligned unsigned APK build and artifact upload. |
| Same CI aligned APK step | ~66s | Actual APK build step. |
| Same CI sign / publish jobs | 18s / 25s | Separate jobs, setup and artifacts. |
| [v0.0.17 native ARM64 HemVM release](https://github.com/PylotLight/Actwire/releases/tag/v0.0.17) | 26s warm / 55s cold | Publisher-reported build + offline signing + verify. Not necessarily VM/image provisioning or upload. |

Not apples-to-apples: CI includes clean runner setup, artifact transfers and publication. HemVM uses native ARM64 and persistent caches. The v0.0.19 source has the local/HemVM script, but we have not measured the latest revision on a fixed machine. Follow [release instructions](ANDROID_RELEASE.md); repeat on the same commit, pinned toolchain, version, signing method and machine. Record first-time bootstrap separately from cold cache and warm cache; time each stage, compare 5+ warm runs and record exact certificate/alignment verification (never log secrets). Use build-only commands, never publish a new release just to benchmark.

```bash
# From an Actwire checkout, with the local canonical release identity configured.
# Use your chosen development version; these commands build/sign/verify, not publish.
time bash tools/build-android-release.sh hemvm 0.0.19
time bash tools/build-android-release.sh local 0.0.19
```

Prefer a HemVM binary supporting Android script builds and `--cache-dir` for the warm path; verify with `hemvm android build --help`, or point `HEMVM` at an updated local binary. Keep signed release output outside source, never commit keys or passwords. Do not reinstall to measure build speed.

## 6. Measurement and acceptance gates

Establish the v0.0.19 baseline with an ARM64 physical Android device before calling the implementation fastest. Emulator and host suites supplement, not replace, hardware tests.

| Metric | Target/acceptance |
| --- | --- |
| End-of-speech → requested ordinary action | <=750 ms p95 on warm common commands; report p50/p95 and endpoint/ASR/scan/rank/action components. Timing starts from last spoken audio frame, not from final transcript. |
| Ranker | <=50 ms p95 on bounded candidates, plus separate semantic snapshot/dispatch times. |
| Mic startup / readiness | Report cold/warm time from ruby tap through real mic/ASR readiness. No false listening state. |
| Repeated commands | No dropped legitimate commands on supported scripted test sequences; log actual overflow, rearm/discard and cancel reasons; no stale or duplicated actions. |
| Idle/lock | No periodic frames, no mic capture, no screen polling. Ruby returns idle after unlock; stop/lock discard uncommitted or pending actions and restore media appropriately. |
| Memory, battery, frame timing | Compare process PSS/native/graphics allocations, thermal/power and frame stats across cold, idle, listening, OCR, drag and lock; report duration, device, OS, battery/display state. No unexplained regressions; no blanket GPU claims. |
| Recognition quality | Same/better held-out transcript and intent accuracy; no increase in unintended ordinary actions. Test noise, near-sounds, accents, duplicate labels, ambiguous/unsupported inputs and empty speech. |
| Correctness | Real receipt test page counts actual button activations; app-side outcome verified separately from Android acceptance. Preserve secure surfaces, consequential review, cancellation and fresh target checks. |
| Build/release | Host regression suites and native ARM64 build pass; signed APK has existing cert and validates ABI/version/alignment; install/update test only on intended test device. No automatic publication. |

Collect several dozen representative commands per condition, with synthetic/account-free fixtures and explicitly user-triggered real-device runs; record results in [VALIDATION.md](VALIDATION.md) with source commit, backend, SoC, OS and power conditions. Use Android Perfetto/system trace, app-local redacted timings, `adb shell dumpsys meminfo com.pylotlight.actwire` and `adb shell dumpsys gfxinfo com.pylotlight.actwire` on the test phone where appropriate. Avoid trace content capture. Measure cold startup/first OCR separately from steady state.

**Next change:** P0 instrumentation and dual-variant BloodASR. Only after a concrete measured baseline should we take on P1's larger Blood capture refactor. No framework rewrite, no premature release.
