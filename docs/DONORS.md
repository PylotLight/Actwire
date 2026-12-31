# Source landscape and dependency decisions

Source review, 31 Dec 2026. Not runtime benchmarks. Blood compiler is pinned to stable v0.0.28; any donor needs a clean build and compatible license before copying.

| Project | What it provides | Decision |
|---|---|---|
| [Upstream ui.android](https://github.com/anomalyco/blood/tree/v0.0.28/pkg/ui/android) | Native ARM64 UI, Vulkan renderer, C23 NativeActivity and Java BloodView host, JNI connector | Prefer this for GPU-rendered Blood application/animation. Raw NativeActivity APK cannot by itself register managed AccessibilityService/FGS callbacks. |
| [bloody-metal](https://github.com/poise52/bloody-metal) | MIT Metal 4 bindings, adaptive frames, GPU/MachineLearning pipeline, tested macOS 26+ target with Blood 0.0.25 | Useful optional future GPU model/renderer experiment. Native system composition enough for a tiny overlay; no custom Metal engine required for M0. |
| [Sample](https://github.com/Werner1201/Sample) | Blood 0.0.26 NativeActivity/Vulkan Android framework, APK with no DEX for standard UI | Reference build and UI templates; not global service framework. Prefer upstream .28; no copying without checking license. |
| [bone-native](https://github.com/tuancookiez-hub/bone-native) | MIT native mobile view diffing in Blood; generates required Android Java bytecode, pure source but still managed classes at runtime | Clever and relevant to reducing host glue; emulator Android only per README, one real iPhone. No need to bring an entire native view runtime for one overlay. |
| [blood-android-lib](https://github.com/godynheil/blood-android-lib) | MIT, ARM64 NDK AAR packages with JNI, device-verified .25 projects; UI/audio explicitly deferred | Good lifecycle/ABI/AAR reference; not direct GPU/voice solution. |
| [blood-native](https://github.com/erkamyaman/blood-native) | MIT, .28, Expo/Fabric or experimental Plasma with native Java/Swift hosts | Good for conventional native views/cross-platform mobile, not a prerequisite for lightweight standalone service. |
| [Bloodlet](https://github.com/voltati/bloodlet) | Actual floating Android dictation button, overlay insertion and ASR; 770 MiB bundled Whisper/Parakeet APK; Kotlin service host | Strong UX/lifecycle reference, license unverified. Do not vendor. Use lighter BloodASR. |
| [BloodASR](https://github.com/SaddexRnx/BloodASR) | Apache-2.0, Android APK/ARM SIMD TinyASR | Primary ASR candidate, port core not keyboard UI. |
| [PokeClaw](https://github.com/agents-io/PokeClaw) | Apache-2.0 Android on-device agent harness and service; paid Java playbooks not in open repo | Structure/QA reference, not fork. |
| [Autofish](https://github.com/felinics/Autofish) | Apache-2.0 Android service and Rust CLI: observe-ref-act-verify, structured memory; separate planner | Relevant Android deterministic action surface/fixtures. Avoid requiring external host for normal use. |
| [blood-phone](https://github.com/lusor-ai/blood-phone) | MIT Blood .22 local host phone-control CLI/MCP via ADB / iOS helpers, generational ref semantics | Excellent QA/desktop optional tool and schema donor; not phone-resident engine. Don't require debugging or shell privilege for core. |
| [blood-computer-use](https://github.com/robzilla1738/blood-computer-use) | MIT Blood Mac window/accessibility, screenshots, CLI and MCP, Objective-C bridge | Best Mac action donor after overlay. Background event path partly undocumented; retain public AX and explicit foreground user path. |
| [Kestrel](https://github.com/Peter5235252/kestrel) | MIT Linux deterministic voice skills, model optional | Reference routing semantics; not an Android host. |

See MODELS.md for ML inference/training donor review and architecture. Use a pinned version/commit and notices if reused. Separate licenses for model weights. Keep optional dependencies out of first binary and platform code minimal.

### Reducing platform glue further

On Android an Activity/Service is a managed Android component, so JNI C bindings alone do not remove the need for class definitions in DEX. Actwire-owned managed entry points should use Kotlin, with direct NDK APIs or Blood's `pkg/jni` for narrow native calls. Render logic, PCM calculations, action reasoning and model code stay in Blood. Upstream BloodView currently contains Java and C23 code as part of the official host; do not rewrite that renderer for the sake of a language purity metric.

Bone Native provides a more literal pure-source path: its [tools/classes.blood](https://github.com/tuancookiez-hub/bone-native/blob/main/tools/classes.blood) writes DEX classes and [bone/java.blood](https://github.com/tuancookiez-hub/bone-native/blob/main/bone/java.blood) calls framework methods via JNI. A proof after native POC parity could generate a tiny Service subclass and exercise onCreate/onDestroy, notification, microphone and overlay callbacks on a physical ARM64 device. Generated DEX is still managed code and still subject to Android permission/lifecycle constraints. Do not migrate stable Kotlin host until the generated approach is reproducible and the failure paths are tested.

For microphone capture specifically, [AAudio](https://developer.android.com/ndk/guides/audio/aaudio/aaudio) is an official NDK C API available since Android API 26. In M1, prototype direct Blood FFI to AAudio for PCM capture and device/format negotiation, with a bounded ring buffer and worker-safe callbacks; compare with the current AudioRecord adapter on real hardware. Kotlin still owns permissions and foreground-service notification/lifecycle. This may eliminate repeated JNI PCM transfers and makes the future ASR processing path almost entirely Blood. Keep the AudioRecord path until latency, interruption, routing and permission tests show AAudio is an improvement.
