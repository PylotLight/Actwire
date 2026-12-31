<div align="center">

<img src="docs/assets/actwire-mark.svg" width="104" alt="Actwire ruby drop and signal mark">

# Actwire

**Speak. Review. Act.**

A local-first voice control layer for your Mac and Android phone. Speak naturally, see what Actwire understood, and turn your words into actions across apps — without sending your voice or screen to a cloud model.

[![Status](https://img.shields.io/badge/status-early%20prototype-C93A60?style=flat-square)](#project-status)
[![macOS](https://img.shields.io/badge/macOS-15%2B%20%C2%B7%20Apple%20silicon-111?style=flat-square&logo=apple)](#macos)
[![Android](https://img.shields.io/badge/Android-9%2B%20%C2%B7%20ARM64-3DDC84?style=flat-square&logo=android&logoColor=black)](#android)
[![Blood](https://img.shields.io/badge/native-Blood%200.0.28-A12B50?style=flat-square)](https://github.com/anomalyco/blood)
[![License](https://img.shields.io/github/license/PylotLight/Actwire?style=flat-square)](LICENSE)

[![Build for macOS](https://img.shields.io/badge/Build-macOS-0A84FF?style=for-the-badge&logo=apple)](#macos)
[![Build for Android](https://img.shields.io/badge/Build-Android-3DDC84?style=for-the-badge&logo=android&logoColor=black)](#android)

[Quick start](#quick-start) · [Experience](#the-experience) · [Why Actwire](#why-actwire) · [Privacy](#privacy) · [Roadmap](#roadmap) · [Development](#development)

<br>

<img src="docs/assets/actwire-hero.svg" width="100%" alt="Illustration of Actwire's floating Mac listening HUD and Android action confirmation panel">

<sub>Product concept: a floating listening HUD on macOS and a semantic action proposal on Android. Not a production screenshot.</sub>

</div>

Actwire is an open-source experiment in a smaller kind of personal assistant: a native system companion that listens when you ask, understands the context of the app you are in, and helps perform the thing you meant. Not another chat window, remote desktop service, or always-listening recorder.

The goal is **fast, private device control with as little model as necessary**. Familiar commands should use deterministic logic or a tiny local decision model. More complicated requests can optionally use a larger local planner. The same Blood core powers both platforms, with native OS APIs for microphone capture and semantic accessibility actions.

> **Early development (0.x).** Local ASR and the first exact-label accessibility action path are implemented in source. Native Linux inference and proposal tests passed; the new macOS/Android app paths still need device validation. Broader assistant capabilities described below are the intended direction, not shipped features. No Android release has been published yet; a manual signed APK workflow is available after one-time signing setup. No Homebrew formula yet.

## Quick start

### macOS

Apple silicon, macOS 15 or later. Install [Blood 0.0.28](https://github.com/anomalyco/blood/releases/tag/v0.0.28) and Xcode Command Line Tools, then:

```sh
git clone https://github.com/PylotLight/Actwire.git
cd Actwire
sh apps/macos/build.sh
open dist/macos/Actwire.app
```

A drop appears in the menu bar. Use **Control+Option+Space** or **Start Listening** to open the floating HUD, and allow microphone access. Use the same shortcut to stop and finalize the transcript. Choose **Set Up Voice Control** from the optional setup cue or menu for command proposals; Actwire opens the normal system permission screen and reports when access is enabled. **Quit Actwire** is always in the menu. Launch the .app rather than `blood run` so the bundled model and microphone permission metadata are available. [Full Mac guide](apps/macos/README.md).

### Android

For install/update through Komi, see [Android release setup](docs/ANDROID_RELEASE.md). The workflow publishes a signed ARM64 APK to [GitHub Releases](https://github.com/PylotLight/Actwire/releases) when explicitly dispatched. No release is promised until a signed build succeeds.

Android 9+ (ARM64, Vulkan 1.1). Install Blood, JDK 17+, Kotlin 2.2.21 and Android SDK/NDK tooling using the [Android build guide](apps/android/README.md).

```sh
git clone https://github.com/PylotLight/Actwire.git
cd Actwire
./apps/android/build.sh
adb install -r apps/android/build/Actwire-dev.apk
```

Open Actwire, grant the requested microphone/notification/overlay permissions and enable the floating control. Tap it to start and stop a take. Accessibility is **optional**. Use **Set up voice clicks** to open Android Settings and enable `Actwire voice clicks`; the app shows its grant/connection status. Actwire is a personal sideloaded app, not a Google Play release.

The build fetches and verifies the ~30 MB English TinyASR model once. Recognition runs on-device without a network connection after installation.

## The experience

| 1 · Speak | 2 · Understand | 3 · Act |
| --- | --- | --- |
| Invoke Actwire with the global shortcut or floating control. The animated drop and waveform indicate actual microphone capture. | On Mac, neural voice activity detection ends a phrase when you pause. Android still uses stop-to-finalize. | Mac opens known local apps and handles verified safe controls directly; other eligible controls ask once per action. The target flashes on screen. |

**Try a first command on Mac:** start once, say `Open Calculator`, pause. Open **Command Test** from the droplet menu and say `Click Next, click Next, click Next, click Next` or `Click Next four times`. The safe fixture queue advances only after observing each receipt. In an ordinary app or browser, say **Show controls** to display numbered targets; say **Click number one** (or any shown number). This avoids guessing accessibility labels and disambiguates duplicate names. Supported browser-native toolbar navigation (Back, Forward, New Tab) can run directly; webpage actions show the target and require confirmation. Say `Stop listening` or use the shortcut/HUD to stop. See [live voice control](docs/LIVE_VOICE.md) and [control discovery](docs/CONTROL_HINTS.md).

Android still uses the M2 exact-label proposal and manual finalization path. For Android Auto, see the [research and optional development probes](docs/ANDROID_AUTO_RESEARCH.md); they are not required to install the APK.

## Why Actwire

| | |
| --- | --- |
| **Always within reach** | A global Mac shortcut and menu-bar utility; a tap-accessible Android floating control. No dedicated chat window. |
| **Speech on your device** | Pure Blood [BloodASR](https://github.com/SaddexRnx/BloodASR) streaming TinyASR inference. Visible live text, a final transcript, and no cloud account. |
| **Understand the UI** | Native accessibility labels and roles, not blind coordinate taps. Exact matching, fresh foreground controls and observable test receipts; more general commands remain guarded. |
| **Small intelligence first** | Exact rules already handle straightforward commands. Next: a tiny trainable local candidate ranker, calibrated abstention, and an optional decision model for ambiguous tasks. |
| **One core, native platforms** | Blood state, decision logic, inference and HUD rendering; thin AppKit/AVFoundation and Kotlin/JNI integration where the OS requires it. |
| **Designed for control** | Opt-in microphone and accessibility permissions, direct safe commands, confirmation for other eligible actions, cancellation, stale-target checks and a visible stop. |

### Where this is going

- **Everyday device actions:** navigate apps, toggle routine controls, launch tools, and use short phrases rather than repetitive clicking.
- **Context-aware local intelligence:** understand the current screen, suggest the right control even when the phrasing isn't exact, and chain a small number of typed steps with observed outcomes.
- **Personal skills:** user-authored repeatable workflows and integrations with tools such as Inkfish and Wallfish, without needing a server for ordinary commands.
- **Optional larger reasoning:** local decision models and LLMs for complex requests, with latency and memory budgets rather than invoking a large model on every action.
- **Hands-free companion:** investigate permission-compatible Android Auto voice interaction for supported use cases. Not implemented, and projected Auto assistant routing remains an open feasibility question.

These are product goals. The current POC intentionally excludes complex workflows, system/protected surfaces, credentials, recognized sensitive actions and arbitrary navigation.

## How it works

```mermaid
flowchart LR
    U[Shortcut or floating control] --> A[Native microphone]
    A --> B[BloodASR · local speech]
    B -->|Live partials| H[Native HUD]
    B -->|Neural endpoint / final transcript| C[Blood command matcher]
    OS[Foreground accessibility] --> C
    C -->|Known safe command| R[Re-observe target]
    C -->|Other unique target| P[Review proposal]
    C -->|Ambiguous or missing| X[Abstain]
    P -->|Explicit confirmation| R[Re-observe target]
    R --> E[Native semantic action + target outline]
    E --> V[Verify receipt / continue queue]
    M[Future tiny trained ranker / d1] -.-> C
```

Today the app uses an exact single-label matcher rather than a learned action model. The [Hematite experiment](experiments/hematite) proves a small Blood training loop. Next we will benchmark a learned ranker on real, labelled, non-sensitive candidate fixtures; only then expand to semantic suggestions and broader planning.

## Privacy

- **No cloud speech service.** The English TinyASR weights are verified during the build; ASR runs locally with no audio uploads.
- **No audio or transcript history.** Voice samples, interim/final text and eligible control labels are transient in RAM. Public prepared model weights are cached on device.
- **Accessibility is opt-in.** The current adapter reads eligible foreground control labels only after a valid finalized command, never editable/password values, and rechecks the original target before dispatch. The test fixture exposes only its own receipt for verification. No continuous screenshot capture or background text harvesting.
- **Live control stays scoped.** Safe typed Mac launches and explicitly supported navigation can run directly; other eligible actions require confirmation. A partial transcript can never act. Expired, missing, ambiguous, changed or recognized protected targets are rejected. Native acceptance is not proof of an app-side effect; the current exclusion rules are conservative heuristics, not a security audit.
- **No accounts or telemetry.** Network is needed at build time to fetch pinned dependencies and model assets. The Android application does not request INTERNET permission.

## Project status

| Capability | Status |
| --- | --- |
| Native Mac HUD/global shortcut | POC; initial HUD ran on author’s Mac |
| Menu-bar controls and Quit | Implemented; native device verification pending |
| Android floating listener | Implemented; APK/device verification pending |
| Local English streaming ASR | Native Linux speech tests passed; Mac/Android mic tests pending |
| Exact command proposals and explicit confirmation | Native Blood speech-to-decision test passed; OS dispatch verification pending |
| Native accessibility | Mac AXPress observed by the author in the fixture; Android ACTION_CLICK implemented; new live/queue/outline device checks pending |
| Direct app opening | Mac: known local apps via public NSWorkspace API, no per-action confirmation |
| Live neural voice endpoints | Native Linux VAD + ASR test passed; Mac live host implemented; Android port pending |
| Ordered safe commands and target outline | Mac fixture queue with natural spoken separators and receipt gate; Mac device check pending |
| Browser and numbered controls | Visible native/website AX controls, number hints, scoped toolbar navigation; Mac device checks pending |
| Learned decision model | Hematite training experiment only; production ranker not integrated |
| Multilingual ASR, TTS, skills, Android Auto and local LLMs | Planned |

## Roadmap

- **M0 — Native shell:** shared Blood state, global trigger and overlay.
- **M1 — Speech:** true microphone capture and live local ASR.
- **M2 — Action surface:** final commands, exact matching, explicit confirmation, semantic accessibility action. Device qualification is next.
- **M3 — Live decisions:** Mac neural endpoints, continuous listening and scoped auto-dispatch, fixture command queue and target highlight; Android parity + compact candidate ranker next.
- **M4 — Skills:** typed actions with verified postconditions, short safe workflows and optional local model planning.
- **M5 — Companion:** investigate integrations, TTS and Android Auto within its supported safety and permission boundaries.

## FAQ

<details><summary><b>Does it replace Siri, Gemini or Google Assistant?</b></summary>

Not yet. Actwire is a local voice control utility, not a privileged system assistant. The first goal is a reliable native companion for app actions. Assistant roles and Android Auto are separate platform feasibility work.

</details>
<details><summary><b>Does it need a large language model or API subscription?</b></summary>

No. The current ASR and command selection are local, small and deterministic. Later local decision models are optional; the simple path should stay fast.

</details>
<details><summary><b>Can it click anything on screen?</b></summary>

No. Actwire matches exact eligible semantic controls and revalidates the target. The live Mac build directly runs known local launches and a small safe action set; other eligible controls still require confirmation. Protected apps/screens, sensitive actions and arbitrary multi-step tasks are excluded. Supported browsers can expose their visible semantic controls; website actions keep confirmation.

</details>
<details><summary><b>Why Blood instead of Electron or a web UI?</b></summary>

Actwire needs a small native always-available surface, responsive audio processing and low-overhead local inference. The shared [Blood](https://github.com/anomalyco/blood) code supplies these; OS permission and accessibility APIs use deliberately narrow platform adapters.

</details>

## Development

```sh
blood pkg fetch
blood check
blood test pkg/core --engine vm
blood test apps/macos --engine vm
blood test apps/android --engine vm
```

To reproduce actual native ASR and command matching on Linux, see [ASR integration](docs/ASR.md) and [M2 command pipeline](docs/COMMANDS.md). These tests do not exercise OS accessibility; the platform guides include device test checklists.

- [Accessibility setup, permissions and local signing](docs/PERMISSIONS.md)
- [Architecture and staged implementation](docs/ARCHITECTURE.md)
- [Streaming ASR](docs/ASR.md) · [Voice commands and accessibility](docs/COMMANDS.md)
- [Native models and Hematite training](docs/MODELS.md) · [Donor projects](docs/DONORS.md)
- [Android Auto feasibility](docs/ANDROID_AUTO.md) · [Deep dive and parked test plan](docs/ANDROID_AUTO_RESEARCH.md)
- [Validation ledger](docs/VALIDATION.md)
- [macOS build and usage](apps/macos/README.md) · [Android build and usage](apps/android/README.md) · [Manual APK releases for Komi](docs/ANDROID_RELEASE.md)

## License

MIT. See [LICENSE](LICENSE). BloodASR, TinyASR weights and other dependencies retain their respective licenses; model weights are downloaded and verified during builds, not committed in this repository.
