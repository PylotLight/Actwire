# Actwire: platform-neutral voice and action engine

Status: original architecture and milestone baseline, 31 December 2026; Android has progressed since M2 and now pins **Blood 0.0.29**. See the [product README](../README.md) for shipping behavior and the [Android native architecture and performance roadmap](ANDROID_NATIVE_PERFORMANCE.md) for the 1 January 2027 v0.0.19 source audit, framework decision, measured build comparison and next implementation gates. Mac remains a separate PoC. Personal sideloaded app and native Mac utility, not a store release. Neither device runtime is certified until its manual smoke test.

## Product

Actwire is a quick local control layer rather than an LLM chat UI. Trigger a small, non-activating listening indicator from a global shortcut or Android control. Show the same idle/request/listening/processing/failure vocabulary on both platforms. Stop is always available. No account or network is needed for recognition once the English model is bundled.

```mermaid
flowchart TB
  MAC[macOS hotkey / menu bar] --> CORE[Blood session core]
  AND[Android activity / explicit overlay] --> CORE
  CAR[Future Android Auto microphone adapter] -.-> CORE
  CORE --> CAP[Native capture adapters]
  CAP --> ASR[BloodASR streaming + VAD]
  ASR --> COMMAND[Command grammar and action ranker]
  COMMAND --> |unambiguous| ACTION[Typed proposal]
  COMMAND --> |harder request| DEC[Optional d1 / generative planner]
  DEC --> ACTION
  ACTION --> GATE[Permission, confirmation, current UI generation]
  GATE --> MACAX[Apple AX / intents]
  GATE --> ANDAX[Android AX / intents]
  MACAX --> OBSERVE[Observe resulting state]
  ANDAX --> OBSERVE
  OBSERVE --> CORE
```

The diagram includes both implemented M0–M2 layers and future milestones. The actual shared core is `pkg/core`, platform shells own OS lifecycle and capture, and the common BloodASR engine is built by `tools/build-asr.sh`. M2 uses the pure Blood exact-label command matcher; no generative/learned decision backend or generic action tool is enabled.

### Session contract

`Listener.request()` produces a new epoch and Requesting state. A host may report actual mic capture started for this epoch, transitioning to Listening. Permission denial, interrupted startup or stop must not be reported as Listening. Stop releases native capture (host responsibility), then reports Processing or Idle; preview is a distinct state and never opens a microphone. Late callbacks with older epoch are rejected. Host UI should serialize calls on its event loop; use bounded queues for worker events. Idle has no periodic rendering. All persistent microphone activation is explicit; no always-on audio logger. Audio is transient, consumed by local ASR, never retained. See [M1 speech contract](ASR.md).

### Shared repository boundaries

- `pkg/core/` : deterministic state, session epochs, animation phase; no OS or FFI.
- `apps/macos/` : Apple ARM64 shell, window and global shortcut, native capture. AppKit menu-bar and public AXUIElement / NSWorkspace adapter; ScreenCaptureKit remains future. Prefer direct AX actions, only use CGEvent fallback with foreground/user approval as needed. Avoid relying on undocumented private APIs.
- `apps/android/` : ARM64 APK, Blood native surface with Vulkan where practical; Kotlin Android host for Activity, Service, notification and overlay lifecycle, microphone, and AccessibilityService. The [speech window](../pkg/core/speech.blood) and [spoken ranking](../pkg/core/spoken.blood) now run in Blood. Kotlin retains Unicode normalization, workflow coordination and some command grammar. Native C/JNI binds the ABI; use Blood for state/ui/inference. Upstream BloodView has its own Java/C host code. Avoid new handwritten Java; generated DEX adapters (Bone Native) may be evaluated after parity, not required for the POC. System permissions are never bypassed. The NDK and Java runtime are platform plumbing, not an excuse for non-Blood application logic.
- Future `pkg/screen/` : normalized app/window/node observations, semantic labels, roles, bounds, enabled state and generational references. Sensitive/protected fields redacted. No full-screen polling.
- `pkg/core/decision.blood`: typed single-click grammar and exact unique-candidate selection with abstention; host confirmation and fresh accessibility re-resolution. See [M2 commands](COMMANDS.md). Future `pkg/actions/` expands typed proposals, postconditions and verification.
- `tools/build-asr.sh` and platform capture adapters: 16k mono capture -> VAD -> BloodASR, partial and final transcripts. Future `pkg/speech/` owns the portable text/command handoff (no actions from partials).
- Future `pkg/decision/` and `experiments/training/` : rank live candidates, calibrated abstain, optional larger decision/LLM. See [models](MODELS.md).
- Future `pkg/skills/` and `pkg/mcp/` : bounded user-authored workflows and opt-in local external agent API. No remote listener by default.

### Interaction constraints

Foreground/visible user trigger first. Capture stops on cancel, permission revoke, session interruption, route loss or host shutdown; enforce a maximum duration. Display the state accurately, don't show pretend transcripts. Avoid global shortcut conflicts with Inkfish (Option-Space) and Dropfish (Control-backtick). Respect reduce motion, use status text + mic symbol in addition to red pulse. No overlay above permission prompts or lock screens; no hiding OS privacy indicators. Use low-power event-driven wake, no idle busy loop. Use an accessible stop button, not color alone. Only activate hardware when needed.

### Milestones

1. **M0 native shell:** both apps build, install/start, trigger, stop and report truthful capture states. Shared 0.0.28 core tests. Actual Mac and ARM Android device smoke check required before declaring support.
2. **M1 speech:** implemented shared BloodASR build and streaming adapter paths, English offline weights with digest/licence. Linux native streaming smoke passes; ARM64 platform link, actual microphone/route checks and release-to-final latency still need device verification. Then multilingual.
3. **M2 action surface:** Apple AX + Android AccessibilityService adapters, explicit exact-label `click/tap/press` proposal, cancel, expiration and re-observation before semantic dispatch. Actual native OS acceptance on device is a gate. Typed postcondition verification and direct app intents remain next. No passwords, protected surfaces, auto-permission changes or lock-screen actions. Secure screen data is unavailable, not an invitation to bypass.
4. **M3 fast decision:** rule matcher first, supervised feature ranker next, abstain if uncertain, app/OS held-out evaluation. Add a "show numbers" escape hatch. Mode-specific vocabulary and user correction.
5. **M4 skills/assistant:** typed user-initiated task loop, retry budgets, explicit review for consequential actions (communications, deletion, payment, sensitive settings). Optional d1-2B, Blood LLM, local TTS. No auto-start on third-party screen instructions. Prefer public API integrations (Inkfish notes, Wallfish home controls).
6. **M5 car companion:** separate constrained hands-free use case; see [Android Auto feasibility](ANDROID_AUTO.md). Parked testing only until supported car UX and microphone route are verified.

Targets (not benchmarks): warm direct voice command <=750 ms release-to-action p95; ranker <=50 ms p95; idle effectively zero periodic frame work; no stale actions; low memory; report real device latency, cold start, energy, RSS, capture permissions, thermal behaviour and effect success, not just model accuracy.
