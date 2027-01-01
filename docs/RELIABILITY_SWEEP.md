# January reliability sweep — Android v0.0.23 candidate

This is an implementation pass across the [next-phase roadmap](NEXT_PHASE_ROADMAP.md),
not a claim to have physically qualified every Android app or completed Mac parity.

| Area | Implemented | Remaining qualification |
|---|---|---|
| M0 instrumentation | Numeric-only performance report with sample counts and p50/p95 from retained command timing records, capture final/drop/marker/overflow counters, observed-not-requested workflow receipts | Compare p95 on actual device; logs limited to retained events |
| M1 speech | Guarded sound effects during decision, quiet option, explicit working/rearm states, per-session Android NS/AEC, input-route/silenced interruption, optional spoken marker, no capture after device locks | OEM API effect availability, Bluetooth, actual acoustic echo, quick-follow-up latency; VAD thresholds unchanged |
| M1 target reliability | Target-specific fresh identity, complete scope/role/geometry/label/action checks, stable numbered options across unrelated changes, stricter duplicate protection, guarded semantic tap fallback | Device app-specific UI acceptance with Telegram forums and custom media app |
| M2 context | Pure Blood capability catalog for Telegram, Discord, Spotify, YouTube Music and Maps; exact scoped aliases and contextual “what can I say here?” based on actual eligible targets | More app packs based on real fixture evidence; no blind generic label matching |
| M3 intelligence | [654 utterances, separate family splits, 40 KB quantized Blood classifier](../experiments/intent-eval/README.md), deterministic baseline vs learned evaluation | Not promoted: 19 wrong suggestions on held-out raw model; conservative threshold fails recall. Need representative labeled context data, no larger default model |
| M4 workflows | Observe expected foreground package, stop at unknown intermediate outcome, only unique app/control, no implicit fallback to another handler, one media request rather than replay/toggle, reject unimplemented search payload instead of dropping it | More verified postconditions, actual user recipes, app integrations. A route request is not route completion; audio active is not proof of track identity |
| M5 polish | Settings explains noise choices, routine confirmation switches, precise Home help and numeric diagnostics | Full real device UI/TalkBack, Mac parity, Android Auto and optional voice enrollment remain separate device work |

## Speaker isolation

The [competing speech experiment](SPEECH_NOISE_BENCHMARK.md) demonstrated that
equal-level speech from another synthetic voice could cause an unrelated valid
command. We tested a local [VoxLock enrolled-speaker extraction proof](../experiments/voice-isolation/README.md)
before the actual BloodASR engine: equal-level competing speech then produced
the intended command; the rival alone produced no final. A white-noise case
still produced an error. Two-thread Linux compute RTF 0.298 on a 14-second
upstream fixture, ~74 MiB model before runtime. This supports further testing,
not rollout as a default or an authentication claim. APK has no enrollment,
model or external speech service.

## Phone validation script

1. Update via same signing identity. Settings → Listening settings: leave noise
   reduction on if supported, compare echo off/on; keep media low. Start with
   sound feedback Quiet/Off. Test 10 exact commands, fast consecutive commands
   and Stop during Working, lock/unlock, permission and audio-route change.
2. With another person talking or TV playing, compare normal mode and Require
   Actwire before commands. Do not issue destructive or private actions as a
   test. Note false finals and missed owner command; speaker isolation is not
   included in this build.
3. Telegram chat list and forum: show controls, speak bare numbers, open known
   test chat, scroll/reorder and inspect badges. Say “what can I say here?” and
   “go to unread chats” when the real visible tab exists. Verify actual outcome.
4. Discord, music app and Maps: try contextual help, unique nav, map search and
   explicit media controls; observe that unknown actions are not sent twice.
5. Test “open Telegram then show controls”, “pause music then go home”, and
   failed/missing destination. Check final receipt and pause reason. Type into
   a local draft, Undo and stop.
6. Copy Settings → Diagnostics → Performance summary after 20+ commands. Send
   redacted numbers and actual observed outcome, not screenshots with private
   chat content unless intentionally sharing it.

No claimed latency improvement, owner-speaker recognition, complete third-party
app support, or platform parity until device testing supplies that evidence.
