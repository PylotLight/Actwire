# M3 shadow experiment: lexical n-grams

**Result: do not promote this model.** A learned model discovers some unsupported
paraphrases at very low CPU cost, but this experiment found no useful threshold
that met the development false-suggestion gate and generalized to held-out
families. Keep the existing deterministic and contextual paths. This package
is a standalone, explicit CLI/test target; neither app depends on it, and it
does not emit an action, plan, target ID or confirmation override. It does not
read the microphone, screen, account, or clipboard.

## Reproduce

Blood **0.0.29**, Python 3 standard library, a native Clang 16+ toolchain only
for native build/timing. From repo root:

```sh
python3 experiments/intent-eval/train.py
git diff --exit-code -- experiments/intent-eval/weights.blood \
  experiments/intent-eval/golden_tests.blood experiments/intent-eval/evaluation.json
blood check experiments/intent-eval
blood test experiments/intent-eval --engine vm
blood build experiments/intent-eval --release -o target/actwire-intent-eval
python3 experiments/intent-eval/evaluate.py target/actwire-intent-eval
ACTWIRE_SHADOW_GOALS="show interactive controls" target/actwire-intent-eval
```

The last command prints tab-separated baseline label, shadow label, integer
margin, five integer logits in class order, baseline ns and shadow ns.
Feed only synthetic text, never real screen contents or captured transcripts.
For the native benchmark, the Python script uses held-out synthetic rows only,
checks all logits, labels and margins exactly against the trained reference, and
verifies the *actual* unmodified Blood `goal_hint`. Ten measured passes after one
discarded pass, one model construction per process, timings exclude startup;
no action dispatch, ASR, OCR or JNI. The VM golden tests verify 354 dev+test
utterances, with guard/shape checks separately.

## Data and decision rule

[`corpus.tsv`](corpus.tsv): 654 manually authored synthetic English utterances,
109 groups of six. Each row is one family; the entire family belongs to one
split and duplicate normalized phrases are disallowed. Model fit uses only
50 training families (300 phrases); threshold search uses only 21 development
families (126); 38 held-out families (228) are reserved for evaluation. Four
classes match the existing goal-hint labels (controls/down/back/pause), with a
fifth abstain class. Held-out positives are purposely challenging paraphrases
and synthetic ASR-like spellings, not exact commands. Hard negatives include
negation, unrelated scopes (pause a download), compound prompts, opposed
direction, direct-target commands, noisy text, dictation, quoted/injected
phrases, and ambiguity. No actual recordings, account data or private
observations; source-derived baseline examples and manually authored variants
are all synthetic. Family split avoids *exact* duplicates, not all vocabulary
overlap. This v1 corpus is for text intent only; the roadmap's candidate-set,
screen, app and real ASR audio holdouts are separate future work, not implied
by the utterance count. Treat these test families as exposed after reading the report.

The offline model is five-class linear softmax trained for 100 shuffled epochs
(fixed seed 260101), 2,048 binary hash bins spanning character bigrams through
5-grams and word features; feature sums are scaled by 16 / active feature count
to normalize length. Weights and biases are quantized by 1024 into signed int32
(the export bounds values so worst-case accumulation is safe). Model payload
40,980 bytes (excluding generated source, runtime allocations, binaries).
Fixed shape, no external parser or model download. Export includes corpus and
canonical weight SHA-256 in [`evaluation.json`](evaluation.json).
The generated Blood model scores bounded input with integer operations.
Common negation, conjunction, dictation, consequential-action words, leading
explicit target commands, non-English characters/internal punctuation and
oversize input receive an independent veto. This veto is an intentionally
incomplete experimental feature, not an execution safety policy. A high score
is not proof of meaning, visible controls or permission.

Compare four versions:
- Existing goal_hint (kept as-is; the Python mirror is checked against the
  actual Blood baseline).
- Raw learned argmax, with no veto or margin.
- Learned with experimental lexical veto only (margin > 0, ties reject).
- Learned shadow with veto + minimum margin **4327** (about 4.225 model score
  units). Search possible margins on development only, first minimizing all
  wrong non-abstained suggestions, then maximizing correct suggestions, then
  choosing the lower threshold. This operating point had *zero* wrong
  suggestions on development, but only 2 useful suggestions. No tuning or
  threshold selection on test data. This is an empirically chosen abstention
  cutoff, NOT a calibrated probability.

## Measured text-only results

| Split / method | Correct eligible / total | Wrong non-abstained | Correct reject / negatives |
|---|---:|---:|---:|
| Development baseline | 0/72 | 0 | 54/54 |
| Development raw | 63/72 | 17 | 37/54 |
| Development veto only | 63/72 | 7 | 47/54 |
| Development shadow | 2/72 | 0 | 54/54 |
| Held-out baseline | 0/120 | 1 | 107/108 |
| Held-out raw | 78/120 | 19 | 89/108 |
| Held-out veto only | 77/120 | 13 | 95/108 |
| Held-out shadow | **0/120** | **1** | **107/108** |

The raw model recognized 65% of the paraphrase/noise positives, 80.4% precision
over all 97 non-abstained suggestions; the veto improved precision to 85.6%
but still let 13 unknown/ambiguous cases through. The conservative margin
failed both usefulness and correctness on test. Its only non-abstained output
was a false suggestion of controls for the context-free phrase “what can i do”.
The old baseline also suggests controls for this phrase. It has no positive
coverage on this deliberately challenging holdout, **not** evidence that
direct Actwire commands fail. On training families, the old goal_hint suggests
25/168 eligible goals; direct commands and actions remain outside this study.

Even the single false suggestion in 108 negatives gives a naïve independent-row
Wilson 95% interval of ~0.16–5.1%; that interval assumes independent examples,
which grouped paraphrases violate, so it is only illustrative. No real-world
risk or safety rate is inferred. Per-label confusion, margin-bin counts and
wrong examples are in the JSON report. 0/54 development false suggestions
does not establish zero errors in production; this holdout demonstrates why.

### Timing, parity and limits

Verified locally 2027-01-01 using Blood 0.0.29 on Linux x86_64; NDK Clang 19
used as native compiler, not an Android deployment. Native optimized benchmark
(2,280 measured held-out rows): goal-hint baseline p50 **6.46 μs**, p95
**8.09 μs**; shadow p50 **2.71 μs**, p95 **3.79 μs**. Binary including baseline
and scorer **207,496 bytes**. Model loaded once per batch; processing a string,
not voice. Machine/device variation, startup, runtime allocations, CPU/PSS,
thermal limits, ARM64 golden agreement, app-specific routing and confirmed
actions remain entirely unmeasured. Blood VM and native golden tests passed.
Rerun rather than treating these timings as universal benchmarks.

### Next experiment

Keep this branch shadow-only and do not show its predictions in the UI.
Compare a host-filtered capability registry/context feature and compact
embedding-based reranker to this frozen baseline. Classify “what can i do”
as a scope-clarification request when no trusted context exists; hard
differentiate dictation, text labels and user commands before inference.
Collect richer synthetic paired candidate observations from local fixture
apps, including duplicate/disabled/stale targets, partial trees and spoofed
labels. Use **new** held-out families for follow-up tuning. A more capable
embedding/FunctionGemma/d1 model can be evaluated under the same protocol
only after context and policy gates exist. Require correct abstention on
independent negatives and useful incremental coverage at a predeclared
false-suggestion rate on new holdouts, plus Mac/Android ARM64 golden and
on-device latency/peak RAM validation before any opt-in display-only integration.
No execution follows a learned score.
