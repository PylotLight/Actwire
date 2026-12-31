# Android Auto, native voice control and parked validation

**Source review: 31 Dec 2026.** This expands [ANDROID_AUTO.md](ANDROID_AUTO.md). Research and implementation plan, not a claim Actwire currently runs on a vehicle. No phone/car was connected or modified during research.

## Recommendation

Three independent paths:

1. **Phone assistant:** add an optional, user-selected Android VoiceInteractionService and find out whether the normal phone assist gesture and car voice button reach it. Phone integration is documented; the steering-button handoff on stock Android Auto is not. Cheapest experiment.
2. **Real car app:** implement a genuine, narrow IoT companion for user-configured home devices using standard host templates and CarAudioRecord. Wallfish/Home Assistant light status or on/off is a credible use case; arbitrary phone UI automation is not. Best official path to car microphone and Actwire-owned voice action.
3. **Independent host:** AARE and Gearslip replace phone-side projection/templating host and can choose an assistant themselves. Evaluate only on a legitimately compatible receiver/own development host, not via another provider's credentials, privileged hooks, spoofed categories, validation or safety bypass. Separate research branch, not an extension to stock Google AA.

The shared Blood inference, state machine and bounded utterance/action lifecycle are reusable. UI, microphone transport and dispatch differ.

## 1. Android Auto (AA) vs Android Automotive OS (AAOS)

| | Projected AA | Native AAOS |
|---|---|---|
| App/computation | Phone; car receives adapted projection | App installed on the vehicle's Android OS |
| Integration | Phone APK with supported service/metadata | Car-target package and native OS/host APIs |
| UI owner | Google host; category-specific templates/media controls | Vehicle's template host; permitted parked activities |
| Assistant | Google documents Gemini/Assistant | Native user/OEM-selected assistant if supported by vehicle image |
| Hardware | Properties provided by projection host | Android car APIs over Vehicle HAL, permission/OEM-dependent |
| Emulator | Desktop Head Unit (DHU) + phone | AAOS AVD, separate from DHU |

A car may support both. Identify which surface is actually on screen. Android Auto on Android 15+ supports activities on the head unit *while parked for eligible categories* and exits them on motion; it does not permit general app mirroring or arbitrary cross-app launching. [Android for Cars overview](https://developer.android.com/training/cars), [AA overview](https://developer.android.com/training/cars/platforms/android-auto), [AAOS overview](https://developer.android.com/training/cars/platforms/automotive-os).

## 2. What the stock host supports

| Category | AA | AAOS | Scope |
|---|---|---|---|
| Audio media | Yes | Yes | Real playable audio library and playback commands; CAL media templates testing-track limited |
| Messaging notifications | Yes | Not equivalent projected experience | Real incoming messages and replies |
| Templated messaging/calling | Labs/test tracks | Not in current equivalent category table | Actual conversation/calling app only |
| Navigation | Yes | Yes | Turn-by-turn directions |
| POI | Yes | Yes | Parking, charging, fuel, other relevant locations |
| IoT | Yes | Yes | Connected-device state/simple control/relevant alerts |
| Weather | Yes | Yes | Useful local/route weather |
| Parked games | Yes on supported phone OS | Yes | Actual games, parked |
| Parked video | No in current category table | Yes | Streaming video, with limited audio exception |
| Parked browser | No in current category table | Labs, internal testing | Actual browsing, parked |

Source: [supported category table](https://developer.android.com/training/cars#supported-app-categories), [car app quality](https://developer.android.com/develop/adaptive-apps/quality-guidelines/car-app-quality). No generic assistant category. Private distribution does not exempt apps from host controls.

**IoT is the credible product.** During parked phone setup choose one familiar light. On the car screen show real state and simple on/off. Editing devices, scenes, sliders, pairing and setup belong on the phone while parked. No misleading media, game, messaging or IoT category to get unrestricted launcher entry. [IoT guide](https://developer.android.com/training/cars/apps/iot), quality requirements IT-1.

UI implications:

- Car App Library (CAL) owns layout/rendering in stock AA. Service/session/screens provide approved GridTemplate, MessageTemplate and other eligible templates. Blood UI's floating animated droplet stays on the phone; no generic AA overlay or custom canvas. Do not repurpose navigation surfaces.
- Short, static status, system recording indicator, final brief result. No automatic scrolling or continuous token-by-token visual transcript. Update templates on meaningful state changes. Typical five-step baseline, host-specific content limits from ConstraintManager. Handle touch and rotary. See [template restrictions](https://developer.android.com/training/cars/apps/library/template-restrictions), [constraints](https://developer.android.com/training/cars/apps/library/constraints-api), [UX requirements](https://developer.android.com/design/ui/cars/guides/ux-requirements/overview).
- For phone-only actions/permissions say to complete them safely parked. Do not inject actions into other car apps, change motion restrictions, or create fake media or messaging notifications.
- [Jetpack CAL releases](https://developer.android.com/jetpack/androidx/releases/car-app) list **1.8.0 stable (16 Dec 2026)** including security fixes; 1.9.0-alpha04 is prerelease. Pin stable first. Library version differs from negotiated Car App API level.

## 3. Trigger and control matrix

| Trigger | Status | Scope |
|---|---|---|
| Phone app/notification action | Supported | Actwire's own entry point; parked in car context |
| Phone assist gesture | Supported if role available and selected | System invokes our voice interaction session |
| Talk button in genuine CAL app | Supported with compatible host; car API 5+ mic | App callback, consent, audio focus, PCM, dismissal |
| Stock system mic, Google hotword, steering voice button | Google/OEM-owned; third-party handoff unproven | Observe recipient/session; no documented universal remapping API |
| Native AAOS steering PTT | Native OEM/system integration | Selected native assistant if vehicle supports; not projected AA proof |
| Media/nav/POI voice requests | Category-specific fulfillment | Structured intent/search/playback callbacks, not raw universal utterance |
| AARE/Gearslip voice hook | Alternate host only, experimental | Host-defined interface if legitimate access |
| Generic key interception/global car UI automation | Not supported ordinary app API | No interception, injection, hidden interfaces or safety bypass |

[Google AA voice instructions](https://support.google.com/androidauto/answer/6348083) document the system microphone, steering voice button and hotword activating Gemini/Google Assistant. [Car voice-design guidance](https://developer.android.com/design/ui/cars/guides/ux-requirements/voice-actions) describes Google/car maker control over system invocation. A manifest or Accessibility service is not a documented way to replace that projected system control.

The [AOSP AAOS integration guide](https://source.android.com/docs/automotive/voice/voice_interaction_guide/integration_flows) gives an important distinction: default short push-to-talk goes to the vehicle's native assistant manager; default long push-to-talk prioritises projection receivers, then Bluetooth and local assistant. OEM implementation can differ. This explains routing but **does not establish** a third-party phone ROLE_ASSISTANT will receive stock AA's steering press. It is guidance for integration into the vehicle's system image, not a phone APK privilege.

### Phone default assistant experiment (implement first)

[RoleManager](https://developer.android.com/reference/android/app/role/RoleManager), [VoiceInteractionService](https://developer.android.com/reference/android/service/voice/VoiceInteractionService), [VoiceInteractionSessionService](https://developer.android.com/reference/android/service/voice/VoiceInteractionSessionService), [VoiceInteractionSession](https://developer.android.com/reference/android/service/voice/VoiceInteractionSession).

- Optional diagnostic flavor with real service + session factory, system binding permission/metadata. Use Kotlin framework boundary, shared Blood logic. Only selected service is kept alive; heavyweight operations in live session. No background hotword microphone, no screenshot/assist content collection.
- Check role availability, request consent through system chooser or open the appropriate settings. Do not force default via ADB. Leave existing user assistant intact unless they explicitly choose the test role. Give clear restoration instructions; remember original selection.
- First session only shows diagnostic status. Log own onShow/hide/destroy events and flags/timestamps, not private extras, text, screens, voice samples or notification contents. Prove phone gesture callback unconnected, then DHU, then parked real car. If no callback while Google UI appears, record it as unsupported on that tested stack. Do not interfere with Google assistant.
- Invocation is separate from audio route. Only add explicit in-session Talk and ASR after callback proof. CarConnection does not tell parked status; while projected keep diagnostic phone UI automation inert.

### Google fulfillment is not an app-defined arbitrary command bus

- [Media voice actions](https://developer.android.com/training/cars/media/voice-actions) and [media sessions](https://developer.android.com/media/media3/session/background-playback): proper media app receives play/search/pause/skip requests, not arbitrary voice input.
- [App Actions for Cars](https://developer.android.com/develop/devices/assistant/cars) documentation currently limits fulfillment to CAL **POI** category. Built-in intents can launch a relevant screen but no generic spoken-command interception. Not a justification for a fictitious POI app.
- [Messaging notification extension](https://developer.android.com/training/cars/communication/notification-messaging) uses real MessagingStyle conversations and explicit reply/mark-read actions; Google host transcribes reply into RemoteInput. Not a generic bot dialogue or arbitrary command transport. [AAOS notifications](https://developer.android.com/training/cars/platforms/automotive-os/notifications) and [native tap-to-read](https://source.android.com/docs/automotive/voice/ttr) are distinct.
- An ordinary phone notification or overlay does not necessarily appear on the car screen. No generic way to open/control other projected apps or capture their screens; app-private templates can be observed/tested only by cooperation with that app.

### Car microphone: promising official route

[CarAudioRecord guide](https://developer.android.com/training/cars/apps/library/car-microphone), [API reference](https://developer.android.com/reference/androidx/car/app/media/CarAudioRecord): host delivers raw audio/l16, 16 kHz, default 512-byte buffer, on eligible app surface. Confirm negotiated Car App API level 5+ and tested channel/sample ordering; Lapin interprets as mono signed 16-bit little-endian. Do not assume buffer size equals read count.

1. User taps own car Talk. Check RECORD_AUDIO. Request via CarContext.requestPermissions while parked; permissions denied means no capture.
2. Acquire transient exclusive audio focus for appropriate speech usage. Denied or lost focus means no recording. Do not use navigation-only audio channel for unrelated tasks.
3. Off UI thread, create/start CarAudioRecord. Convert only actual whole PCM frames into shared BloodASR worker. Preserve one capture epoch, serialized LocalAsr.lock, thread-local native handle, model and Transcript delta merger. Do not run phone mic simultaneously.
4. Host indicator is visible. Read=-1, mic dismiss/back, permission revocation, stop, timeout, focus loss, screen departure or disconnect shuts capture down and releases focus. Cancelled take discarded; only explicit normal completion can produce a final.
5. Final recognition can report read-only status or propose one configured IoT action. No cross-app Android Accessibility actions. Explicit visible target/action and Confirm/Cancel; same session and fresh device state required. Never act on a partial, stale or canceled command. Result unknown unless backend/actual device confirms.
6. Optional local TTS later if supported and suitable audio route; avoid competition with calls/navigation. First proof uses short visible final status only.

Projected AA processes locally on the phone, not the car computer. On native AAOS, model computation instead runs on car hardware. Mic success doesn't imply system-level assistant button access, background recording, ability to override another app or unrestricted audio routing.

## 4. Observe vs control

[CarConnection API](https://developer.android.com/training/cars/apps/library/connection-api) reports disconnected/native/projected. It does **not** identify our visible car screen or certify parked. Observe our Session/Screen lifecycle. Do not rely on phone UI mode or zero speed to determine stationary state.

[Car Hardware APIs](https://developer.android.com/training/cars/apps/library/car-hardware-api) expose selected data on compatible eligible hosts at Car App API 3+; each value's CarValue status must be checked. Unsupported, unimplemented, unavailable or denied is not false/zero.

| Read-only observation | Projected AA | Native AAOS |
|---|---|---|
| Make/model/year | CarInfo when supplied | CAR_INFO permission |
| Fuel/energy/range | Google Play services CAR_FUEL where exposed | Native energy/display-unit permissions differ |
| Raw/display speed | CAR_SPEED where provided | Native speed permission |
| Odometer | CAR_MILEAGE when exposed | Official table excludes Play-installed apps from mileage |
| Accelerometer, gyro, heading, location | OEM-dependent; fine location permission if requested | CAL CarSensors unimplemented, use standard native sensor APIs if appropriate |
| Exterior dimensions | Not in projected API table | Some API 30+ vehicles, car API 7 |

First tests need only connection/lifecycle/microphone/status. Don't request GPS or personal trip data just to diagnose routing. CAL 1.8.0 stabilises CarClimate/CarZone interfaces but the existence of an API doesn't grant vehicle hardware access. [CarClimate](https://developer.android.com/reference/androidx/car/app/hardware/climate/CarClimate) is host mediated and native [VehiclePropertyIds](https://developer.android.com/reference/android/car/VehiclePropertyIds) describes privileged/signature HVAC permissions. [CarPropertyManager](https://developer.android.com/reference/android/car/hardware/property/CarPropertyManager) can report denied or unsupported properties. An ordinary phone APK cannot make itself the OEM vehicle controller. No climate/seat/vehicle actuation, locks, horn, driver assistance, safety or driving controls in this POC. No OBD/CAN injection or privileged permission modifications.

## 5. Existing projects inspected

Source-level observations, not car compatibility tests. Local source clones pinned as below.

| Upstream | Observed implementation | Value or limit for Actwire |
|---|---|---|
| [Google car-codelabs](https://github.com/android/car-codelabs/tree/8102fbf2f86e2917cc1ec23c9d2dfb6cd8533a9e/car-app-library-fundamentals/end) Apache-2.0 | Projected/automotive build targets; service/session/screen and tests | Best starter, with [fundamentals tutorial](https://developer.android.com/codelabs/car-app-library-fundamentals) and [car-samples](https://github.com/android/car-samples) |
| [Home Assistant Android](https://github.com/home-assistant/android/blob/eb9d8bb96852ca85bce0abcd04ddf8bde6ebee7f/app/src/main/kotlin/io/homeassistant/companion/android/vehicle/HaCarAppService.kt) | Real IoT car service, host validator, session lifecycle. [EntityGridVehicleScreen](https://github.com/home-assistant/android/blob/eb9d8bb96852ca85bce0abcd04ddf8bde6ebee7f/app/src/main/kotlin/io/homeassistant/companion/android/vehicle/EntityGridVehicleScreen.kt) builds entity tiles using constraints/live state. [Companion guide](https://github.com/home-assistant/companion.home-assistant/blob/master/docs/android-auto/android-auto.md) shows favorites | Strong real product precedent for configured home lights/state. Not arbitrary phone or car automation |
| [Lapin](https://github.com/prototux/lapin/tree/4c98a785f12625b71be8615fd3a7db8c9c5c999f/android) Apache-2.0 | [CarMic](https://github.com/prototux/lapin/blob/4c98a785f12625b71be8615fd3a7db8c9c5c999f/android/app/src/main/java/net/prototux/lapin/car/CarMic.kt), [LapinCarAppService](https://github.com/prototux/lapin/blob/4c98a785f12625b71be8615fd3a7db8c9c5c999f/android/app/src/main/java/net/prototux/lapin/car/LapinCarAppService.kt), [TalkScreen](https://github.com/prototux/lapin/blob/4c98a785f12625b71be8615fd3a7db8c9c5c999f/android/app/src/main/java/net/prototux/lapin/car/TalkScreen.kt). Stock Google host's Talk vs separate AARE voice-button handoff | Concrete CAL mic/lifecycle/template refresh design. It wires a self-hosted server; Actwire already runs ASR on-device. Independently verify focus/cancel/privacy; don't inherit its unrelated open-ended tools |
| [PokeClaw](https://github.com/agents-io/PokeClaw/tree/c9803b04eb15606df460c2eba1e5f2f364325b53) | Phone accessibility/LLM; chat voice via speech recognizer intent. No CAL service or VoiceInteractionService found in inspected Android app source | Phone agent reference, not a car projection stack |
| [Rosy Assistant](https://github.com/ShubhamMadaye/Rosy-Assistant-/tree/5314845bc5906c7ee08d42103b11d669e6ad7fdb/app/src/main) | Actual manifest-defined VoiceInteractionService/session service and phone assist orb | Useful phone role concept; no car proof and no root LICENSE at inspected revision, so do not copy it. Follow official APIs |
| [BloodASR](https://github.com/SaddexRnx/BloodASR) | Android bridge and local shared decoder, already pinned | Reuse existing Actwire JNI/native inference |
| [Awesome Blood rbobillot](https://github.com/rbobillot/awesome-blood), [neiii](https://github.com/neiii/awesome-blood), [ExtraBinoss](https://github.com/ExtraBinoss/awesome-blood) | Searched accessible catalog pages; no Android Auto entry found; third catalog includes external site | No verified Blood-native CAL/AA projection donor. Thin Kotlin/AndroidX boundary remains best; not exhaustive |

[HomeCar upstream issue](https://github.com/RenanEspinar/HomeCar/issues/9) documents a launcher-validation failure even after installation; maintainer proposes standard templating as redesign. This is evidence that unsupported projection/WebView techniques are fragile, not a solution we will reproduce.

### Independent hosts are real but separate

- [AARE](https://github.com/prototux/AARE) GPL-3.0 at 9a82bb056faf87413f98d423982bdc592669ccd6 implements phone-side alternative projection and a template host. Author-reported compatibility: 78 cars tried, 32 functioning, 24 with issues, 22 failing. Some factory units require specific credentials. No extraction, impersonation or privileged modification in our plan; evaluate only on a legitimately compatible receiver/own development host.
- [AARE CarRuntime](https://github.com/prototux/AARE/blob/9a82bb056faf87413f98d423982bdc592669ccd6/app/src/main/java/net/prototux/aare/host/CarRuntime.kt) source routes its own steering/button action to a selected car-aware app or phone assistant. It can send a car voice-command intent to a cooperating app; the standard phone assistant launch can be subject to background restrictions. Do not adopt its optional privileged paths.
- [Lapin HostTools](https://github.com/prototux/lapin/blob/4c98a785f12625b71be8615fd3a7db8c9c5c999f/android/app/src/main/java/net/prototux/lapin/car/HostTools.kt) and [AARE CarControlProvider](https://github.com/prototux/AARE/blob/9a82bb056faf87413f98d423982bdc592669ccd6/app/src/main/java/net/prototux/aare/host/CarControlProvider.kt) implement actual host-published capability discovery/invocation. Provider checks selected assistant caller and active runtime. Good architecture reference for a separately authorised host adapter; not stock Google AA APIs. Begin read-only status capability on own development hardware; don't inherit unrestricted controls or private data tools.
- [Gearslip](https://github.com/twinksoftware/gearslip) AGPL-3.0: upstream claims direct USB/wireless projection as well as native Android launcher/tablet mode and CAL host. [Building apps](https://github.com/twinksoftware/Gearslip/blob/main/docs/BUILDING_APPS.md) documents CAL and separate SDK. Some receivers require credentials; author compatibility reports are not independent tests. Use only legitimate compatible host, no root, bypass or credential substitution experiment.
- [AutoMobile's Car App observation](https://github.com/auto-mobile-oss/auto-mobile/blob/main/docs/how-it-works/plat/android/car-app-templates.md) records a cooperating app's own template stack in debug builds. Useful optional test infrastructure for **our** own templates, not inspection or injection into foreign car apps. First use the official [Car App testing library](https://developer.android.com/training/cars/apps/library/test-library).

## 6. Development test setup (DHU)

[Desktop Head Unit guide](https://developer.android.com/training/cars/testing/dhu), [car testing](https://developer.android.com/training/cars/testing), [official codelab](https://developer.android.com/codelabs/car-app-library-fundamentals). SDK Manager → SDK Tools installs Android Auto Desktop Head Unit; tool lives under SDK extras/google/auto. Runs on Mac/Windows/Linux. DHU emulates the receiver; actual phone runs Android Auto. Enable ordinary developer options and AA developer mode on own test phone; accept its USB debugging prompt and AA setup manually. Official guide notes Android 10+ needs initial Play Store sign-in and current Auto app for DHU; user completes those steps if needed.

Supported official connection modes:

- AOA USB: launch `./desktop-head-unit --usb`, consult installed tool's help. No need for real car.
- ADB tunnel: while disconnected from vehicle, use phone's AA developer menu to start head-unit server; connect USB to Mac and verify adb devices. Official command: `adb -s <phone-serial> forward tcp:5277 tcp:5277`, then run `./desktop-head-unit` from SDK tool directory. Stop DHU/server and remove forward afterwards. This is isolated development setup, not the read-only parked probe.

DHU can simulate rotary/touch/day/night, audio/video focus loss, microphone rejection, synthetic sensors and motion restrictions. Its mic begin command models steering PTT with computer mic; mic play accepts a known test WAV. Use harmless own voice or synthetic fixture only inside DHU. Verify which assistant opens, then test separate Talk action in own eligible template. Simulate moving/parked in DHU *to verify restrictions remain effective*, never to defeat them on a car.

**Real vehicle installation gate:** official testing page says trust source, e.g. Play, is required. Internal App Sharing/Internal Testing allow private distribution without a full public review; these remain user choices. Android Auto developer unknown-sources option applies to media, messaging notifications and parked apps, **not CAL**. Sideloading a genuine CAL app can be enough for DHU development but not stock physical host. If Lochy declines trusted distribution, finish DHU and phone-only tests, report stock physical CAL deployment blocked. No installer manipulation, category spoofing or validation bypass.

## 7. Parked vehicle experiment matrix

Physical tests only safely stationary with parking brake, suitable location, no driver distraction, no real contact/message/audio data, no sensitive location or safety/vehicle actuators. Restore original role and disconnect/disable debug tooling when done.

Run the [project's read-only car-probe.sh](../tools/car-probe.sh) before and after (own authorised device), collecting coarse OS/model/app versions and assistant role/component and optional own logs. Example, from the repo:

```sh
tools/car-probe.sh phone-alone
tools/car-probe.sh connected-parked
tools/car-probe.sh after-voice-button --actwire-log
```

The files stay under ignored `build/car-probe/` (or `CAR_PROBE_DIR`), with manual head-unit/recipient/audio-route notes. Review and redact before sharing; the optional log is filtered to the Actwire process, not guaranteed free of sensitive details. `tools/test-car-probe.sh` passes a local synthetic ADB fixture, command filtering and offline/invalid-input tests; no real device connection was tested. See [ADB](https://developer.android.com/tools/adb), [logcat](https://developer.android.com/tools/logcat), [dumpsys](https://developer.android.com/tools/dumpsys). Avoid full bugreport or raw log dumps. If future Actwire diagnostic tags are added, filter those only, e.g. adb logcat -s ActwireCar:I ActwireAssist:I '*:S'. These tags aren't promised today. Wired AA may occupy USB; if a separate authorised debug route is unavailable, manual observations are enough. Do not alter role/settings through shell.

| Test | Parked procedure | Pass / observation |
|---|---|---|
| A0 baseline | Identify vehicle make/model/year, receiver type, phone OS/AA versions, USB/wireless, original assistant; compare normal short/long voice press | Which UI appears: Google, native vehicle or phone via Bluetooth, or none |
| A1 phone role | Select optional diagnostic Actwire role through system chooser; normal phone assist gesture without car | Role available/selected, own session event timestamp, no automatic click |
| A2 DHU trigger | Connect stock AA to DHU, use its mic/steering simulation, compare recipient and A1 diagnostic callbacks | Receiver and session flags only; Google remains if no custom callback |
| A3 real parked PTT | Repeat short and manufacturer-documented normal long press while safely parked, with chosen phone role | Record recipient; if no Actwire session, stop testing generic replacement on that stack. Callback ≠ car mic proof |
| A4 audio | Eligible CAL screen Talk, grant mic parked, use harmless phrase | Host API, audio focus grant, frame count, decode time, actual indicator and correct final. No stored/logged utterance/PCM |
| A5 interruption | Deny mic, reject in DHU, dismiss, leave app, disconnect, lose focus | Mic/focus released, stale epoch discarded, no queued action |
| A6 template | Mock light grid, touch/rotary/back/day-night, host limits/template refreshes | Readable, quick response, correct loading/status, no arbitrary overlay |
| A7 command gate | Mock proposal and cancel, expire, change device state before confirmation | No partial/stale/canceled execution, unknown result not called success |
| A8 safe real endpoint | After mock proof, one explicitly configured non-sensitive light/status and deliberate on/off confirmation | Actual backend response and fresh state; no door/security/vehicle actions or replay |
| A9 restore | Restore selected assistant, stop listener/dev server, disconnect | Original normal behavior and no active capture |

Capture metadata only: phase, timestamp, source enum (phone/car template/unknown), role-held, connection type, host API, permission/focus result, own lifecycle, frame count, decode time/end reason. No raw screens, audio, transcripts, location, contacts, credentials, messages or assist structures. Keep local; redact before sharing. Negative results are valid findings.

## 8. Implementation map and next vertical slice

Current repo: apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt owns phone overlay/AudioRecord; LocalAsr.kt verifies/prepares model and serializes workers; Transcript merges decoder deltas; Native.kt exposes listener/ASR through JNI. No car service or role integration implemented. Existing build.sh assembles Android package without Gradle; CAL's AAR dependencies favor a small separate Gradle module/flavor, preserving the current phone build.

Proposed structure (not yet implemented):

```
apps/android/          existing handset APK
apps/android-assist/   optional default-assistant role/session diagnostic flavor
apps/android-car/      separate CAL projected module, optional later AAOS target
  CarAppService / Session
  HomeLightsScreen     genuine IoT template / host validation
  CarMicSource         audio focus / host mic / PCM adapter
  CarConnectionState   own app connection + lifecycle
  LocalDeviceGateway   mock then one paired Wallfish/HA light
pkg/core/              shared Blood listener/inference and decision logic
  car_intent.blood     new bounded semantic status/light action matcher
tools/build-asr.sh     reuse pinned offline ASR build
```

Use a CaptureInput boundary: one producer (phone AudioRecord, CarAudioRecord, debug fixture), one serialized ASR worker. Keep source/epoch explicit. Do not route car transcripts into current phone Accessibility click matcher. New car matcher accepts read-only status or one exact approved home-light action; unknown, duplicate or unsupported intents abstain. A confirmation must validate current capability, target ID/state and session. No automation from partials, unknown/expired/disconnected sources, or screen actions outside Actwire's template.

| Milestone | Deliverable | Gate |
|---|---|---|
| P0 | Phone default assistant diagnostic: role/session, explicit entry, event-only status | Phone gesture callback; DHU + parked test determine whether stock car trigger works. If not, B0 still proceeds |
| B0 | Real IoT CAL template, trusted host validator, mock data, explicit parked setup | Official Screen test + visible DHU host |
| B1 | Talk button, CarAudioRecord, audio focus, runtime permission, bounded local BloodASR, static final status | Actual speech in DHU; cancellation releases capture/focus; no cloud |
| B2 | Semantic read-only status and mock light proposal; explicit confirm, fresh target, session expiry | No action from partials, cancel, ambiguity, permission refusal/disconnect; backend verifies real state |
| B3 | Stock real-car validation only after supported test distribution authorised | Parked Talk and car microphone/lifecycle test with recorded evidence |
| X | Isolated alternate host investigation only on own/legitimately compatible equipment | Read-only explicit host capability; no bypass or unrestricted controls |

One surface, one session, one bounded confirmed intent. Do not gate the project on replacing stock steering-button invocation: implement sustainable local voice and report which actual triggers worked.
