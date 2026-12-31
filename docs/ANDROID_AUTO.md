# Android Auto and phone assistant integration

**Parked test available.** The [standalone Actwire Assist Probe](../experiments/assist-probe/README.md) checks whether Android opens a phone assistant session for a specific button. It installs beside Actwire and needs no ADB connection in the car. Microphone routing, speech and media recovery remain separate tests.

31 December 2026 feasibility note. No car-side app is implemented in M0. Android Auto projection (phone app on car head unit) is not the same as Android Automotive OS (Android running on head unit). Both have host and driver-distraction limits even for private APKs.

## The best supported paths

### A. Android phone default assistant (experimental trigger)

Android [RoleManager.ROLE_ASSISTANT](https://developer.android.com/reference/android/app/role/RoleManager) and [VoiceInteractionService](https://developer.android.com/reference/android/service/voice/VoiceInteractionService) are documented system APIs. With explicit user selection a third-party service can be the phone's digital assistant. A minimal service/session adapter could call the same Actwire native core for a system assistant gesture or button on the phone. Verify role availability on actual OS; retain normal microphone consent, and respect system-provided assist context/security restrictions.

**This does not establish that Android Auto forwards its steering wheel or microphone button to this phone role.** [Google's Android Auto instructions](https://support.google.com/androidauto/answer/6348083) describe the long-press voice button as Gemini/Google Assistant. There is no documented generic API for third-party replacement of that projected system trigger. Treat a default-assistant role experiment as uncertain, not a promised feature. Check parked: phone gesture -> selected assistant; connect car -> steering button -> which service receives session; revert through Settings if unwanted. No interception of safety-critical vehicle controls.

### B. Real Android for Cars companion

[CarAudioRecord](https://developer.android.com/training/cars/apps/library/car-microphone) is the promising genuine car-microphone path. A host-approved CarAppService can request audio after consent and audio focus and receive 16kHz audio; feed the shared BloodASR engine. Use visible host microphone state and stop promptly when user dismisses it. Keep speech responses short. An honest car use case would be limited relevant IoT actions (e.g. a supported Wallfish home-light control), using [IoT category guidance](https://developer.android.com/training/cars/apps/iot), not claiming a fake category to place arbitrary desktop/phone automation on the dashboard. [Supported categories](https://developer.android.com/training/cars) and host-rendered driving templates restrict apps.

[Android Auto testing](https://developer.android.com/training/cars/testing) specifically says unknown-source developer setting does not apply to Car App Library apps; trusted distribution (or supported internal test path) may remain necessary for real vehicles. Sideloading does not grant head-unit privileges. Use [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu) for emulator test, then parked actual hardware. No custom floating overlay on projected driving display, no unrestricted cross-app automation, no generic interception of steering controls, no privilege modification. In moving vehicle allow only appropriate supported voice tasks and no distraction-inducing actions. No automation of core driving controls.

### C. Phone-only companion

Use the existing explicit Actwire trigger when safely parked; optionally connect to a user-selected Bluetooth microphone/audio route where OS supports it. Do not promise car Bluetooth voice availability; test from stationary state with media conflict and permissions. The phone overlay is not projected to Android Auto. The Android role experiment and CarAudioRecord adapter are separate milestones, neither is required for M0.

## Detailed follow-up

See [Android Auto research, official APIs, open-source host comparisons and parked test matrix](ANDROID_AUTO_RESEARCH.md) for the expanded 31 December 2026 review and implementation slice.
