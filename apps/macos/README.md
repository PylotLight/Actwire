# Actwire macOS — local speech and command POC

Actwire uses Blood 0.0.28 and the native Blood UI package (AppKit, Carbon and Metal), with a thin Objective-C bridge for AVFoundation microphone capture and thread-safe delivery of PCM to the shared, **pure-Blood BloodASR** engine. The bundled English TinyASR model is checksum verified by the build; no Apple Speech recognition service, web API or cloud inference is required.

## Build and run (Apple Silicon macOS)

Install Xcode Command Line Tools and Blood 0.0.28. From the repository root:

```sh
sh apps/macos/build.sh
open dist/macos/Actwire.app
```

The first build fetches the pinned BloodASR source and approximately 29 MiB English model. The script compiles and packages the BloodASR dylib/model and ad-hoc signs the local agent app. No paid Apple Developer membership is required. **Launch the packaged .app** rather than running an unbundled `blood run`: the bundle supplies the microphone consent description and model assets.

A brief “Actwire ready” indicator appears at the top of the pointer’s display, and a droplet appears in the menu bar. The menu displays the app version and source commit, so you can tell whether the currently running agent is the one you just rebuilt. Quit the previous agent before running the updated bundle.

- **Control+Option+Space** starts a session; allow macOS microphone access on first use. The first session prepares the local model before opening the mic.
- Once capture starts, the HUD says **Listening · ready for command**. Its waveform reacts to actual input peak and the latest recognised speech appears beneath. Interim wording can change as the recognizer revises hypotheses.
- Pause naturally after a short command; the Silero neural VAD detects the endpoint and finalizes automatically. The decoder stays loaded. Press the same shortcut, use **Stop**, or say `Stop listening` to end the session. A manual Stop cancels, rather than executing an incomplete phrase. A roughly ten-minute capture limit bounds a live session.
- While preparing the model or finishing a take, the shortcut/HUD cancels. **Control+Option+Shift+Space** quits, stopping capture and releasing the decoder session.
- If permission is denied, enable Actwire under System Settings → Privacy & Security → Microphone, then retry.

If Control+Option+Space conflicts with VoiceOver or another app, select the alternative Control+Shift+F8 trigger using direct bundled launch:

```sh
ACTWIRE_HOTKEY=f8 ./dist/macos/Actwire.app/Contents/MacOS/Actwire
```

The Carbon shortcut is explicit OS registration, not keyboard monitoring. Speech and known app launches need microphone access only; Accessibility is required for semantic UI clicks. No Screen Recording permission is required.

## Pipeline

```
Blood HUD / global hotkey
         |
         v
AVFoundation (explicit mic permission)
         | 16 kHz mono signed PCM, verified per buffer
         v
bounded in-memory queue --> dedicated native worker thread
                              | 512-sample neural VAD frames; ~200 ms ASR chunks
                              v
                            BloodASR dylib
                              | committed words + revisable tail
                              v
                        automatic endpoint → final text → exact decision
                              |
                        Blood HUD (30 Hz while active)
```

BloodASR is built from a pinned upstream source commit and loads locally via a named dylib. Its model preparation, decoder state and inference run on a single worker thread with registered Blood runtime thread lifecycle (not the UI event thread). Capture callbacks copy only bounded PCM; the worker accumulates the donor's word deltas and interim hypotheses. If the input stalls, overflows, produces unexpected PCM, or recognition traps, the app stops and reports a failure instead of continuing indefinitely.

The prepared model is cached beneath `~/Library/Application Support/Actwire/Models/`. Audio and transcript content are in RAM only; no transcript or recording file, microphone upload, shell execution, clipboard injection, or background always-on listening is added. The HUD shows the most recent up to 136 UTF-8 bytes so long utterances remain readable; it is not a persistent transcription editor. Hidden idle blocks on the native event queue rather than polling at frame rate.

## Verification

Portable source checks and target IR generation:

```sh
blood check apps/macos
blood test apps/macos --engine vm
blood lint apps/macos
blood build actwire.macos.main --release --emit ir --target macos-arm64 -o /tmp/actwire-mac-ir
```

Actual Apple SDK linking, consent flow, microphone capture and live inference in the bundled UI require an Apple Silicon Mac. Verify:

1. Launch the .app and trigger from another app. Verify the first prompt, successful model startup and no focus theft.
2. Speak a sentence slowly. Check the waveform actually reacts, interim text changes as speech arrives, and a short pause finalizes the phrase automatically and returns to listening.
3. Stop a second take immediately; test silence, permission denial, microphone removal and cancellation during initial model setup.
4. Repeat after rebuilding and on another monitor/Space. Confirm macOS's microphone indicator extinguishes after stopping or quitting.
5. Disable networking and start another take: recognition should still work. Check idle CPU/GPU after hiding.

## Test that voice actually performs an action

See [live voice control](../../docs/LIVE_VOICE.md) for the current behavior and test plan.

1. **No Accessibility permission needed:** say `Open Calculator` and pause. The typed launch uses a finite list of known local app bundles. Other examples: `Open Text Edit`, `Open Finder`, `Open Notes`, `Open Preview`, `Open Command Test`.
2. **Accessibility test:** choose **Open Command Test** in the droplet menu, start listening, say `Click Next`, pause. The actual counter should increment independently of AX's return status. Repeat `Click Previous` without stopping.
3. **Queue test:** say `Click Next, click Next, click Next, click Next` (or `Click Next four times`) with the fixture foreground. At most four fixture steps are accepted; each fresh target is outlined and its receipt checked before continuing.

If the menu version/source commit is stale, quit the previous agent, pull main and rebuild. Voice that is not a recognized command is transcribed normally; it cannot act. Browser AX support now exposes eligible native and webpage controls. Credential and recognized protected apps remain excluded. Start with Command Test, then use the [local browser test page](../../docs/fixtures/browser-controls.html) and [control hints](../../docs/CONTROL_HINTS.md).

## Menu bar and Accessibility setup (M2)

The droplet menu bar item provides Start/Stop Listening, Set Up Voice Control, Confirm/Cancel Proposal, and Quit Actwire. It posts menu events to the existing native Blood event queue; idle does not need a new polling timer. The global shortcuts still work. If the main shortcut cannot register, the menu is a usable fallback.

**One-click setup:** The first launch without Accessibility permission shows a short, optional HUD cue. Click **Enable** in that HUD, or select **Set Up Voice Control…** from the droplet menu whenever convenient. Actwire makes exactly one standard macOS permission request and attempts to open the appropriate Accessibility settings pane. If macOS rejects the pane link, it opens System Settings instead. The user's permission grant is still required:

1. In **System Settings → Privacy & Security → Accessibility**, enable Actwire. If it is not listed, use the add (+) button and select the packaged `dist/macos/Actwire.app`. Authenticate if macOS requests it. Return to your intended app once enabled.

The HUD shows “Waiting for Accessibility permission” and checks the trust status twice per second for up to 90 seconds. **Settings** opens the pane again without asking for permission again; **Later** dismisses setup. A positive status shows “Voice control ready”; if the check expires, Actwire says “Voice control not enabled” rather than assuming you denied it. If you already enabled it but the running app is still untrusted, quit and reopen Actwire. Opening the menu also refreshes status.

You can always dictate without Accessibility. A recognised final command while not authorised offers the same setup HUD; it does not prompt by itself, retain a command for later, or replay it after granting access. Only a new command spoken after setup can propose an action. No TCC edits, automatic grants, or automatic permission prompts are used.

For permissions that are requested again after a rebuild, see [stable signing and permission troubleshooting](../../docs/PERMISSIONS.md).

Apple documents the [asynchronous Accessibility trust request](https://developer.apple.com/documentation/applicationservices/1459186-axisprocesstrustedwithoptions) and the [manual Accessibility permission flow](https://support.apple.com/guide/mac-help/allow-accessibility-apps-to-access-your-mac-mh43185/mac). The deep-link URL is best-effort, not a guaranteed Apple API.

To test other eligible controls, speak their exact label. The HUD shows a proposal unless the action is in the small direct-dispatch allowlist. Confirm with the HUD, menu or Control+Option+Return; the global listen shortcut cancels and stops. A proposal expires after 20 seconds. Re-observe the same foreground process, window and exact target before any semantic activation.

**Device qualification:** verify start/stop, permission setup without replay, missing/duplicate labels, disabled/offscreen controls, foreground/window change, secure dialogs, queue cancellation, target outline and actual fixture receipts. No coordinate actions, protected apps, arbitrary commands or sensitive interactions. Apple SDK linking and all new native Mac behavior are on-device test gates.

See [live voice control](../../docs/LIVE_VOICE.md) and [control hints](../../docs/CONTROL_HINTS.md).

### Semantic suggestions

When a final `click`, `tap`, or `press` request has no literal match in a complete, eligible control snapshot, Actwire can suggest a unique match from a small local token/alias ranker. For example, `Click the gear icon` can propose a control labelled **Settings** or **Preferences**, and `Click summary` can propose **Toggle summary**. It displays the actual label and app name and outlines the target. This is a deterministic first stage, not a trained model, and does not infer unlabelled visual icons. Ambiguous suggestions fall back to numbered controls.

Suggestions always require explicit confirmation, even if the chosen button would otherwise qualify for direct dispatch. Confirmation repeats the same ranker against a fresh complete tree and compares the original element, role, label and focused window before issuing AXPress. Exact labels, typed browser navigation, explicit numbers and receipt-gated fixture queues retain their prior behavior. While processing the final phrase, the HUD displays a wait state; speak again when the listening state returns. No streaming partial acts.
