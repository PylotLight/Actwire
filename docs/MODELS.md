# Models and native training roadmap

## Android goal hints

The [Blood classifier](../pkg/core/goals.blood) compares a final utterance against 27 synthetic examples using token-set Dice similarity. It folds a few synonyms, rejects unfamiliar words, and requires a score of 75/100 and a 15-point lead over the next class. Scores measure overlap, not probability. No download, training service, saved speech or screen data is involved.

Android calls it only in the generic unknown-command help branch. The separate JNI result can suggest “Show controls”, “Scroll down”, “Go back” or “Pause music”. The user still has to say the command. For example, “I want to keep reading” suggests “Scroll down”. The model has no screen context and can confuse requests with similar words. Keep its output out of the action dispatcher.

Run from the repository root with Blood 0.0.30 and Bun.

```sh
blood build experiments/goals --release -o target/actwire-goals
bun experiments/goals/evaluate.ts target/actwire-goals
ACTWIRE_GOALS="What can I tap here?" target/actwire-goals
```

On 28 synthetic development cases, the first pass suggested 7 of 16 supported goals. After synonym and example tuning it suggested 12 correctly, missed 4 and declined all 12 negative cases. The [evaluation](../experiments/goals/evaluate.ts) measures the classifier alone, including example construction, excluding ASR, JNI and process startup. The prompts influenced tuning. Use fresh paraphrase families and ASR errors for a blind evaluation before drawing accuracy conclusions. See [Android smoke testing](../apps/android/README.md#headless-android-smoke-test-from-t3-code) for the on-device runner.

### Next Android model comparison

1. Compare the lexical baseline with a small supervised character n-gram linear classifier in Blood. Train offline, cap the vocabulary and measure false suggestions on negation, unrelated objects, compound requests and near-sounding ASR errors. Keep the same four labels and abstention.
2. For requests that need context, benchmark [FunctionGemma 270M](https://ai.google.dev/gemma/docs/functiongemma) with [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) as an optional local tool selector. At four bits per parameter, raw weights alone would be about 135 MB before runtime buffers and quantization metadata. Check model terms, compatible artifacts and target hardware first. No weights or runtime have been tested here.
3. For a first multi-step task such as “find a cafe nearby”, let the planner propose a bounded map search with a place category. Validate the arguments, show the proposal and check the resulting screen before another step. Route selection and navigation start remain user decisions. Compare cold start, warm p95, peak memory and incorrect proposals on a physical phone before considering a larger d1 model.

Do not put a general-purpose LLM in the hot path of a single tap. First ship deterministic actions with a bounded vocabulary. An action matcher can run in Blood with no big model loaded. Use the same observation, typed candidate and confidence contract on Android and Mac.

## Hematite: very relevant, but not yet PyTorch

[Hematite v0.4.0](https://github.com/desboisGIT/hematite/tree/v0.4.0) is MIT, uses Blood 0.0.28, provides f32/f64 tensors, no-copy views, reductions, matrix products, linear algebra, .npy I/O and automatic differentiation through a Graph. Its [digit example](https://github.com/desboisGIT/hematite/tree/v0.4.0/examples/digits) trains a small network from random weights; the project reports 328/360 held-out digits on its autograd example. It has CPU portable BLAS and optional native BLAS (Accelerate on Mac). There are no packaged neural layers/optimizers or GPU backend in 0.4; the [roadmap](https://desboisgit.github.io/hematite/#roadmap) puts them in later versions. Build/test dependency independently, keep weight format stable, and do not depend on unreleased features.

Useful candidates:
- [Marrow](https://github.com/codepawl/marrow) (MIT): training, tensors, optimizers, CPU/CUDA/Metal. Its [edge example](https://github.com/codepawl/marrow/tree/main/examples/edge) exports supported fixed F32 graphs to C99 with JNI sample; useful as a reference, not pure Blood inference on Android.
- [Bloodnet](https://github.com/srcnalt/bloodnet) (MIT): small CPU neural networks, custom differentiable models, serialized weights, some GPU training; experimental.
- [BLOOD-ML-LAB](https://github.com/AmiraliFirouzi/BLOOD-ML-LAB) (MIT): classical supervised learning implementations and reproducible benchmarks.
- [m2v-bd](https://github.com/arobida/m2v-bd): static semantic embeddings (including published small int8 model files); verify upstream and weights license before incorporating. On mobile use local files and explicit memory budget rather than shelling out to curl.

## Train our own compact ranker before attempting to train an LLM

The unit of training is a command + an observation + a **finite candidate set**, not a screenshot and arbitrary click coordinate. Score each candidate with shared coefficients; always include an explicit abstention target. Useful numeric features: normalized exact match, token overlap, fuzzy score, embedding cosine, enabled/visible/role flags, task step context and label uniqueness. Screen generation is a hard execution precondition, not a learned feature. User-directed permission and irreversible-action policy stay outside ML.

1. Generate synthetic JSONL fixtures and manually label a first small set of own non-sensitive commands in sandbox apps. Examples: settings, calculator, test notes, media search. Use account-free test fixtures, not private app transcripts.
2. Train a linear ranker or 2-layer MLP on pairs; include conflicting labels, ASR errors, negation, unknown commands, controls that disappeared, disabled nodes, false friends and no-match examples. Use listwise or pairwise loss; match deterministic baseline first.
3. Use split by app, UI layout and paraphrase family before fitting, not random neighboring frames. Evaluate top-1/macro, precision vs coverage, p95 latency, model bytes, confusion/abstention and calibration. Avoid training on confirmation/permission overrides.
4. Keep small model weights in versioned bounded numeric file and implement checked portable forward pass in Blood. Train offline from pseudonymized fixtures, then evaluate golden logits across Mac and ARM Android. No automatic continuous training by default; user may explicitly correct a suggestion. Export a model card and data provenance, schema/version/seed/hash.
5. Only if it adds measured quality, add semantic embeddings, or a larger decision model for ambiguous step selection. Do not require a model download for direct commands.

**Success gates:** for ordinary direct commands target <750 ms release-to-action and <50 ms ranker p95; abstain instead of executing uncertain candidate. Score actual execute/verify results (including false actions), not just classification. Review every high-risk proposal independent of score. These are goals, not measured phone performance. No model accuracy claim until holdout evaluation.

## Existing speech and reasoning donors

| Layer | Candidate | Fit / limits |
|---|---|---|
| ASR | [BloodASR](https://github.com/SaddexRnx/BloodASR) | Apache-2.0 TinyASR; Android 0.4.0 build uses baseline and ARM dotprod variants; ~30 MB per language. Desktop Windows/Linux already proven by author; Mac port needed. English model now selected and SHA-pinned; see [ASR](ASR.md). |
| ASR alternatives | [blood-stt](https://github.com/forktheseguys/blood-stt) | Five Blood engines, including TinyASR and Whisper; compare CPU/RAM. |
| Decision | [Tusk](https://github.com/ljt019/tusk) | MIT engine for Base Labs SystemOne Joey 2B, Elephant 9B, Mammoth 27B; NVIDIA/AMD today, no Android backend. |
| Decision | [llama.blood-lfm3](https://github.com/m0vs7n3/llama.blood-lfm3) | MIT engine, d1-2B single-pass decision readout, Q4 ~1.1 GB. Linux Vulkan bridge uses libvulkan.so.1; port NDK loader and kernels; validate weights against [d1 spec](https://github.com/m0vs7n3/llama.blood-lfm3/blob/main/docs/D1_SPEC.md) and license. Not phone-proven. |
| LLM/TTS | [blood-inference-engine](https://github.com/Conifer-Development/blood-inference-engine), [BloodLFM](https://github.com/shanmukh05/BloodLFM), [blood-infer](https://github.com/socialitehermit/blood-infer) | Pure Blood candidate CPU inference; ARM64 Linux or Mac evidence is not Android proof. |
| Snapdragon | [HexEngine](https://github.com/abdelkareemkobo/hexengine) | NPU research, reported unrooted OnePlus Pad 3 tests, exact SoC compatibility and APK integration required. |
| Reference | [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) | Android-optimized Gemma fallback benchmark only; non-Blood implementation. |

M1 builds bundle the verified English TinyASR weights (Apache-2.0) and notices. Do not bundle other model weights without checking their separate licences. Capture retains no training data.

## Implemented multi-step workflow planner (source, awaiting release/phone validation)

[`pkg/core/workflow.blood`](../pkg/core/workflow.blood) adds a pure Blood typed workflow planner wired through `actwire_workflow` / JNI to Android's `WorkflowPolicy.kt` and `CaptureService.kt`:

- **Bounded safe workflows (2–3 steps, `auto`):** chains `open`, `maps`, `home`, `back`, `scroll_down`, `scroll_up`, `media`, and terminal `show controls` (e.g. “Open Telegram then show controls”, “Pause music, go home, then open Maps”, “Keep reading then show what I can tap”). Each step carries an explicit risk class (`safe` | `review`) and verification expectation (`foreground` | `dispatched` | `display`). Foreground steps wait up to 2.4 s for the expected/changed package before advancing; any failure, lock, disconnect, or Stop aborts cleanly.
- **Abstract nearby place goals (1 step, `review`):** phrases such as “Find a cafe nearby” or “Where can I get coffee near me?” produce a reviewable `Search maps for <category>` plan card. Physical confirmation is required before opening Maps; route choice and navigation start remain user decisions.
- **Fail-closed safety:** dictation (`type`/`say`), fixture receipt sequences (`parse_fixture_sequence`), negation, URLs/deep links, >3 steps, non-terminal `show controls`, and consequential verbs (`send`, `delete`, `pay`, `buy`, `call`, `install`, etc.) are rejected up front.

Phone verification of foreground transition timing, map search handoff, and review card UX remains open. Next ML steps above (character n-gram classifier comparison and FunctionGemma 270M evaluation) remain unstarted experiments.

## Implemented experiment (M0, not bundled)

[`experiments/hematite`](../experiments/hematite) is a standalone, pinned Hematite 0.4.0 training spike. Both tests passed on Blood 0.0.28 VM (2/2): exact autodiff and real 80-step gradient descent on six synthetic candidate feature vectors. Loss decreases by more than 70% under the test criterion and held-out synthetic probes rank correctly. This is a plumbing proof, not real-world accuracy. Package lock is committed. This keeps experimental ML out of the phone and Mac binaries until we have measured evidence.
