# macOS POC

Actwire's macOS overlay uses **Blood v0.0.28** and the official Blood native `ui` package. No custom Objective-C, C, Swift, Electron or external rendering runtime is added. Upstream's Apple adapter uses AppKit, Carbon hotkeys and native Metal. For a 320 × 64 pt HUD, adding a separate Metal 4 pipeline or Vulkan/MoltenVK would be needless complexity.

## Build and run (Apple Silicon macOS)

Install the Xcode Command Line Tools and Blood 0.0.28. The workspace pins the toolchain and dependencies.

From the repository root:

```sh
sh apps/macos/build.sh
open dist/macos/Actwire.app
```

The script produces an ad-hoc signed local `.app` under `dist/macos`. It has no Dock icon (agent application); no Apple Developer membership or notarisation is used for this personal POC.

Development directly from a Terminal:

```sh
blood run actwire.macos.main
```

A brief "Actwire ready" HUD appears near the top centre of the display containing the pointer and hides after 1.6 seconds. Press **Control+Option+Space** from anywhere to toggle a listening-indicator **preview**. The preview shows a red droplet and pulsing waveform in a translucent dark HUD without taking keyboard focus. Click the HUD or use the same shortcut to stop. **Control+Option+Shift+Space** quits. With the development launch, Control+C also terminates it.

If Control+Option+Space conflicts with VoiceOver or another global shortcut, use the alternative Control+Shift+F8 profile:

```sh
ACTWIRE_HOTKEY=f8 blood run actwire.macos.main
# Packaged app (launch directly to preserve environment):
ACTWIRE_HOTKEY=f8 ./dist/macos/Actwire.app/Contents/MacOS/Actwire
```

The app reports a hotkey registration failure and exits rather than sitting in the background unreachable. The alternative trigger deliberately avoids Inkfish's Option+Space and Dropfish's Control+backtick. The startup notice and listening-preview animation are rate-limited; once idle/hidden the app blocks on the native event queue rather than polling at frame rate.

## Current scope

- Working implementation of the native window host, global shortcut, shared Blood listener state, display-relative HUD, stop and quit paths.
- **Preview only:** macOS does not yet request the microphone permission or open the microphone. It is explicitly labelled "Listening preview / No microphone capture". The common capture-state API must report Listening only once a real platform capture starts.
- No transcription engine, LLM, accessibility control, screenshotting or agent/MCP listener is wired into this app yet.
- No permissions are granted automatically. The current hotkey mechanism is Carbon's explicit native registration, not keyboard monitoring. Future mic, Accessibility and Screen Recording access must go through normal macOS consent flows.
- Future capture: use Apple AVFoundation/AudioToolbox or a narrow native bridge, feed PCM into the shared Blood ASR engine, release capture on Stop/quit, and make the indicator reflect actual microphone state.
- Future computer-use integration: [blood-computer-use](https://github.com/robzilla1738/blood-computer-use) is a reference for semantic UI observations and action execution. Prefer Apple's public Accessibility and capture APIs; do not rely on undocumented background-click functions for correctness.
- [bloody-metal](https://github.com/poise52/bloody-metal) is relevant later for custom GPU rendering/compute experiments on macOS 26+, not required to render this tiny icon.

## Verification

Portable source verification on Linux:

```sh
blood check apps/macos
blood test apps/macos --engine vm
blood lint apps/macos
```

Runtime smoke tests on the actual Mac (not run in the Linux research environment):

1. Build and open the app; the ready HUD disappears.
2. Switch to a different app; use the global shortcut and check the HUD appears at the pointer display's top centre without stealing focus.
3. Verify red pulse/waveform animation and clear preview-only label. Click anywhere in the HUD to stop, or use the shortcut again.
4. Repeat on another monitor and another Space. Check it remains non-activating over a full-screen app.
5. Leave hidden for 60 seconds; verify negligible CPU/GPU use with Activity Monitor.
6. Try the alternate trigger and quit shortcut. Relaunch and ensure the shortcuts were released.
7. On VoiceOver and high-contrast settings, verify the interaction and label; accessibility timing for the rendered preview is still a test gate.
