# Actwire

Local device voice/action engine.

Actwire is an experimental Blood-native, local-first voice and automation workbench for macOS and Android. It is designed around instant direct commands, a small learned decision model and optional larger planners. **Blood 0.0.28** is pinned in the workspace and dependency lock. The POC now includes local streaming voice recognition, not an autonomous device operator.

## M0/M1: what is in this checkout

| Component | State |
|---|---|
| Shared listener lifecycle, session epoch, pulse | Pure Blood, check + 5 tests |
| Mac floating HUD | Native upstream Blood UI, global shortcut, ruby drop animation; explicit microphone capture and streaming ASR transcript |
| Android floating control | Native Blood/Vulkan status surface, small Kotlin permission and foreground microphone service + thin JNI; 16kHz PCM capture and local ASR preview; no saved audio |
| Hematite training spike | Independent Blood experiment, 2 tests including real tiny gradient-descent training on synthetic data |
| BloodASR | Pinned native Blood TinyASR; English model, partial and final transcript, native Linux smoke test |
| Cross-app actions, d1, LLM, Android Auto | Design milestones, not implemented |

No network account, cloud model, analytics or remote-control interface. Model fetched and digest-checked at build time; recognition is offline. Native platform smoke tests on actual Mac and phone are still required.

## Start

Install official [Blood v0.0.28](https://github.com/anomalyco/blood/releases/tag/v0.0.28) and platform tooling. From this repository:

```sh
blood --version
blood pkg fetch
blood check
blood test pkg/core --engine vm
blood test apps/macos --engine vm
blood test apps/android --engine vm
```

For platform-specific build commands and permission walkthroughs see [macOS](apps/macos/README.md) and [Android](apps/android/README.md). The Mac shortcut is Ctrl+Option+Space (with an alternate binding documented in the app); use the floating Android control after deliberately enabling it. Listening reflects real microphone capture; transcript is preview only and never fires actions.

For the standalone ML proof:

```sh
cd experiments/hematite
blood pkg fetch
blood test --engine vm
```

## Design

- [Streaming ASR and native integration test](docs/ASR.md)
- [Architecture and staged implementation](docs/ARCHITECTURE.md)
- [Donor projects and technical decisions](docs/DONORS.md)
- [Native models, Hematite and our training roadmap](docs/MODELS.md)
- [Android Auto feasibility and assistant-role experiment](docs/ANDROID_AUTO.md)
- [Validation ledger and unverified device gates](docs/VALIDATION.md)

MIT licensed. Third-party dependencies have their own licenses; model weights are not committed; built packages include the checked English model and notices.
