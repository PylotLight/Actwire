# Actwire Live · Mac POC

**v0.5.1:** natural command separators, numbered control discovery and browser support. See [control hints](CONTROL_HINTS.md).

The goal is one explicit microphone session, short spoken commands and responsive feedback, rather than start → speak → stop → confirm every time. This is the first real live slice, not unrestricted computer use.

## Try it

Quit the old process, update main and rebuild the packaged app. On a Mac with a valid local code-signing identity, use the same identity for each rebuild:

```sh
git pull --ff-only
ACTWIRE_SIGN_IDENTITY="Fish Apps Release Signing" sh apps/macos/build.sh
open dist/macos/Actwire.app
```

Leave the variable unset for ad-hoc signing. If a signing identity or certificate is missing, do not create a key or bypass macOS trust; the user can select an existing identity. A stable identity may reduce repeat consent, but a new or changed designated requirement may still need a one-time Accessibility grant.

1. Menu → Open Command Test. Start once (Ctrl+Option+Space).
2. Say **Click Next**, pause briefly; say **Click Previous**, pause. No confirmation/stop between these three safe fixture controls.
3. Say **Click Next, click Next, click Next, click Next** or **Click Next four times** in a single phrase. Each step must receive its own fresh verified receipt.
4. Say **Open Calculator**. The typed launch requests the actual known system app; no AX needed. Known supported calculator button labels can also be spoken, e.g. **Click 7**.
5. Say **Stop listening**, use the shortcut, or use Stop in the HUD. Stop cancels pending audio; it never finalizes an unfinished phrase into an action.

The Mac fixture provides the observed result: `Step N · Next received (#receipt)`. The release's new native UX still needs qualification on the actual Mac. The Android APK does not need developer shell scripts, but its live endpoint, direct-action, queue and highlight parity are not implemented yet.

## Fast path

```mermaid
flowchart LR
    M[Explicit microphone session] --> V[Stateful Silero · 32ms frames]
    V --> S[BloodASR · live words]
    S --> H[HUD · partial preview]
    V -->|384ms quiet| F[Finalize current phrase]
    F --> D[Pure Blood typed decision]
    D -->|Safe intent| R[Fresh native target]
    D -->|Other eligible unique target| C[Confirm or cancel]
    D -->|Missing / ambiguous| X[Abstain]
    C --> R
    R --> E[One semantic OS action + outline]
    E --> Q[Observed receipt or honest outcome]
    Q -->|Verified queue step| R
    Q -->|Done or unverified| V
    X --> V
```

- Same verified local TinyASR model, including the upstream Silero neural network; no extra weights, cloud service, or speech framework. New Blood exports hold a streaming Silero LSTM cell, prior 512 samples, and 32ms probability outputs. The decoder/model stays open across separate utterances. A 256ms pre-roll protects the onset; two high-confidence voiced frames arm a phrase; hysteresis uses 0.60 start/0.35 continuation and 12 quiet frames (384ms) to finalize. These are initial engineering thresholds, not a calibrated real-world latency promise. No action from a partial, no prefix truncation for >12s speech. Silence does not continuously invoke the ASR encoder. Up to one second of audio arriving during a quick direct action can seed the next phrase. Longer waits and pending-confirmation/queue audio are discarded, never replayed. The microphone remains visibly active until the session is stopped; bounded PCM in RAM only.
- Capture owns one dedicated thread and thread-pinned handles. Endpoint waits for exactly one decision/resume acknowledgment, not an additional per-action microphone start. A manually stopped or failed session invalidates the queued final. Unrecognized phrases produce feedback only. Known app launches are finite explicit local bundle IDs. Other automatic UI activation is limited to the bundled fixture, a small system Calculator button allowlist and identified native browser navigation toolbar buttons. All other eligible AX controls retain a proposal. Protected apps, credentials/sensitive labels, modal dialogs, duplicate or incomplete trees, and changed foreground identity stay excluded. Do not generalize action risk from just a generic button label.
- AX uses the current process/window and exact label, re-observes and compares actual element identity before action. The target flash is a transient click-through NSPanel from AX geometry, not screenshot analysis or coordinate injection. Amber indicates proposed/uncertain, teal dispatched; only an observed fixture receipt is described as verified. No focus changes or input stolen. Unknown OS result is never retried automatically. The fixture's own receipt value is the only new AX value read; no editable or private app content.
- Queue v0: 2–4 explicit `click/tap/press Next/Previous/Show status` steps split on “then” (optional comma), only in the packaged fixture. Accept comma/semicolon/then, repeated verbs and two-to-four repetition counts. Validate the entire phrase first. One dispatch at a time; retain the same app/window anchor, resnapshot the actual element each step; require changed receipt naming the step before advancing. Stop/quit, missing target, stale focus, ambiguous match, failed receipt or unsupported step stops the queue, without replay. Space between verified steps lets the user see the outline. No arbitrary multi-app queue yet.

## Extend the queue without creating a brittle macro engine

Use a typed step record with intent, app/window constraint, deadline, required precondition, capability risk, and expected observable result. Each executor returns verified/dispatched/unknown/rejected; only verified completion advances dependent steps. A launch can later wait for the expected foreground bundle (bounded timeout) before resolving the next app-specific action. Add safe semantic scroll/focus/open-tab actions via public APIs and per-app postcondition adapters. Unknown or ambiguous steps stop or ask; do not assume a label's semantics across unrelated apps. For a learned ranker, predict candidates and calibrated abstention before expanding execution. Prefer known user-authored skills for complex workflows with clear state transitions, and explicit approvals for consequential steps. No arbitrary settings, credential or financial actions.

Android parity: reuse the same Blood VAD exports, endpoint/queue contract and risk classifier; Kotlin mic service keeps one decoder session, accessibility service returns fresh semantic nodes, and an accessibility overlay can outline real target bounds without swallowing touch. Preserve explicit user permission, visible mic controls, suspend on lock, and avoid replay. Keep car controls scoped to supported car UI APIs; the optional ADB probe is a developer diagnostic, not the app.

## Verification

```sh
cc -std=c11 -Wall -Wextra -Werror tools/test-live-vad.c -o /tmp/actwire-vad-test
/tmp/actwire-vad-test
blood test --engine vm
tools/build-asr.sh linux build/asr
BLOOD_THREADS=2 python3 tools/test-live-asr.py build/asr
```

Native Linux test: synthesized "Click next." and "Open calculator." generate their own exact final on the same model/decoder handles; both endpoint scores peak 999/1000; about 0.10s total offline compute per fixture in the two-thread cloud run, not Mac latency. The test uses the actual production C state machine and native Blood Silero/ASR. Portable state tests cover silence, transient, intra-phrase pause, 384ms endpoint, repeats and overlong utterance. Blood VM checks cover validation of the entire fixture queue and existing exact decisions. Test Mac native linkage, consent, UI geometry on multiple displays, stop/cancellation mid-queue, actual receipt, permission revocation, noisy rooms and real speech latency separately. Test slow phrases, background speech, and repeated commands before broadening the auto allowlist. No Android live parity claim.
