<div align="center">

<img src="docs/assets/actwire-mark.svg" width="96" alt="Actwire ruby drop and signal mark">

# Actwire

**Your voice. Your device. Your actions.**

A lightweight, local-first voice control layer for Android and macOS. Open apps, navigate visible controls, dictate into text fields, and manage playback with a short spoken command. No cloud account, no remote desktop, and no always-on microphone.

[![Status](https://img.shields.io/badge/status-active%20development-C93A60?style=flat-square)](#project-status)
[![Android](https://img.shields.io/badge/Android-16%2B%20%C2%B7%20ARM64-3DDC84?style=flat-square&logo=android&logoColor=black)](#android)
[![macOS](https://img.shields.io/badge/macOS-15%2B%20%C2%B7%20Apple%20silicon-111?style=flat-square&logo=apple)](#macos)
[![Blood](https://img.shields.io/badge/native-Blood%200.0.30-A12B50?style=flat-square)](https://github.com/anomalyco/blood)
[![License](https://img.shields.io/github/license/PylotLight/Actwire?style=flat-square)](LICENSE)

[![Android APK](https://img.shields.io/badge/Download-Android%20latest-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://github.com/PylotLight/Actwire/releases/latest/download/Actwire-android-arm64.apk)
[![Build Mac](https://img.shields.io/badge/Build-macOS-0A84FF?style=for-the-badge&logo=apple)](#macos)

[Quick start](#quick-start) · [Experience](#the-experience) · [Commands](#what-you-can-say) · [How it works](#how-it-works) · [Privacy](#privacy) · [Status](#project-status)

<br>

<img src="docs/assets/actwire-android-workflow.svg" width="100%" alt="Illustrative Actwire Android experience showing the home screen, numbered application controls and the settings page">

<sub>Illustrative product view based on the current Android UI, with fictional app content. Not a captured device screenshot.</sub>

</div>

Actwire is built around a small, unobtrusive ruby that lives above your apps. Tap to speak, pause naturally after a command, and see the device respond. Drag the ruby where you want it; hold it for settings. A clear match can act directly, an uncertain match asks you to choose, and sensitive or visual-only actions retain explicit review.

The design is **small intelligence first**: realtime local speech recognition, native accessibility, and a compact deterministic matcher before considering a larger model. The Android app is the actively developed daily-use preview; macOS has its own native proof of concept on the shared Blood core.

> **Development preview.** Install the **[latest signed Android preview](https://github.com/PylotLight/Actwire/releases/latest)** built by the manual release workflow. It supports in-place Komi updates using the same signing identity. Features below describe the current release and source; new device behavior still requires physical-phone validation. Real device behavior depends on the app, Android version, permissions and accessibility implementation. Actwire is not a universal automation or security guarantee.

## Quick start

### Android

**Android 16+ (API 36) · ARM64 · Vulkan 1.1.** See the [Android 16 and 17 emulator guide](docs/ANDROID_EMULATOR.md) for local testing.

1. Install the signed [latest APK](https://github.com/PylotLight/Actwire/releases/latest/download/Actwire-android-arm64.apk) (or see [latest releases](https://github.com/PylotLight/Actwire/releases/latest)), or follow the repository in Komi and install/update there. The same signing identity is preserved across signed releases. On updater-enabled builds, **Updates & changelog** on Home or Settings checks stable GitHub releases, verifies the APK, and hands an in-place update to Android for confirmation. [Update guide](docs/IN_APP_UPDATES.md).
2. Open Actwire and follow the first-run walkthrough. Grant microphone, notification and floating-control permissions. For app actions, enable **Actwire voice clicks** in Android Accessibility settings; the permission page reports when it is connected.
3. **Enable floating control**, then tap the ruby to begin. Pause after each phrase. Tap again or say **Stop listening** to stop.
4. Try **Open command test page** and say `Click Next`. The fixture increments a real receipt counter. This is a useful way to confirm that the microphone, recognition and accessibility path all work before trying another app.

**Quick Settings:** add the Actwire tile through Settings → Quick Settings or manually edit Android's tiles. It arms/disables the floating control; it never starts the microphone. Screen timeout or lock stops recording and hides the ruby, but keeps the service armed so the idle ruby returns after unlock. An actual force-stop, OS kill or permission revocation can still end the service.

**Optional:** lower media volume while listening to a configurable absolute target, enable local **Screen OCR** for screens with poor accessibility, and turn on the temporary diagnostic matching trace if debugging. The current source adds **Sound feedback** in Settings: 190 original, local UI sound effects, three packs, adjustable volume and searchable per-event overrides, or Off. See [sound feedback](docs/SOUND_FEEDBACK.md).

Actwire is a personal sideloaded development app, not a Play Store release.

### macOS

**Apple silicon · macOS 15+**. The Mac proof of concept is version 0.5.2 in source. Install [Blood 0.0.28](https://github.com/anomalyco/blood/releases/tag/v0.0.28) and Xcode Command Line Tools, then:

```sh
git clone https://github.com/PylotLight/Actwire.git
cd Actwire
sh apps/macos/build.sh
open dist/macos/Actwire.app
```

A ruby appears in the menu bar. Press **Control+Option+Space** (or select Start Listening), grant microphone access, and pause naturally after a command. The same shortcut or Stop ends capture. Select **Set Up Voice Control** for the standard Accessibility permission flow. Try `Open Calculator`, the local Command Test fixture, or `Show controls`. Quit the previous agent before rebuilding; launch the packaged .app rather than `blood run`.

The Mac HUD, global shortcut, local streaming ASR and its own accessibility workflows are implemented separately. Android's recent dock, media, Quick Settings and screen OCR features are not implied to exist on Mac. [Full Mac guide](apps/macos/README.md).

## The experience

| | |
| :--- | :--- |
| **Always within reach** | Android floating ruby, drag to reposition, hold for settings, edge lighting that reacts to listening; Mac menu bar and global shortcut. |
| **Live and local** | Streaming English recognition, real microphone level, automatic speech endpoints and a ten-minute session bound. No request to a cloud speech API. |
| **Say the name or number** | Match a visible app control by its name, punctuation or narrow sound-alike spelling. Show numbered controls when names are ambiguous. |
| **Use your apps** | Launch installed apps, navigate, scroll, dictate into an eligible focused field, search a map and control the OS media session. |
| **Review when it matters** | Ordinary unique semantic actions can dispatch automatically on a fresh screen. Sensitive, consequential, ambiguous or OCR-only actions are reviewed or refused. |
| **Make it yours** | First-run walkthrough, dedicated permissions screen, media attenuation target, device noise reduction, optional local OCR, Quick Settings tile and numeric performance diagnostics. |

### What you can say

On Android, start listening once, then speak short commands with a natural pause in between.

| Command | Behavior |
| :--- | :--- |
| **Open Telegram** / **Open Spotify** | Launch a uniquely identified installed app, or select a verified visible control when appropriate. |
| **Click Search** / **Open Books** | Select an eligible visible control. Unique strong ordinary matches can dispatch without a second confirmation. |
| **Show controls** · **Two** · **Next controls** | Discover a bounded, paged list of visible accessibility targets. Choose a page-relative number or name; ask again if the screen changes. |
| **What can I say here?** / **Go to unread chats** / **My saved messages** | Context-aware suggestions based on actual eligible app controls. Scoped aliases require review before clicking. |
| **Type hello there** / **Say hello there** | Insert literal words at the cursor of a focused eligible editable field. Never submit automatically. |
| **Send message** | Propose an eligible exact Send action for physical review; inspect the recipient and draft first. |
| **Go home** · **Go back** · **Scroll down** | Request standard Android navigation or a unique eligible scrolling surface. |
| **Undo** | Reverse a supported verified recent insertion or navigation; not an undo for sending, deleting or arbitrary app actions. |
| **Search maps for Sydney Airport** | Open a standard map search intent. Choose the route/start navigation yourself. |
| **Find a cafe nearby** | Proposed as a reviewable map search plan (confirm before opening Maps; route choice stays yours). |
| **Open Telegram then show controls** | Chain 2–3 safe steps (open, maps, home, back, scroll, media, and terminal show controls) with foreground settlement checks; pauses if an intermediate outcome cannot be observed. Blocks negation and consequential verbs (`send`, `delete`, `pay`, etc.). |
| **Play music** · **Pause music** · **Next track** · **Previous track** | Dispatch standard media keys to the OS-selected media session. Home has quick playback buttons too. |
| **Scan screen** | Read visible text when Screen OCR is enabled. Pixel-only taps require separate physical review. |
| **Stop listening** | End the current microphone session without executing an incomplete utterance. |

Sequences of 2–4 exact fixture commands (`Click next, click previous, click show status` or `Click next four times`) verify ordered receipts on the command test page, which also includes interactive mic-off demos for the 3-step sequence and reviewable map plan. `pkg/core/workflow.blood` adds 2–3 step safe OS workflows and reviewable nearby place searches; open-ended arbitrary multi-app plans and unreviewed consequential chains remain unsupported. Mac supports its own known app-launch list, numbered controls, native browser toolbar navigation, and fixture command queue, documented in the [Mac guide](apps/macos/README.md).

**Compatibility in practice:** messaging apps, launchers and media apps may draw custom views that expose incomplete or stale semantic data. Actwire filters known Telegram title-only chat/topic rows, rejects duplicate or overlapping unreliable rows, and offers visual scan guidance instead of guessing coordinates. Phone validation is ongoing. An OS acceptance receipt confirms a request was accepted, not that the app achieved the intended result.

### Noisy rooms

In **Settings → Listening settings**, choose Android's device noise reduction,
optional echo reduction, and media attenuation. If other people's speech causes
unwanted commands, enable **Require Actwire before commands**, then say
“Actwire, open Telegram”. The marker is not speaker recognition; Stop still
works without it. Quiet/guarded feedback prevents Actwire's own cues from being
fed back to recognition. [Competing speech benchmark](docs/SPEECH_NOISE_BENCHMARK.md)
and [experimental target-speaker extraction](experiments/voice-isolation/README.md)
document genuine mixed-voice testing. Owner voice enrollment is not shipped.

Under **Settings → Diagnostics → Performance summary**, copy numeric-only
p50/p95 latency and receipt counts without private labels or transcripts.

## How it works

```mermaid
flowchart TD
    U[User taps ruby or invokes Mac shortcut] --> M[Native microphone]
    M --> A[BloodASR · local TinyASR + neural VAD]
    A -->|Partial speech: display only| H[Listening HUD]
    A -->|Final phrase| B[Blood command parser]
    B --> K[Typed OS actions: launch, back, media, dictation]
    B --> S[1 · Foreground accessibility]
    S --> D[2 · Exact / semantic / spoken label ranking]
    D -->|Strong ordinary match| R[Fresh target + safety check]
    D -->|Ambiguous or consequential| P[Choose / review]
    D -->|No match| O[3 · Optional local screen OCR]
    O -->|Visual candidate| V[Physical review + fresh visual recheck]
    P --> R
    R --> E[Native semantic action]
    E -->|Explicit rejection: verified navigation only| G[One bounded, fresh semantic tap]
    V --> G
    K --> F[Request or verified fixture receipt]
    E --> F
    G --> F
```

### Three selection layers

| Layer | What is running now |
| :--- | :--- |
| **1 · Accessibility** | The preferred source of eligible visible controls. Native Android accessibility and Mac AX adapters require explicit permission. The host scans only for a final command, not continuously. |
| **2 · Spoken decisions** | Android normalizes Unicode. Blood parses commands and ranks labels using exact matches, semantic rules, phonetic keys and bounded edit distance. Automatic ordinary actions require a strong unique match and fresh target. Weak or duplicate matches do not auto-dispatch. This is deterministic, not a trained model. |
| **3 · Visual fallback** | Optional Android active-window OCR, with [Tesseract4Android](docs/VISUAL_FALLBACK.md) and pinned English trained data. Off by default. Pixel-only targets are physically reviewed and rechecked; secure/protected windows remain excluded. No screenshots are written to disk. |

If Android explicitly rejects a semantic navigation click, Actwire may attempt one coordinate gesture for a verified navigation role or verified Telegram title-only row after rechecking the complete screen, unchanged bounds and uncovered target. An accepted or unknown outcome is never retried. This path is separate from visual-only OCR.

### Native stack

- **[Blood](https://github.com/anomalyco/blood) 0.0.30 (Android)** — shared state, typed commands, semantic ranker and official ui.android Vulkan rendering. The separate Mac PoC has its own toolchain guide.
- **[BloodASR](https://github.com/SaddexRnx/BloodASR)** — local streaming TinyASR, neural VAD, checksum-verified English model (~30 MB). The Android development build selects ARM dot-product inference on supported CPUs and keeps an ARM64 baseline fallback. Phone benchmarks are pending.
- **Android** — narrow Kotlin/JNI platform host, Vulkan UI, microphone foreground service, native accessibility and optional local Tesseract OCR.
- **macOS** — native AppKit/Metal host, AVFoundation microphone capture, Carbon shortcut and AX accessibility.
- **Android goal hints** — “I want to keep reading” can suggest “Scroll down”. A [small local Blood classifier](docs/MODELS.md) suggests phrases for four goals. It cannot trigger actions. No LLM download is required.

## Privacy

- **Mic only when requested.** Tap or shortcut starts an explicit session. Stop, time limit and screen lock stop capture. Unlock restores the idle ruby without restarting speech.
- **Local speech and vision.** No cloud inference or audio recording history. Public prepared model weights may be cached locally. Android does not request INTERNET permission.
- **Scoped accessibility.** Only eligible visible controls after a final command; no continuous screen scraping. Explicit dictation reads only the already-focused eligible non-secret draft necessary to insert at its cursor. Protected apps, password/credential fields, and recognized sensitive or consequential targets are excluded or reviewed. Exclusion rules are conservative heuristics, not a security audit.
- **No stored screenshots.** Optional OCR processes the active eligible window in memory, never bypasses Android secure capture restrictions, and discards pixels and text.
- **Diagnostics by choice.** Standard logs are redacted local events. Android's optional verbose matching trace can include spoken selection targets and eligible control/chat names with heuristic scores. Off by default; disabling clears the trace. It does not record dictation, raw audio, screenshots, OCR output or known protected targets.
- **No automatic send/purchase.** Review consequential actions and check the intended target; native dispatch success does not verify an app-side effect.

## Project status

| Area | Current status |
| :--- | :--- |
| **Android releases** | Signed ARM64 development previews via the manual build/signing workflow. In-place GitHub Releases/Komi updates; latest changes awaiting phone testing. |
| **Android listener** | Live neural endpoint recognition, draggable ruby, edge glow, permission walkthrough, Quick Settings, armed lock suspension. Source and host regression checks passed; latest behavior needs phone verification. Capture route changes and OS silencing interrupt pending recognition; native noise/echo options and optional spoken marker are exposed. |
| **Android commands** | App launch, navigation, numbered discovery, strong spoken matching, eligible dictation, bounded undo, map search, media keys and guarded selection. Individual app compatibility remains under test. |
| **Android sound feedback** | Source: native SoundPool, 190 offline effects with configurable packs, previews and per-event choices. Live cues are guarded against ASR input; physical speaker/Bluetooth validation pending. |
| **Android screen OCR** | Local English OCR, opt-in, explicit visual review. Device qualification ongoing. |
| **Mac v0.5.2** | Separate native local-ASR/menu-bar/HUD PoC with live endpoints, fixture receipts, exact/semantic controls and browser navigation. Some author testing; full native device qualification remains open. |
| **Native validation** | Linux BloodASR test audio produced real streaming partials and final text. Blood VM tests and Android Kotlin host regression suites exercise parsing, matching, safety, lifecycle, OCR policy, dock geometry and media grammar. They are not substitutes for OS/device integration tests. |
| **Decision models** | Deterministic matcher in use, plus Android goal hints (display-only) and a bounded typed multi-step workflow planner (`pkg/core/workflow.blood`, awaiting phone validation). [Compact learned model evaluation](experiments/intent-eval/README.md) remains shadow-only: holdout errors do not justify promotion. [Enrolled voice isolation](experiments/voice-isolation/README.md) is a standalone experiment, not bundled. |
| **Android Auto / Assist Probe** | Separate research and diagnostic prototype. Not a shipping in-car assistant or universal replacement for Google Assistant. |

### What is next

**Working roadmap:** [Next-phase reliability, contextual guidance and intelligence design](docs/NEXT_PHASE_ROADMAP.md).

- **Reliability:** refine actual Android app semantics, forum/split-panel discovery, stale target handling, media routing, device-specific overlay behavior and low-latency speech.
- **Small local intelligence:** benchmark trained candidate scoring and abstention against representative non-sensitive fixtures; preserve fast deterministic matching.
- **Personal workflows:** verified, typed sequences, local tools and integrations, optional local planning.
- **Mac evolution:** bring lessons from the active Android build into the native Mac experience after native verification.
- **Assistant/Auto research:** [Android Auto feasibility](docs/ANDROID_AUTO_RESEARCH.md) and the standalone [Assist Probe](experiments/assist-probe/README.md) test whether a parked car trigger invokes the phone assistant role. Probe has no mic, screen capture or car automation; routing is unverified and the original assistant must be restored after testing.
- **Broader languages and TTS:** future work, not implemented product features.

## Build from source

### Android development build

Install the pinned Blood compiler, JDK 17+, Kotlin 2.2.21, Android SDK platform 36, Build Tools and ARM64 NDK per the [Android build guide](apps/android/README.md).

```sh
git clone https://github.com/PylotLight/Actwire.git
cd Actwire
./apps/android/build.sh
adb install -r apps/android/build/Actwire-dev.apk
```

A local debug-signed APK cannot replace a differently signed release. Use the signed release for normal in-place updates. Model and OCR dependencies are fetched and verified during the build; no runtime model download is needed after installation.

Release builds use the [manual signing workflow](docs/ANDROID_RELEASE.md) and canonical private signing identity. Normal pushes do not consume CI build minutes.

### Shared developer checks

```sh
blood pkg fetch
blood check
blood test pkg/core --engine vm
blood test apps/macos --engine vm
blood test apps/android --engine vm
```

- [Architecture](docs/ARCHITECTURE.md) · [Android architecture/performance roadmap](docs/ANDROID_NATIVE_PERFORMANCE.md) · [Streaming ASR](docs/ASR.md) · [Voice commands](docs/COMMANDS.md)
- [Control discovery](docs/CONTROL_HINTS.md) · [Screen OCR](docs/VISUAL_FALLBACK.md) · [Permissions](docs/PERMISSIONS.md)
- [Models and training](docs/MODELS.md) · [Donor projects](docs/DONORS.md) · [Validation ledger](docs/VALIDATION.md)
- [Android build and device tests](apps/android/README.md) · [Mac build and device tests](apps/macos/README.md)

## License

MIT. See [LICENSE](LICENSE). BloodASR, TinyASR, Tesseract and other dependencies retain their respective licenses; pinned weights and third-party notices are included or fetched by the build as documented.
