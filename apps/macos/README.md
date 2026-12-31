# Actwire macOS — local speech POC

Actwire uses Blood 0.0.28 and the native Blood UI package (AppKit, Carbon and Metal), with a thin Objective-C bridge for AVFoundation microphone capture and thread-safe delivery of PCM to the shared, **pure-Blood BloodASR** engine. The bundled English TinyASR model is checksum verified by the build; no Apple Speech recognition service, web API or cloud inference is required.

## Build and run (Apple Silicon macOS)

Install Xcode Command Line Tools and Blood 0.0.28. From the repository root:

```sh
sh apps/macos/build.sh
open dist/macos/Actwire.app
```

The first build fetches the pinned BloodASR source and approximately 29 MiB English model. The script compiles and packages the BloodASR dylib/model and ad-hoc signs the local agent app. No paid Apple Developer membership is required. **Launch the packaged .app** rather than running an unbundled `blood run`: the bundle supplies the microphone consent description and model assets.

A brief “Actwire ready” indicator appears at the top of the pointer's display.

- **Control+Option+Space** starts a session; allow macOS microphone access on first use. The first session prepares the local model before opening the mic.
- Once capture starts, the HUD says **Listening · BloodASR**. Its waveform reacts to actual input peak and the latest recognised speech appears beneath. Interim wording can change as the recognizer revises hypotheses.
- Press the same shortcut or click the HUD to **Stop**; the app ends capture, flushes recognition and shows the final transcript's recent text for 12 seconds. Automatic stop after roughly two minutes prevents indefinite takes.
- While preparing the model or finishing a take, the shortcut/HUD cancels. **Control+Option+Shift+Space** quits, stopping capture and releasing the decoder session.
- If permission is denied, enable Actwire under System Settings → Privacy & Security → Microphone, then retry.

If Control+Option+Space conflicts with VoiceOver or another app, select the alternative Control+Shift+F8 trigger using direct bundled launch:

```sh
ACTWIRE_HOTKEY=f8 ./dist/macos/Actwire.app/Contents/MacOS/Actwire
```

The Carbon shortcut is explicit OS registration, not keyboard monitoring. No Accessibility or Screen Recording permissions are needed for the current POC.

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

No AX actions, screenshots, LLM or computer-use agent yet. Those remain separate later stages; prefer public Apple platform APIs rather than undocumented click mechanisms.
