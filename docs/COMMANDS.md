# M2 baseline: local command decisions and accessibility

**Current Mac and Android flows supersede the manual-stop/confirm baseline below.** See [live voice control](LIVE_VOICE.md) for neural endpoints, direct safe dispatch, and fixture queues, [control discovery](CONTROL_HINTS.md) for numbered hints, and the [README](../README.md#what-you-can-say) for current Android commands (including spoken matching, undo, media, optional OCR, goal hints, and bounded multi-step workflows in `pkg/core/workflow.blood`). This document records the historical M2 exact-label core contract.

Actwire's first end-to-end accessibility action is **Click / Tap / Press [visible control label]**. macOS also has a separate bounded `open <known app>` launch path that does not need Accessibility. These are aliases for one typed semantic activation, not coordinate taps or an LLM response. Recognition stays in the shared pure-Blood TinyASR engine, and decision-making in `pkg/core/decision.blood`. Native adapters use public operating-system accessibility APIs. The app is still a limited personal POC, not an autonomous computer-use assistant.

```mermaid
sequenceDiagram
    actor User
    participant HUD as Actwire HUD/menu
    participant ASR as Local BloodASR
    participant AX as Native accessibility adapter
    participant D as Pure Blood decision core
    User->>HUD: Explicit trigger + say "click Refresh"
    HUD->>ASR: 16kHz PCM (in-memory)
    ASR-->>HUD: Revisable partials (display only)
    User->>HUD: Stop
    ASR-->>HUD: Current-session FINAL transcript
    HUD->>D: Parse typed grammar
    HUD->>AX: Read foreground eligible controls only
    AX-->>HUD: Ephemeral snapshot / stable refs
    HUD->>D: Match exact labels
    D-->>HUD: Unique proposal, or abstain
    HUD-->>User: App + visible target, Confirm / Cancel
    User->>HUD: Confirm explicitly
    HUD->>AX: Re-observe same foreground app/window/control
    AX->>D: Resolve again against fresh controls
    alt Same unique target, current session, unexpired
        AX->>AX: AXPress / ACTION_CLICK
        AX-->>HUD: Native acceptance / rejection
    else Stale, changed, ambiguous, disallowed
        AX-->>HUD: Reject; execute nothing
    end
```

## Command contract

`actwire.core.parse_command` accepts an English final transcript beginning exactly with `click`, `tap` or `press`, followed by a non-empty label. `normalize_label` folds ASCII case, collapses whitespace and strips trailing `.?!` (ASR punctuation); other UTF-8 bytes are preserved. Label normalization is the same for commands and accessible label strings. No substring match, coordinate fallback, multi-step execution, hidden keyboard events or fuzzy guesses. Candidate IDs are ephemeral positive integers tied to the native snapshot, not OS-wide stable IDs.

`decide` receives only a bounded list of native eligible candidates. Its `DecisionStatus` and ID mean:

| Result | Meaning |
|---|---|
| `ready` | Exactly one eligible control matches; **proposal only**, not an executed action. |
| `unknown` | Unsupported command grammar; keep transcript but don't propose anything. |
| `no_match` | No exact matching eligible control; don't guess. |
| `ambiguous` | Two or more normalized matches; no action. |
| `invalid` | Invalid/malformed bounded packet; no action. |

## FFI packet

`actwire.core.decide_packet(transcript: [u8], candidates: [u8], mut out: [u8]) -> u32` is the same on both targets. The app-specific `actwire_decide` export uses the compiler's flattened slice ABI. Only labels are passed, not text-field values, passwords, full screenshots or full accessibility trees. Input is UTF-8 transcript and rows `id<TAB>label<LF>`; the output is `status<TAB>id<TAB>normalized-target`, no NUL terminator. ID is zero for every result except `ready`. Empty output (0) means failure. Duplicate IDs, malformed rows, invalid UTF-8, too many candidates, oversized packets and too-small output buffers fail closed. The core caps a command at 1024 bytes, a label at 256 bytes, a candidate packet at 64 KiB, and a snapshot at 256 candidates. The platform must not silently drop candidates when it reaches the traversal bound (doing so could hide a second exact match).

## Operating rules

See [guided permission setup](PERMISSIONS.md) for the native request flow and local signing guidance.

- Mic activation remains explicit. Audio, transcript and normalized accessibility observation exist only in process memory. Partial transcripts never reach a command runner. The full final text, not the trimmed HUD preview, is the matcher input.
- macOS: explicit Accessibility authorization via System Settings; call public AXUIElement APIs on the foreground application, not private WindowServer/event-injection APIs. Menu-bar controls remain available even while the HUD is hidden, including Quit.
- Android: manually enable Actwire's AccessibilityService in system Settings; it is off by default. Use active foreground application nodes and semantic `ACTION_CLICK`, not coordinate gestures or ADB. No service when not deliberately enabled; no hidden listener or monitoring of third-party screen contents.
- A command result is a **proposal**. Confirm separately on Actwire (physical UI input, not further speech), and show the actual accessible label and app. Cancel and timeout discard the proposal. Re-observe and verify current app/window, control identity and exact unique decision at execution time. If focus changed, the node disappeared, the device locked, permission revoked, snapshot incomplete, protected/sensitive context detected or anything else is uncertain, reject. System permission prompts, secure windows, passwords and recognized sensitive/destructive, financial and communication contexts are excluded. The platform rules use conservative observable signals, not an exhaustive classifier of app semantics; inspect the app and action before approving.
- An accepted AXPress/ACTION_CLICK is OS-level dispatch acceptance, not proof of the intended effect. Do not claim successful postcondition until a future typed action verifier has independently observed it. No retry loops.

## Native integration smoke test

On Linux, build the pinned ASR library and run the local speech-to-decision harness:

```sh
tools/build-asr.sh linux build/asr
tools/test-command-pipeline.sh build/asr
```

The harness uses FFmpeg's `flite` filter to synthesize "Click next." locally (no captured private audio), runs real native BloodASR in one shared library, then calls the Blood matcher through the flattened C ABI in a second shared library. On 31 December 2026, it produced seven nonempty interim updates, the final transcript `Click next.`, `ready` for a unique Next control, `ambiguous` for duplicate labels, and `no_match` for missing labels. It deliberately does not call an OS accessibility API. A separate synthetic "Click refresh" was misrecognized by the small ASR as "Click rethrash"; the exact matcher abstained, illustrating why transcripts and proposals must stay visible. Eleven core tests passed in both VM and native engines (five listener tests, six decision tests). Native macOS/Android permission and dispatch still require real-device tests.

## Direct app launch and test fixture (Mac)

`actwire.core.parse_launch` recognises a finite separate intent: `open calculator`, `open text edit`, `open finder`, `open notes`, `open preview`, and `open command test`. It refuses paths, shell commands, arbitrary app names and multi-command utterances. The native Mac adapter checks the whitelisted bundle identifier at proposal and confirmation time, then asks [NSWorkspace](https://developer.apple.com/documentation/appkit/nsworkspace) to open the installed system app or the packaged test fixture. It reports launch request acceptance, not an independently observed app-side effect. No Accessibility permission is necessary for app launches. Android has since expanded beyond exact-only clicks with app launch, global navigation, scroll, media keys, dictation, numbered discovery, spoken matching, goal hints, optional OCR, and bounded multi-step workflows (`pkg/core/workflow.blood`); see the [README](../README.md#what-you-can-say) and [Android guide](../apps/android/README.md).

The menu's **Open Command Test** opens the bundled independent native AppKit fixture with real AX buttons. Say `Click Next`, stop and confirm. The fixture counter changes from Step 0 to Step 1 and displays `Next received` only if the button actually activates. `Previous` and `Show status` are additional harmless targets. This gives a concrete device-level end-to-end and postcondition check without involving sensitive apps. Start here before attempting real app controls.

## Device test

1. Update `main`, quit the earlier app, rebuild, and enable mic consent. Enable OS accessibility separately, explicitly. Open a harmless locally controlled test app containing unique clickable labels (e.g. Refresh, Next, Expand), with no account, sensitive data or irreversible effects.
2. Say `Click Refresh`, stop. Check that text was recognized and a unique matching proposal appears, but nothing has happened. Cancel once; confirm again after a fresh command and observe whether the target actually changes.
3. Test duplicate button labels, a missing button, a non-command phrase, a changed foreground app between proposal and confirmation, and a disabled button. All must abstain or reject. Test an overlong command, permission denied, service disabled and device lock. No action should occur. Disable accessibility to finish if not needed.
4. Rebuild and repeat on Mac and Android. Measure latency from end of speech to proposal, approval to OS dispatch, candidate count, and false matches. Device tests, not source checks, qualify accessibility behaviour and menu-bar integration.

## Where the learned decision model fits

M2 intentionally uses exact typed matching as a baseline: a model is unnecessary for obvious commands. The Hematite spike is real training, but synthetic and not calibrated for actual screens. Next, collect deliberately labelled non-sensitive fixture pairs (command + candidate list + intended action/abstain), train a tiny ranker and assess exact and semantic results, held-out applications, confidence calibration, latency, and rejections. Fuzzy/model scoring may offer a suggestion later; it cannot bypass permission, foreground revalidation or confirmation. Only after that add optional d1 or broader local planning. Keep the model behind this bounded candidate interface instead of giving it arbitrary screen control.
