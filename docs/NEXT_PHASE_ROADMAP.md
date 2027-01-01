# Actwire — make voice control feel native
## Reliability, context, intelligence and product roadmap

**Audit date:** 1 January 2027 · **Source:** [9ff8e1c](https://github.com/PylotLight/Actwire/tree/9ff8e1cf4710ab71bec780c3d2757761fc0a94d4) (pure policy/session/cue/HUD/OCR migration into Blood). Latest published Android app at review: [v0.0.22](https://github.com/PylotLight/Actwire/releases/tag/v0.0.22). The source is newer than that release. This is a source and primary-reference audit, not a new hardware benchmark or implementation.

**Decision:** Build Actwire as the **fast, local voice control plane**, with contextual guidance and reliable task execution. Preserve the Blood-native core, not another framework rewrite. Make the direct path nearly invisible; bring a small semantic model in only when evidence shows static logic is insufficient. Bigger models cannot fix broken observations, stale targets, missed audio, or misleading state.

## 1. North star and product distinction

Actwire should behave like a competent accessibility tool that understands the user's app context, rather than a chatbot with a microphone or a collection of fragile macros. Success is not more commands in the README; success is that a person can speak naturally, see what happened, correct a miss and keep going without hunting through settings.

1. Start once, speak, pause, immediate response; repeat without touching the HUD.
2. Say intent (“open my music”, “next song”, “go to my unread chats”), or a visible label/name/number; both should work.
3. If Actwire cannot identify a target, it offers something **actionable** on that screen, not a generic list of supported commands or a forced memorized phrase.
4. The user can understand whether it heard incorrectly, found nothing, found several targets, lacked access, or requested an action whose result is unknown.
5. Keep voice and screen processing offline and explicitly activated; preserve permissions, stop/lock behavior, private field exclusions and consequential review.
6. Make first-party Fish apps cooperate through typed capabilities; third-party apps use native services and bounded observation.

**Three user journeys, not three apps:** quick one-shot control (tap or push-to-talk), live short commands (persistent visible mic session), and optional multi-step tasks (one bounded plan, actions with receipts, easy cancellation). Dictation is a distinguishable mode rather than a command parser trying to infer whether every sentence is a command.

### What not to build now

- No mandatory multi-GB language model, cloud account, new UI toolkit or TTS voice (Blood Sound's synthesized voices did not meet the user's quality bar).
- No always-on screen harvesting, background agent that acts without a request, arbitrary intent strings, unrestricted scripts, automatic sending/purchasing, or recognition on protected screens.
- No claim of universal app control: Android accessibility tree quality varies, some surfaces deliberately withhold data.
- No Android Auto expansion until everyday phone navigation and speech lifecycle are genuinely solid.
- No optimizing Blood/Kotlin line-count ratio for its own sake; the user experiences latency and success, not the language ratio.

## 2. Current state: what is real, and where the jank likely comes from

The Android source has moved substantially beyond early documentation: Blood 0.0.29, Android 16/API 36, dual baseline/ARM dot-product BloodASR, pooled PCM frames, pure Blood streaming speech/VAD, matcher and policy functions, local English OCR, draggable ruby/quick tile, expanded 190-cue palette and bounded workflows. The newest change extracts more pure policy; `CaptureService.kt` still has 1,888 lines and `ActwireAccessibilityService.kt` 924. That is an architecture observation, not a criticism of Kotlin. Native OS integration belongs in hosts; portable decisions and lifecycle reduction belong in Blood.

| Finding | Source evidence from audited revision | Likely symptom / priority |
|---|---|---|
| Audio input deliberately thrown away while deciding | [CaptureService.runAsr](../apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt#L1547) freezes producer, drains pending queue, waits main-thread completion and resets; `SpeechBufferGate` records discarded frames and forces neural quiet on rearm. | “It heard three commands but acted on two.” A bigger model makes this worse if it adds decision delay. **P0** |
| Endpoint and overlength fixed | [speech.blood](../pkg/core/speech.blood) uses 32ms/512 samples, 8 frames pre-roll, 2 frames onset, 0.60/0.35 hysteresis, 12 quiet frames = 384ms endpoint; rejects over 375 frames (~12 seconds) and drains. Decoder batches 4,096 PCM samples = 256ms. | Slow pauses split phrases; short command can feel delayed; long dictation needs a different bounded mode. **P0** |
| Sound can leak back into ASR | [SoundFeedback.kt](../apps/android/kotlin/com/pylotlight/actwire/SoundFeedback.kt#L92) now defaults `play_while_listening=true`; [CaptureService.cue](../apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt#L106) bypasses decision-cue gate in that mode. Old design guarded the mic; README wording needs reconciliation. | Speaker/Bluetooth may be interpreted as speech or prevent quiet; if false, activation/decision cue + 250ms tail introduces latency. **P0**, A/B silent mode on real phone. |
| ASR loads prepared weights per capture | [LocalAsr.open](../apps/android/kotlin/com/pylotlight/actwire/LocalAsr.kt) caches verified prepared weights with distinct dotprod layout; still opens a native handle per session, initialized on dedicated ASR worker under a lock. | Tap-to-ready delay, especially first use; verify cold/warm and consider short-lived warmed model with no live mic. **P0/P1** |
| Multiple entire-tree scans and strict equality | [scanWindow](../apps/android/kotlin/com/pylotlight/actwire/ActwireAccessibilityService.kt#L330) walks up to 4,096 nodes, 240 candidates, 48 levels. Ranking, spoken/number selection and dispatch may each rescan; [numbered/dispatchClick](../apps/android/kotlin/com/pylotlight/actwire/ActwireAccessibilityService.kt#L779) rejects on any snapshot inequality. Each Control includes tree path/ordinal; Telegram bounds included. | Time-varying chat badges, recycled list rows, new content or a changed unrelated label invalidate valid target. Main-thread Binder waits can stall HUD. **P0/P1** |
| Whole snapshot failure vs incomplete visible set conflated | A single missing child, mismatched window/package, password field or traversal overflow may make scan return null; discovery requires a valid snapshot too. | “No eligible controls” for rich apps, no clear user remedy; cannot safely claim uniqueness from incomplete set. **P1** |
| Strong text matching is not meaning | [spoken.blood](../pkg/core/spoken.blood) edit distance, token/prefix and sound-alike, encoded cutoff 101 if unique high heuristic; [ranker.blood](../pkg/core/ranker.blood) separate semantic aliases. Android still normalizes in Kotlin. [goals.blood](../pkg/core/goals.blood) only four suggestion classes, 27 synthetic examples, rejects unknown vocabulary. | Context-free “open” may select app instead of chat; new phrases get generic help. Threshold scores are not probabilities. **P1/P2** |
| Multiple command paths and user-visible state strings | [dispatchFinal](../apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt#L944) parses voice/plan/options/workflow/vision separately, then branches; [Diagnostics.outcome](../apps/android/kotlin/com/pylotlight/actwire/Diagnostics.kt) and cue policy still infer outcomes from presentation strings. | Unclear precedence, different flows for similar utterances, fragile changes after copy update. **P1** |
| Diagnostics can distort the measurement | [Diagnostics.match](../apps/android/kotlin/com/pylotlight/actwire/Diagnostics.kt#L39) optional verbose re-ranks each candidate independently via JNI; event log repeatedly prepends and stores a 150-row string in SharedPreferences. | Trace mode increases main-thread work; higher risk of saving private visible chat titles (opt-in, already identified in UI). **P0** |
| OCR is separate, and relatively expensive | [VisualOcr.kt](../apps/android/kotlin/com/pylotlight/actwire/VisualOcr.kt#L122) hashes model and constructs recognizer for scans; active-window screenshot conditions, English Tesseract, Telegram row logic. | Visual scan on dynamic screens can find text but not know which clickable element it belongs to; icons missed; slow re-capture. **P2** |
| Workflows already exist, but execution contracts need depth | [workflow.blood](../pkg/core/workflow.blood), [WorkflowPolicy.kt](../apps/android/kotlin/com/pylotlight/actwire/WorkflowPolicy.kt), [startWorkflow](../apps/android/kotlin/com/pylotlight/actwire/CaptureService.kt#L552) with typed kinds (open/maps/navigate/play query/tap/back/home/scroll/show/media), 3-step cap, foreground/dispatched/display outcomes. | “Android accepted” does not prove intended action; fixed settling and transition verification need richer postconditions. **P1/P2** |
| Mac and Android parity/documentation drift | [Mac host](../apps/macos/host), [LIVE_VOICE.md](LIVE_VOICE.md), [CONTROL_HINTS.md](CONTROL_HINTS.md), [README](../README.md) describe different stages; Android now substantially newer. | User learns inconsistent grammar and state meanings. **P2**, update docs against actual capability registry. |

Do not turn these into device diagnoses without a trace. The previous reported trouble with Telegram duplicate/stale rows, ASR queued/drop logs, and rejected clicks is consistent with these hypotheses. Confirm with a small controlled corpus first.

## 3. Target architecture

Separate intent selection from target discovery and action execution. Use Blood for command meaning, safe typed plans, matching, state reductions, score evaluation and tests; native adapters for accessibility, audio, app launching/media/OS lifecycle and platform geometry. Treat screen text and content as **data**, never agent instructions. Keep all personal dialogue/draft text in the current explicit session only.

```mermaid
flowchart LR
  Mic[Explicit mic / push to talk] --> ASR[Streaming ASR + endpoint]
  ASR --> Turn[Utterance with epoch and ID]
  Turn --> Router[Blood Intent Router]
  Router -->|Known command| Capability[Typed capability registry]
  Router -->|Named target| Context[Scoped semantic observation]
  Router -->|Ambiguous meaning| Guide[Contextual suggestion or ask]
  Context --> Match[Exact / phonetic / role + aliases]
  Match -->|No eligible unique target| Suggest[Number hints / OCR if authorized]
  Suggest --> Context
  Router -->|Underspecified task| Plan[Bounded typed plan builder]
  Capability --> Guard[Permission + risk + identity gate]
  Match --> Guard
  Plan --> Guard
  Guide --> Turn
  Guard -->|Eligible| Host[Native platform action adapter]
  Guard -->|Requires review| Card[Specific review / cancel]
  Card --> Guard
  Host --> Receipt[Typed receipt + postcondition]
  Receipt -->|Verified dependent step| Context
  Receipt --> HUD[Short accessible feedback / diagnostics]
  Receipt -->|Uncertain| Guide
  HUD --> Ready[Ready / stop / clarify]
  Ready --> Turn
```

### Proposed contracts (design schema, not a claim of implemented types)

| Contract | Minimum fields and invariants |
|---|---|
| Utterance | SessionEpoch, monotonically increasing UtteranceId, final text, optional N-best/hypothesis score and speech timestamps. A final may be consumed only once; partial never executes. Dictation mode separate from action route. |
| Intent | Kind, bounded payload, source (literal grammar / alias / semantic model / explicit number), target scope, risk category, evidence, unresolved slots. No shell command/URI from arbitrary model text. |
| ContextSnapshot | Observation ID, session + connection epoch, package/bundle, actual window ID, screen/pane signature and generation, completeness and reason, bounded candidate records. No full message bodies/private editable values. |
| Candidate | Opaque native identity, role/actions, enabled/visible, qualified label & provenance, resource/AX identifier when available, rect & parent/pane hints, verified semantic target or visual proposal only; monotonic number belongs to snapshot generation. Geometry is not stable identity. |
| Plan | Bounded step list, allowed capabilities, typed slots, preconditions, expected receipt, deadline and review flags. Max 3 initially; no recursive plans. Only fresh target resolution each step. |
| Receipt | AcceptedRequest / Verified / Rejected / Unknown / Cancelled / Stale / PermissionRequired / Ambiguous / Unsupported. Distinguish effect vs OS dispatch. Include evidence category and numeric timing. Exactly-once attempt ID. |
| Presentation | Derived from typed state/receipt, not reverse-parsing user-facing strings. Redacted logs and SFX triggered by transition, no action from HUD state. |

Use a versioned, bounded ABI with explicit length/UTF-8 validation; reuse existing byte/slice JNI bridges initially. Prefer one common parser/catalog instead of separate grammar in `ranker.blood`, `session.blood` and host-specific conditionals; keep backward tests for existing phrases. Extend `pkg/core` module by module, not rename or rewrite everything at once. Android host holds ephemeral native objects only within a serialized validated action; Mac uses its own AX handle semantics.

## 4. P0: reliability before intelligence

### A. Measure the experience in one test panel

Extend existing Command Test rather than replace it. Collect redacted per-utterance stages from [CommandTiming.kt](../apps/android/kotlin/com/pylotlight/actwire/CommandTiming.kt) and existing `endpoint/final/decision/rearm` logs into a bounded ring with percentiles, plus numeric buffer depth/dropped frames and reason codes. Do not retain microphone PCM, transcript or screenshot by default. Optional session-only “explain last command” can display its final text, selected label and ranked contenders until dismissed; exported diagnostics should default to redacted IDs/counts.

Required timings:
- tap -> mic ready (cold/warm model separately);
- last voiced frame -> endpoint -> final transcript -> final enqueue -> target discovery -> rank -> request -> receipt;
- receipt -> decoder ready/rearm; classify silent gap vs dropped speech vs dropped silence;
- native UI traversal: count scans, nodes, incomplete reason and total/max duration; OCR stage separate capture/preprocess/inference/rank/confirmed dispatch;
- frame pacing, PSS, CPU and battery under idle armed, live speech, busy action, OCR, sound enabled/silent, Bluetooth, media ducking.

Build a local `tools/actwire-benchmark` report from this ring (JSON/CSV) and optional export. Move SharedPreferences serialization and verbose scoring off dispatch main path; one batch of score results already exists, reuse it for trace instead of calling native ranking per candidate. User chooses what to share. Use existing [emulator smoke](ANDROID_EMULATOR.md) and local HemVM build for fast iteration, but **physical phone** is the gate.

### B. Fix ready/working/listening semantics

Today's microphone can be recording while PCM is intentionally discarded. Do not show “microphone off” if it is active; “Working · input paused” accurately distinguishes capture from acceptance. Show “Ready” only once input is truly accepted. A sound enabled in a live session may be fed into ASR; test full matrix: sound Off, short pre-mic cue only, guarded decision cue, optional unguarded sound, normal speaker, wired headset/Bluetooth, media playing. The safe default should not inject cues into ASR. Do not remove mic gating just to make audio feel instant; short cue <=120ms and no sound on every recognition; respect user mute and choice. Avoid rearm for silence-only discard if observable safe; force quiet after real speech loss, sound leak or changed epoch.

Investigate hardware AEC/support and voice-communication source/routing with real devices. Do not assume available echo cancellation or aggressive filtering always improves ASR. Compare the same commands with media attenuation on/off, noise suppression and optional sound disabled. Keep BloodASR model unchanged until measurements isolate recognition errors. Contextual phrase hinting/N-best is a promising enhancement **only if the pinned donor supports it or we implement and validate it**; do not assume a hotword API exists. Evaluate other local ASR engines when actual word/intent failures justify more model weight.

### C. Short commands, sequences, dictation

- Keep exact current endpoint baseline; experiment with per-mode 250–450ms adaptive final silence for complete known short commands, slower 550–800ms for incomplete/prosodically continuing phrase. No execution on revisable partials; last final may be rejected, not prematurely clipped. Tune on multi-accent/noisy/slow speech and report failure distribution.
- Explicit quick mode: tap/hotkey or push-to-talk release finalizes a completed bounded phrase. Stop/cancel must stay immediate, discard audio, invalidate tickets, no replay. Provide live toggle mode for hands-free.
- Distinguish navigation command vs dictation. “Type…”/“say…” already works for an eligible focused draft. Extend with persistent **Dictate** mode, punctuation/new line, select/correct last inserted words, explicit exit and repeat; never treat dictated “send my message” as a command. No password/credential injection, no automatic submission.
- Keep safe multi-step spoken grammar; preflight full plan, step progress and real postconditions. For independent quick consecutive commands, experiment with bounded recognition queue (at most 2 finalized utterances from current active session, not arbitrary stored audio), FIFO, deadlines, revalidation at execution. If state changed/uncertain, ask or drop with explicit “Missed that; say again”; never replay dropped frames, or execute anything after stop/lock. Prioritize immediate physical stop and a lightweight spoken stop path once audio is accepted. Stop cannot depend on long model planning or an unbounded Binder scan.
- Preserve model ownership with one native ASR worker, consider time-limited warm weights in memory even while idle mic off. Measure cold start/PSS/thermal, release on disable/low-memory/screen-lock per policy. Keep 600s session cap visible; explicit user-configurable timeout safer than hidden indefinite listening.

### D. Repair accessibility reliability without making dangerous guesses

The fix is not “ignore changed snapshots.” The fix is **stable target-centric validation** with a complete candidate proof.

1. Capture a read-only sanitized catalog for the active window on one bounded worker/serialized adapter, using event metadata for invalidation (window change, content/tree change, focus/scroll, connection epoch). No background raw screen scraping. Debounce presentation refresh; only observe on explicit task or visible numbers. Use window-specific screenshot for opt-in vision, respect secure restrictions.
2. Track observation completeness: complete; partial visible; timed out; null child; unsupported role/custom draw; protected/password; multiple active windows; disconnected. Partial may show verified individual hints, **never** auto-claim a unique global label.
3. Stable fingerprint per target: native `uniqueId` where available, window & package, resource name/role/actions/parent fingerprint, label/provenance, observed bounds, stable pane; avoid ordinal/path as sole identity. Android's [AccessibilityNodeInfo documentation](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo) warns `refresh()` can fail on obsolete views; unique IDs may be absent and recycler nodes reused. Re-acquire and revalidate; do not assume ID alone. Compare relevant candidate set + target fingerprint and safety context, not every unrelated label/child path. For duplicate same title, moved chat, changed window, uncertain role or changed score, reject and refresh hints. Test mutation of *unrelated* UI vs actual target changes.
4. Separate observation/scoring/presentation from dispatch. Thread ownership and cancellation explicit; native OS calls may block so use one serialized observation executor and UI-safe results; no unsafe concurrent node operations. Bound traversal by elapsed time + nodes; time out to contextual guidance, not silently skip candidate aliases. Cache static app-launch metadata with package update invalidation (not screen contents). On API36 benchmark prefetch/cache option against existing traversal rather than assuming faster. Keep one authoritative revalidation before actual click.
5. Semantic action first. Official [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) documents fallback tap if ACTION_CLICK explicitly fails. Current guarded known-navigation fallback should remain constrained: refresh same element, same role/window/bounds, no competing/covered target; never tap again after accepted/unknown, no offscreen/bank/permission/credential action. Explicit gesture completion means only gesture dispatched; verify destination if observable.
6. Improve scrolling: select scrollable region from focus and direction, choose number/region when several, support repeat one/two pages via bounded gestures and re-observe after each. No auto-scroll loop on ambiguous label. Show grid numbers only explicitly for no accessible target, not a general blind coordinate automation shortcut; visual or grid choices are user-directed and reviewed before uncertain action.

## 5. P1: semantic/static guidance is the best near-term intelligence

**A single contextual capability registry** is the product surface. Each entry defines canonical intent, aliases/paraphrase families, required arguments, valid states/app context, examples, risk and receipt. Use existing Blood types; build registry as non-executable checked data, not dynamic scripts. Android and Mac each expose capabilities supported by their native adapter; disabled apps/permissions remove ineligible suggestions. A small lookup index retrieves per-screen valid registry entries and labels.

| Example utterance | Context → resolve | Result / fallback |
|---|---|---|
| “Next”, “skip this”, “next song” | Active media session + explicit media mode or utterance | Media next; distinguish from chat navigation; if no active session say so. |
| “Open Telegram” | Installed app alias | Native app launch, wait expected foreground, no AX tree scan. |
| “Open Mum” | Telegram chat-list pane, visible title matches | Scope to title-only verified chat row; when two matches, choose by number. Never expose chat message previews as candidate names. |
| “Unread” / “go to unread chats” | Telegram app pack, actual visible tab | Activate tab only if unique fresh semantic control. If not found show choices. |
| “Click search” | Visible search role/name | Exact, role+pronunciation; if multiple, e.g. conversation search vs global, show both names + number. |
| “That one at the top” | User explicitly invoked numbered choices, current snapshot valid | Offer matching location hints; don't guess a bare pronoun without context. |
| “Keep reading” | Focused scrollable screen | Suggest or direct safe scroll once capability available and benchmark passes. |
| “Find a cafe nearby” | Maps capability exists | Show map-search action card; no purchase or route selected without user direction. |
| “Play jazz on Spotify” | Installed chosen media app and documented supported search path | Prefer typed search intent; launch/search, verify found result if possible. Don't claim music plays until receipt. |
| “Reply to Mum, I'll be late” | User explicitly wants chat workflow | Open intended conversation, compose draft only when identity validated; show recipient + text and separate explicit review before send. Do not build until stable target and draft verification are proven. |
| “Undo” | Recent verified insertion/eligible navigation receipt | One reversible local action; never destructive undo guess. |
| “What can I do here?” | Native capabilities plus eligible fresh candidates | Three useful context actions + Show numbers / grid / OCR when available. |

**App packs** (first ship Telegram/Discord, music, Maps, launcher/browser): thin declarative adapters with:
- package/bundle identity and version range/feature signature; supported pane roles and bounded semantic selectors; canonical name/alias tables, not raw coordinates;
- explicit target kind (chat title, tab, search bar, media control, focus field); label source provenance, constraints, role/action verification; no global keyword scanning of private text;
- documented native intent or app API where available (safe typed slots, validated resolved package/handler; app actions are not universal shortcuts for arbitrary apps);
- postconditions (foreground app, selected tab, opened chat title, draft changed/selection, media state where authorized) and fallback from missing direct route to visible choices;
- fixtures for changed version/split layout, duplicate titles, list recycling, RTL/emoji, unknown screen, negative protected cases. Unknown versions use generic native matcher rather than guessing.
- Correction mechanism: user explicitly teaches a local alias scoped to app and intent (“When I say work chat, select this chat label”), view/edit/delete aliases; no auto-learning from private conversations. Never learn approval bypass or a destructive target. Alias equality still revalidated; label snapshots not persisted.

For our own Fish apps, optional native **Actwire capabilities SDK** in Blood: versioned command IDs and typed arguments, app-specific local IPC/intent bridge, explicit user opt-in, least privilege, API auth/identity and verified receipts; no accessibility click necessary for internal Surffish/Inkfish/Dropfish operations. Start with one local harmless command (open new tab/search local notes) before extending. Mac native app shortcuts via public workspace/AX/approved App Intents; Android native intents and media transport. See [Android common intents](https://developer.android.com/guide/components/intents-common), [App Actions BIIs](https://developer.android.com/develop/devices/assistant/intents), [deep links](https://developer.android.com/training/app-links/create-deeplinks). App Action declaration is for exposing our own app; no assumption we can invoke private Assistant commands or every third-party account.

## 6. P2: decision models — small and measurable

The likely best "intelligence" is semantic routing and candidate selection, not token generation. Use a cascade with a cheap stop at every stage; all tiers propose **typed candidates**, never authorize or execute actions. Only available capabilities are offered. Hard risk and permission gates independent of score.

| Tier | Candidate and implementation | Trade-off / gate |
|---|---|---|
| 0 | Existing Blood exact+pronunciation/aliases; versioned command registry, query expansion from known roles and current pane | Fast no model; fix routing and target freshness first. Rank score/margin not calibrated probability. |
| 1 | Train tiny character/word n-gram linear classifier + candidate ranker in Blood/Hematite; use edit, phonetic, token overlap, role/context match, provenance, uniqueness/margin and safe action availability | Tens–hundreds of KB initial budget, CPU-only, <10ms p95 target. Existing [Hematite spike](../experiments/hematite) is synthetic plumbing, not production. Start classifier returning candidate/none + explanation. |
| 2 | Static token embeddings (Model2Vec-style) with weighted pooling and top-K similarity; evaluate [MinishLab model2vec](https://github.com/MinishLab/model2vec) weights/tokenizer license, port compact inference in Blood; train only in experiments, export versioned numeric table | Lookup+sum, far cheaper than large transformer; handles paraphrases but not negation or exact title reliability alone. Use as feature in calibrated shortlist; restrict unknown. Size aim <20MB; actual model sizes vary. |
| 3 | [FunctionGemma 270M](https://ai.google.dev/gemma/docs/functiongemma) with [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) as an **optional** comparison backend; fine-tune on tiny Actwire capability schema. No free-form OS commands, structured schema/decoding and validation | Raw Q4 weights ~135MB minimum plus runtime/KV/metadata. Evaluate load/RAM/latency on actual user phone. Useful for abstract goals, not every click. Official model designed for function calling but explicitly suited for adaptation, not guaranteed plug-and-play. |
| 4 | [llama.blood-lfm3/d1](https://github.com/m0vs7n3/llama.blood-lfm3) pure Blood candidate decision head, optional medium model; judge bounded action candidates or screen semantic questions. Port/validate official [D1 spec](https://github.com/m0vs7n3/llama.blood-lfm3/blob/main/docs/D1_SPEC.md), NDK Vulkan loader and kernels, model license | ~1GB Q4-class weights, unproven phone path in current repo. Faster decision head may beat autoregressive tool call, but total latency/PSS/thermal and calibration must beat small ranks. Benchmark Mac first if Android memory not suitable. |
| Later | [PokeClaw](https://github.com/agents-io/PokeClaw) on-device planner/reference and optional vision-language fallback, not dependency; larger model/advanced screen grounding only as deliberate mode | More flexibility cost. Only if actual task success improves vs curated packs at equal false-action rate. Never give unrestricted UI/tool control directly. |

Recent external reference: [soniqo/speech-android](https://github.com/soniqo/speech-android) shows an alternative local speech stack (ASR/VAD/TTS/ONNX) worth comparing for acoustic robustness; [author's FunctionGemma demo](https://github.com/google-ai-edge/LiteRT/discussions/8786) describes adapting tool schema and filtering tools to currently valid ones. The reported resource/time figures are author-specific, not Actwire phone benchmarks. This reinforces using state constraints plus a small model rather than throwing all tools at a model. ASR donor [BloodASR](https://github.com/SaddexRnx/BloodASR) remains preferred; benchmark another ASR on the same corpus only if actual transcripts are the bottleneck.

### Dataset/evaluation

Create `experiments/intent-eval` and `fixtures/observations/` with no personal data:
- 150 direct phrases across 15 capability classes, 150 paraphrase/synonym families, 150 noisy/ASR-corrupted examples, 100 negatives (negation, uncertain names, dictation containing commands, unknown, unrelated), 100 candidate-set cases (duplicates, similar names, changing window, disabled, overlapping, partial), plus 50 adversarial untrusted screen-content cases. Aim >=600 initial examples with explicit target/none and expected risk; these numbers are a dataset plan.
- Split by app/utterance family, hold out unseen names and entire apps, not random duplicate phrasing. Test both text-only and synthetic/local opt-in spoken audio separately. No private training recordings by default. Annotate what stage failed: ASR WER/intent parse/rank/observation/dispatch/receipt.
- Compare exact baseline, registry, n-gram, embedding, FunctionGemma/d1 with same held-out commands, same provided tool/candidate set and rejection tests. Measure top-1 target precision/recall, coverage at fixed false-action rate, correct abstention, calibration, required UI confirmation rate, model bytes/on-device p50/p95/RAM/thermal. Never conflate a correct suggestion with a verified execution.
- Train offline; deterministic tiny inference in Blood, pinned versioned weights, hash, bounded tensor shape/tokenizer. Golden logits across Mac ARM64 and Android ARM64; reject malformed/oversized packets. No online/self-training or automatic scope escalation. A new model can only promote an intent/candidate to a suggestion until its validated lower-risk coverage/risk gate is demonstrably reliable.
- Calibrated confidence is a statistical evaluation; heuristic scores are features, not probabilities. Separate explicit exact and numeric selection from inferred alias/model. A unique match isn't automatically a safe action.
- Regression test negative prompts where app contents look like a command, spoofed labels, ambiguous recipient, protected nodes, old epoch, delayed callback, accidental cue playback. No execution permission derived from label contents or model.

## 7. P3: make UX feel inevitable

Steal successful patterns, not visual clutter. [Android Voice Access](https://support.google.com/accessibility/android/answer/6151854) provides labels, numbers and a grid, supports flexible targeting and edit commands; [settings](https://support.google.com/accessibility/android/answer/6151843) expose verb requirement, configurable activation and audio feedback. [Mac Voice Control](https://support.apple.com/en-au/guide/mac-help/mh40719/27/mac/27) offers number/name/grid overlays plus dictation/spelling; [customization](https://support.apple.com/guide/mac-help/customize-voice-control-mchl9899c8a5/mac) includes hints and commands. Actwire should match that clarity while adding Blood-native context, independent local ASR and app/workflow capabilities. Keep onboarding short and let the person see what the app does rather than memorize syntax.

### Home/overlay/settings

```
Home                       Overlay (collapsed / expanded)
┌─────────────────────────┐       ◇  Ready
│ ◇ Actwire       ⚙       │       ◇  Listening · Stop
│ Ready                  │       ◇  Working · input paused
│  [Start listening]     │       ✓  Opened Telegram
│                         │       ?  Choose a chat
│  What can I say?        │           1 Mum     2 Mum (work)
│  Open apps · Dictate    │       !  Screen changed · say again
│  Media · Navigate       │
│  [Practice 30 seconds]  │       Number badges at actual targets
│  Recent test · 9/10     │       (only when requested or ambiguous)
└─────────────────────────┘
```

- **Ruby** stays small in idle/listening, no redundant circle borders, stable size/anchor; show a single main line and optional transcript / short actionable result. Expand only for real choice/review/plan. Show one result then restore ready; no huge permanent panel masking target, keep actual bounds highlight and number on target. Edge glow optional, unify with ruby and do not force elaborate animation; Reduce Motion, no continuous idle frames. Hint list scrollable/touch-and-voice selectable, preserves number across stable generation; clear or refresh when target set invalidates. Drag safe with system insets/rotation/IME; no window intercepts intended target.
- **Modes**: activation tap toggles persistent live session, optional hold-to-talk quick activation (separate from long-press settings via explicit configurable mapping; don't overload same gesture), hardware Quick Tile; always physical Stop. Short control vs dictation visual mode and explicit “switch to commands.” Optional task mode plan preview, step 1/3, cancel, no hidden model.
- **What can I say?** Contextual chips, not hardcoded generic examples. Use capability registry to show installed/authorized current tasks; pin personal favorites. On first run, guided permissions: microphone, optional accessibility, optional overlay, one real command receipt + one text insertion + safe recovery test. No hidden auto-start after permissions.
- **Settings**: primary controls are Listening mode, feedback, media duck, launch shortcuts/alias packs, supported capabilities; separate advanced diagnostics/permissions/experiments/sound library. Avoid presenting dangerous global “skip all confirmations” as accuracy control. Keep fast direct known ordinary navigation by default; review only unknown/ambiguous/consequential and pixel-only; never infer consequence solely from an innocuous label. If user elects fewer prompts, use scoped reviewed ordinary app actions; keep high-risk gates fixed. Current `confirm_should_skip` only checks package/label deny heuristics and should be tightened to typed action class/context rather than grant blanket broad confirmation bypass.
- **Recover**, don't lecture: “Heard ‘Conspiracy’. Found two chats. Say number 1 or 2.” “Screen changed. Refresh controls?” “No accessible text. Scan screen?” “Action accepted; couldn't verify it.” Exact reason and next step. Never report a request receipt as completed. “Working · input paused” instead of vague “Listening” during discarded PCM.
- **Sound**: Quiet minimal or Off; 190 assets stay optional. Short acoustic cues attached to typed events; no generated speech/music. Prioritise audio clarity/postcondition truth, no chime on every list change. Separate optional voice TTS model only after natural speech quality proven; never feed it to recognizer or read sensitive chats aloud by default.
- **Mac**: same grammar, status reason codes, aliases/plan contract; native global shortcut/menubar, browser AX and sensible focus, no forcing accessibility privilege; test real multimonitor, hotkey, web views. Treat mobile experience differently (one thumb, narrow overlays).

## 8. Validation — real completed tasks, not just classifier tests

The [AndroidWorld benchmark](https://github.com/google-research/android_world) offers a useful methodological reference: parameterized tasks across 20 apps and objective end-state checks. It is emulator-oriented and not a direct phone or voice benchmark; don't port its Python agent wholesale. Create a small Actwire-specific local fixture APK/HTML/Mac test window and replay corpus that checks native receipts and screen transitions. Existing command-test page and local emulator harness are excellent starting points.

| Test family | Examples | Verify |
|---|---|---|
| Session | 20 successive single commands; “next, next, previous” with pauses, fast speech, false wake/media | Exact recognized/attempted/verified count, bounded audio drops, no duplicate or late actions |
| Navigation | launcher app, Telegram chat list/forum/split, Discord server/chat, music album row, Maps search, browser top bar | Correct app/window/pane/element; dynamic list reorder invalidates wrong target but not stable unrelated changes |
| Disambiguation | duplicate names, phonetic names, no label, long list, offscreen/disabled, partial tree | Accurate hints and fresh revalidation; zero wrong-auto target |
| Dictation | focused test draft insert/correct/undo, choose new line, switched field, numeric/emoji | Exact draft + cursor, zero unexpected send/replay, secret fields blocked |
| Workflow | open app then show, pause then home, search map, play query | Per-step fresh target and observable postcondition, abort after unknown or cancellation |
| Stress/privilege | lock mid-command, permission revoked, stale node, rotation, IME, overlay drag/covered point, service restart, stop while deciding, OCR timeout, sound and noisy media | No action after stop/lock, no click-through mistake; accurate blocked reason, safe idle recovery |

Target engineering gates (not measured):
- >95% verified ordinary exact/number/system commands in the test corpus; >85% of eligible natural paraphrases by P2 at fixed false-action rate; **zero** wrong actions over the blocked/adversarial replay suite, report counts & confidence intervals (not “100% safe”).
- last voiced frame to first safe request p50 <=500ms, p95 <=750ms in warm direct mode; rank p95 <=50ms incl transport; report entire scan cost and budget recovery separately. VAD currently contributes 384ms, so <=500ms median is demanding, not guaranteed. Longer OCR/plans separate percentiles and user-visible progress.
- Tap to ready warm p95 <=250ms target; zero intentional loss of a recognized eligible follow-up in supported quick sequences; explicit retry prompt on overload, never replay. Stop invalidates queued action without waiting for long model call.
- Correlate native receipt coverage: app launch/fixture verified, generic accepted unknown labelled correctly. No duplicate dispatch on unknown. Test on one real device across >=100 iterations plus another OEM/Android 16 device if available.
- Bounded idle overhead: mic off, no screen polling, no repeated render frames, meaningful CPU/PSS/stability baseline; no ANR/restart or GPU-context leak in 20-minute realistic session. Don't cause thermal regressions vs current dual-dotprod build.
- 16KB page size, stable signing, arm64/APK and API36 explicit; offline, no unplanned dependencies or new permissions. Do not run CI/release for every incremental commit. Update tests as behavior changes; one consolidated release per measured phase.

### Manual 10-minute baseline with Lochy's phone

1. Same signed version, ordinary speaker & headphone run. Use Quiet/Off as A/B; 5x tap to listen, say Next/Previous with quick/long pauses, stop/restart.
2. Telegram: open known safe test chat from list, duplicate/ambiguous title; show numbers; open a channel or forum topic; scroll/reorder and repeat. Do not use private chat name in shared diagnostics; anonymize labels if sharing trace.
3. Discord and music: same scoped name test, media Play/Pause/Skip, scroll. Verify actual target visually; record what it heard, route chosen, outcome reason, latency. Use test draft for dictation, not send.
4. Maps nearby search -> relevant search UI confirmation; cancel route. Home/back, screen lock, resume idle. Try 3-step safe workflow.
5. Export redacted timing summary, optionally manually annotate errors. Prioritize failures by impact × frequency, then test smallest fix with before/after numbers, not expand 20 features at once.

## 9. Delivery milestones (ordered, not estimates of calendar time)

| Milestone | Work / acceptance | Owner surface |
|---|---|---|
| **M0: Instrument first** | Redacted command trace, typed reasons, baseline sessions, sound gate A/B. Document current known limitations. | `CommandTiming`, Diagnostics, speech/session tests, Settings |
| **M1: Daily-driver core** | Streamlined ready state; adaptive endpoint tests, bounded queue/rearm, model warmup study; target-specific freshness with one guarded dispatch; stable numbers and fallback. Test 100 actions, fail safely and verify acceptance. | Blood session/decision + Android native adapter; prioritize phone |
| **M2: Conversational commands** | Unified capability registry, scoped aliases, app packs Telegram/music/Discord/Maps, context help, trusted native intents, first-party Fish SDK prototype; dictation mode. Gate per capability on fixtures & phone. | Blood core + thin platform bindings |
| **M3: Small intelligence** | Corpus and held-out evaluation; n-gram/ranker + optional static embeddings in shadow; use only threshold-calibrated suggestions, evidence-driven routing. Compare FunctionGemma/d1 in separate experiments, no large default model. | experiments then pkg/core |
| **M4: Workflow reliability** | Observable receipts, user-authored local recipes, per-step result/preview/cancel, controlled draft and review. Small task planner only when needed. | Workflow contracts & app adapters |
| **M5: Polish/parity** | Context-first home/onboarding, consolidated settings, better HUD, accessibility/TalkBack and real Mac parity; evaluate ASR/OCR alternatives only against measured baseline. Optional Android Auto/assistant role experiments on parked car after dedicated tests. | Android/Mac UX, later platform integrations |

Parallelize only independent work after M0: synthetic fixture/benchmark, UI state reducer, and app capability discovery; coordinate shared interfaces and merge in tested small batches. Do not attempt the full roadmap in one refactor.

### Proposed backlog for the very next small release (P0)

1. Add structured redacted stage metrics and reason codes; build Test/Diagnostics dashboard with an exact “heard / resolved / outcome / ready” receipt and export.
2. Add **quiet/fast speech comparison** switch in test page; fix UI truth and default sound guard; verify ready transition and consecutive commands before changing VAD thresholds.
3. Replace full-list revalidation with conservative target-centric freshness **behind a tested flag**, compare false-negative and false-positive rates on dynamic Telegram fixture and real phone.
4. Unified registry/priority for the 20 daily phrases from usage: open app/current target, back, clearly scoped scroll, search, media, show controls, cancel, dictation. Generate contextual hints from actual eligible actions.
5. Measure before/after on the 10-minute test. Ship one APK when physical direct commands/stop/lock verified, not another architecture-only version.

**Recommendation:** most of Actwire's next gain is in M0–M2. Do the small model as a parallel shadow experiment once the corpus exists. Do not swap native framework, replace speech, add larger model or introduce more audio effects merely to address jank.

## Source references

- [Android Voice Access commands](https://support.google.com/accessibility/android/answer/6151854) and [settings](https://support.google.com/accessibility/android/answer/6151843): explicit labels/numbers/grid, editable mode and activation preferences.
- [macOS Voice Control](https://support.apple.com/en-au/guide/mac-help/mh40719/27/mac/27) and [customization](https://support.apple.com/guide/mac-help/customize-voice-control-mchl9899c8a5/mac): native discovery, edit/dictation, contextual hints.
- [Android AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) and [AccessibilityNodeInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo): native action/gesture, refresh/rejection and window capture contracts.
- [Android intents](https://developer.android.com/guide/components/intents-common), [deep links](https://developer.android.com/training/app-links/create-deeplinks), [App Actions](https://developer.android.com/develop/devices/assistant/intents): typed documented handoff paths.
- [PokeClaw](https://github.com/agents-io/PokeClaw): on-device tool/planning architecture; not adopted as a dependency.
- [AndroidWorld](https://github.com/google-research/android_world): reproducible parameterized tasks/state-based verification methodology.
- [FunctionGemma](https://ai.google.dev/gemma/docs/functiongemma), [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), [Model2Vec](https://github.com/MinishLab/model2vec), [Hematite](https://github.com/desboisGIT/hematite), [llama.blood-lfm3](https://github.com/m0vs7n3/llama.blood-lfm3) — possible comparative experiments and source donors, no current Actwire handset performance claim.
- Existing repo docs: [architecture](ARCHITECTURE.md), [Android native performance](ANDROID_NATIVE_PERFORMANCE.md), [models](MODELS.md), [visual fallback](VISUAL_FALLBACK.md), [validation](VALIDATION.md), [native sound feedback](SOUND_FEEDBACK.md). This roadmap builds on them, emphasizing the next device-qualified product slice.
