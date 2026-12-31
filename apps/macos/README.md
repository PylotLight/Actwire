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
- Once capture starts, the HUD says **Listening · BloodASR**. Its waveform reacts to actual input peak and the latest recognised speech appears beneath. Interim wording can change as the recognizer revises hypotheses.
- Press the same shortcut or click the HUD to **Stop**; the app ends capture, flushes recognition and shows the final transcript's recent text for 12 seconds. Automatic stop after roughly two minutes prevents indefinite takes.
- While preparing the model or finishing a take, the shortcut/HUD cancels. **Control+Option+Shift+Space** quits, stopping capture and releasing the decoder session.
- If permission is denied, enable Actwire under System Settings → Privacy & Security → Microphone, then retry.

If Control+Option+Space conflicts with VoiceOver or another app, select the alternative Control+Shift+F8 trigger using direct bundled launch:

```sh
ACTWIRE_HOTKEY=f8 ./dist/macos/Actwire.app/Contents/MacOS/Actwire
```

The Carbon shortcut is explicit OS registration, not keyboard monitoring. Dictation needs microphone access only; Accessibility is optional for confirmed voice clicks. No Screen Recording permission is required.

## Pipeline

```
Blood HUD / global hotkey
         |
         v
AVFoundation (explicit mic permission)
         | 16 kHz mono signed PCM, verified per buffer
         v
bounded in-memory queue --> dedicated native worker thread
                              | 500 ms minimum live chunks
                              v
                            BloodASR dylib
                              | committed words + revisable tail
                              v
                        latest transcript snapshot
                              |
                        Blood HUD (30 Hz while active)
```

BloodASR is built from a pinned upstream source commit and loads locally via a named dylib. Its model preparation, decoder state and inference run on a single worker thread with registered Blood runtime thread lifecycle (not the UI event thread). Capture callbacks copy only bounded PCM; the worker accumulates the donor's word deltas and interim hypotheses. If the input stalls, overflows, produces unexpected PCM, or recognition traps, the app stops and reports a failure instead of continuing indefinitely.

The prepared model is cached beneath `~/Library/Application Support/Actwire/Models/`. Audio and transcript content are in RAM only; no transcript or recording file, microphone upload, command execution, clipboard injection, or background always-on listening is added. The HUD shows the most recent up to 136 UTF-8 bytes so long utterances remain readable; it is not a persistent transcription editor. Hidden idle blocks on the native event queue rather than polling at frame rate.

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
2. Speak a sentence slowly. Check the waveform actually reacts, interim text changes as speech arrives, and final text appears after Stop.
3. Stop a second take immediately; test silence, permission denial, microphone removal and cancellation during initial model setup.
4. Repeat after rebuilding and on another monitor/Space. Confirm macOS's microphone indicator extinguishes after stopping or quitting.
5. Disable networking and start another take: recognition should still work. Check idle CPU/GPU after hiding.

## Test that voice actually performs an action

There are two small, real action paths now:

1. **No Accessibility permission needed:** say `Open Calculator`, stop the take, then confirm the proposal. The Mac launches Calculator via the public workspace API. Also supported: `Open Text Edit`, `Open Finder`, `Open Notes`, `Open Preview`, and `Open Command Test`. These are a finite list of typed local launch intents, not shell commands. No arbitrary executable, path or URL is accepted.
2. **Accessibility test:** choose **Open Command Test** in the Actwire droplet menu. The packaged fixture is a separate native AppKit application, with real buttons `Next`, `Previous`, and `Show status`. It starts at Step 0. With the fixture foreground, say `Click Next`, stop, view the proposal and confirm. The counter should change to Step 1 and show `Next received`; repeat or say `Press Previous`. This is an observable app-side postcondition for the test, not merely an AX return code. The fixture has no external effects or special permissions.

If the menu version/source commit is stale, quit the previous agent, pull main and rebuild. Voice that is not a recognized command is transcribed normally; it cannot act. Browser, credential and recognized protected apps remain excluded for AX clicks in this early version. Test the command fixture first rather than a browser.

## Menu bar and Accessibility setup (M2)

The droplet menu bar item provides Start/Stop Listening, Set Up Voice Control, Confirm/Cancel Proposal, and Quit Actwire. It posts menu events to the existing native Blood event queue; idle does not need a new polling timer. The global shortcuts still work. If the main shortcut cannot register, the menu is a usable fallback.

**One-click setup:** The first launch without Accessibility permission shows a short, optional HUD cue. Click **Enable** in that HUD, or select **Set Up Voice Control…** from the droplet menu whenever convenient. Actwire makes exactly one standard macOS permission request and attempts to open the appropriate Accessibility settings pane. If macOS rejects the pane link, it opens System Settings instead. The user's permission grant is still required:

1. In **System Settings → Privacy & Security → Accessibility**, enable Actwire. If it is not listed, use the add (+) button and select the packaged `dist/macos/Actwire.app`. Authenticate if macOS requests it. Return to your intended app once enabled.

The HUD shows “Waiting for Accessibility permission” and checks the trust status twice per second for up to 90 seconds. **Settings** opens the pane again without asking for permission again; **Later** dismisses setup. A positive status shows “Voice control ready”; if the check expires, Actwire says “Voice control not enabled” rather than assuming you denied it. If you already enabled it but the running app is still untrusted, quit and reopen Actwire. Opening the menu also refreshes status.

You can always dictate without Accessibility. A recognised final command while not authorised offers the same setup HUD; it does not prompt by itself, retain a command for later, or replay it after granting access. Only a new command spoken after setup can propose an action. No TCC edits, automatic grants, or automatic permission prompts are used.

For permissions that are requested again after a rebuild, see [stable signing and permission troubleshooting](../../docs/PERMISSIONS.md).

Apple documents the [asynchronous Accessibility trust request](https://developer.apple.com/documentation/applicationservices/1459186-axisprocesstrustedwithoptions) and the [manual Accessibility permission flow](https://support.apple.com/guide/mac-help/allow-accessibility-apps-to-access-your-mac-mh43185/mac). The deep-link URL is best-effort, not a guaranteed Apple API.

2. Foreground a simple ordinary app such as Calculator. Before speaking, identify an accessible control's exact name (e.g. “7”).
3. Start listening, say **click 7**, and stop. The shared deterministic Blood matcher only understands `click / tap / press <exact control label>`. Partials never create a proposal or trigger actions.
4. If exactly one eligible control matches, the HUD displays the exact action and app, with separate Confirm and Cancel buttons. Confirm using the labelled HUD button, the menu's full-labelled Confirm item, or **Control+Option+Return**. The usual listening shortcut cancels a pending proposal. A proposal expires after 20 seconds. Confirmation must be a fresh event after the HUD was shown.
5. On confirmation the app snapshots the same foreground app and window again, reruns the exact matcher, verifies the retained original AX element is still the same identity with the same role/name, checks it is still enabled and geometrically visible, then invokes public `AXUIElementPerformAction(..., kAXPressAction)`. It reports the AXPress delivery result only, not whether the app accomplished the user's goal.

The first implementation is deliberately narrow. It does not use screen coordinates to click; geometry is only a conservative visibility filter for the focused standard window. It does not read values, type text, inspect other apps, issue keyboard events, open URLs, run commands, or interact with dialogs or secure fields. Protected/system apps, browser/communication/financial/commerce/terminal apps, risky action labels, modal/secure windows, changed foreground identity and incomplete/oversized trees are rejected. AX implementations differ: unavailable or incomplete trees abstain, and obscure/occluded custom controls may not be detectable. No UI action or external communication is performed without a separate confirmation.

**Mac smoke checklist:** verify the menu opens even with the HUD hidden; start/stop/quit from it; first-launch cue must not show a system prompt before Enable; test accepted, denied, deferred, expired and previously granted setup (including Settings reopening without a second prompt); try a blocked command, enable Accessibility, and confirm nothing replays; test a simple Calculator command and cancel/expiry; test same-label duplicates, disabled and offscreen controls, foreground/window switch, a secure/system dialog, and a control removed between proposal and confirmation. Confirm no AXPress is sent for partial speech, stale commands, or mismatches. Finally confirm the normal app action manually after AXPress reports delivered. Apple SDK compilation and all real AX behavior remain on-device test gates; the portable tests do not assert Mac runtime success.

No screenshots, generative planner or multi-command agent yet.
