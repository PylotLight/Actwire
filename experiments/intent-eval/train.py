#!/usr/bin/env python3
"""Offline synthetic-only character n-gram model; writes diffable Blood source and report.
No third-party dependencies, network, captures or host integration.
"""
from collections import Counter
from dataclasses import dataclass
from hashlib import sha256
import json
import math
from pathlib import Path
import random
import re

HERE = Path(__file__).resolve().parent
LABELS = ("controls", "down", "back", "pause", "abstain")
DIM = 2048
SCALE = 1024
FEATURE_SCALE = 16
SEED = 260101
EPOCHS = 100

# Model-free vetoes; they deliberately do not grant permissions to anything.
DENY = frozenset(("no", "not", "never", "don't", "dont", "don", "cannot",
    "can't", "cant", "won't", "wont", "except", "instead", "unless",
    "if", "when", "maybe", "why", "how", "and", "or", "then", "but",
    "type", "dictate", "dictation", "say", "write", "spell", "quote", "insert",
    "send", "delete", "pay", "buy", "purchase", "call", "approve",
    "install", "transfer", "recording", "password", "passwords"))
FIRST_DENY = frozenset(("click", "tap", "press", "select"))

@dataclass(frozen=True)
class Row:
    split: str
    label: str
    family: str
    text: str


def load_rows():
    rows = []
    families = set()
    texts = set()
    for line in (HERE / "corpus.tsv").read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        split, label, family, *texts_for_family = line.split("|")
        assert split in ("train", "dev", "test") and label in LABELS
        assert family not in families and len(texts_for_family) >= 4
        families.add(family)
        for text in texts_for_family:
            key = normalize(text)
            assert key not in texts, f"Repeated utterance: {text!r}"
            texts.add(key)
            rows.append(Row(split, label, family, text))
    assert len(rows) >= 600
    return rows


def normalize(text):
    text = re.sub(r"[ \t\r\n]+", " ", text).strip(" ")
    text = text.translate(str.maketrans("ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz"))
    return text.rstrip(".?! ")


def guarded(text):
    if not text or len(text.encode()) > 256 or not text.isascii():
        return True
    # Trailing punctuation is normalized; quotes and internal punctuation fail closed.
    text = normalize(text)
    words = text.split()
    return (not 2 <= len(words) <= 24 or
        any(not (97 <= ord(ch) <= 122 or ch in " '") for ch in text)
        or words[0] in FIRST_DENY or bool(set(words) & DENY))


def h(gram, seed):
    for b in gram:
        seed = (seed * 131 + b) % DIM
    return seed


def features(text):
    norm = normalize(text)
    if len(text.encode()) > 256 or not norm or not norm.isascii():
        return []
    padded = ("^" + norm + "$").encode()
    bins = {h(padded[i:i+n], n) for n in (2, 3, 4, 5)
            for i in range(len(padded) - n + 1)}
    bins.update(h(w.encode(), 17) for w in norm.split())
    return sorted(bins)


def fit(rows):
    # A real multiclass softmax fit. Hash bins are binary; fixed normalization
    # limits the advantage of long utterances. All random operations are seeded.
    weights = [[0.0] * DIM for _ in LABELS]
    bias = [0.0] * len(LABELS)
    samples = [(features(r.text), LABELS.index(r.label)) for r in rows]
    samples = [(f, y) for f, y in samples if f]
    rng = random.Random(SEED)
    for epoch in range(EPOCHS):
        rng.shuffle(samples)
        rate = 0.08 / (1 + epoch / 40)
        for f, y in samples:
            fac = FEATURE_SCALE / len(f)
            logits = [b + fac * sum(w[i] for i in f) for b,w in zip(bias,weights)]
            probs = [math.exp(v-max(logits)) for v in logits]
            z = sum(probs)
            for k in range(len(LABELS)):
                delta = rate * ((1.0 if k == y else 0.0) - probs[k]/z)
                bias[k] += delta
                for i in f:
                    weights[k][i] += delta*fac
    # Quantize once. No floats or platform-specific kernels in inference.
    quant_bias = [round(x*SCALE) for x in bias]
    quant_weights = [[round(x*SCALE) for x in w] for w in weights]
    # Ensure worst-case int32 accumulation (16*2048*32767) fits.
    assert all(abs(x) < 32768 for x in quant_bias)
    assert all(abs(x) < 32768 for row in quant_weights for x in row)
    return quant_bias, quant_weights


def trunc_div(x, n):
    return (abs(x) // n) * (-1 if x < 0 else 1)


def logits(text, model):
    b, w = model
    fs = features(text)
    if not fs:
        return b.copy()
    return [bb + trunc_div(FEATURE_SCALE * sum(wk[i] for i in fs), len(fs))
            for bb,wk in zip(b,w)]


def raw_predict(text, model):
    scores = logits(text, model)
    order = sorted(range(len(scores)), key=lambda k: (-scores[k], k))
    return LABELS[order[0]], scores[order[0]]-scores[order[1]], scores


def predict(text, model, threshold):
    label, margin, scores = raw_predict(text, model)
    return ("abstain" if guarded(text) or margin < threshold or margin == 0 else label), margin, scores


# This mirror is checked against the real Blood goal_hint on every golden test row.
# Keep the existing baseline intact: no lexical tuning against this corpus.
STOP = frozenset("i me my the a to can could please you want would like on this of is".split())
ALIAS = {"see":"show","buttons":"options","go":"return","audio":"music"}
BASE = {
    "controls": ["what can i do here","what can i tap","show available options","which buttons are available","what is clickable on this screen"],
    "down": ["keep reading","read more","see the rest of the page","what comes next below","more content below","show more content below"],
    "back": ["take me back","return to the previous screen","go to the last page","where i was before","go back one screen"],
    "pause": ["pause the music","quiet the music","stop playback","silence the audio","give me a break from the music"],
    "abstain": ["read this aloud","what music is playing","go to the next page","turn the music down","show previous track","what time is it"],
}


def goal_features(text):
    return {ALIAS.get(w,w) for w in normalize(text).split(" ") if w not in STOP}


def baseline(text):
    if not text or len(text.encode()) > 256:
        return "abstain"
    words = goal_features(text)
    if not 2 <= len(words) <= 12:
        return "abstain"
    rows = [(label,goal_features(s)) for label,ts in BASE.items() for s in ts]
    if not words <= set().union(*(terms for _,terms in rows)):
        return "abstain"
    best = second = 0
    winner = "abstain"
    for label,terms in rows:
        score = 200*len(words & terms)//(len(words)+len(terms))
        if score > best:
            if winner != label:
                second = best
            best, winner = score, label
        elif winner != label and score > second:
            second = score
    return winner if best >= 75 and best >= second+15 else "abstain"


def metrics(rows, chosen):
    labels = [r.label for r in rows]
    pairs = list(zip(labels,chosen))
    c = Counter(pairs)
    correct = sum(a == b and a != "abstain" for a,b in pairs)
    wrong = sum(a != b and b != "abstain" for a,b in pairs)
    missed = sum(a != "abstain" and b == "abstain" for a,b in pairs)
    negative = sum(a == "abstain" for a,b in pairs)
    false = sum(a == "abstain" and b != a for a,b in pairs)
    eligible = len(rows) - negative
    reject = negative-false
    return {"cases":len(rows),"eligible":eligible,"negatives":negative,
        "correct_suggestions":correct,"wrong_suggestions":wrong,"missed_eligible":missed,
        "correct_abstentions":reject,"false_suggestions_on_negative":false,
        "precision":correct/(correct+wrong) if correct+wrong else None,
        "recall":correct/eligible, "coverage":(correct+wrong)/len(rows),
        "negative_abstention":reject/negative,
        "confusion":{a:{b:c[a,b] for b in LABELS} for a in LABELS}}


def tune(dev, model):
    # Choose only on development families. Prefer 0 wrong if achievable,
    # then maximize correct suggestions. Positive >=1 threshold rejects ties.
    # A model with 0 useful suggestions is an honest negative result.
    available = [1] + sorted({raw_predict(r.text,model)[1] + 1 for r in dev})
    scores = []
    for thr in available:
        m = metrics(dev,[predict(r.text,model,thr)[0] for r in dev])
        scores.append((m["wrong_suggestions"],-m["correct_suggestions"],thr))
    return min(scores)[2]


def write_blood(model, threshold):
    b, weights = model
    def vec(data):
        return "[\n" + "\n".join("        "+", ".join(str(x) for x in data[i:i+16])+"," for i in range(0,len(data),16)) + "\n    ]"
    body = "// Generated by train.py; do not hand-edit. Synthetic corpus only.\nnamespace actwire.intent_eval\n\n"
    body += f"const MODEL_SCALE: i32 = {SCALE}\nconst MODEL_DIM: u64 = {DIM}\nconst MODEL_MARGIN: i32 = {threshold}\n"
    body += f"const MODEL_FEATURE_SCALE: i32 = {FEATURE_SCALE}\n\n"
    body += "fn model_bias() -> Vec<i32> { "+str(b)+" }\n\n"
    body += "fn model_weights() -> Vec<i32> { "+vec([x for w in weights for x in w])+" }\n"
    (HERE/"weights.blood").write_text(body)


def write_golden(rows, model, threshold):
    # Keep golden rows for both dev and heldout under VM; verify actual goals.blood.
    # JSON string escaping is valid Blood for corpus texts (ASCII).
    text = "// Generated by train.py. Includes development and held-out families; do not tune on test rows.\nnamespace actwire.intent_eval\n\n"
    text += 'test "integer shadow logits and baseline match Python on all development and heldout rows" {\n    let model = ShadowModel.new()\n'
    for r in rows:
        p,m,z = predict(r.text,model,threshold)
        prompt = json.dumps(r.text)
        text += f"    golden(model, {prompt}, {json.dumps(p)}, {json.dumps(baseline(r.text))}, {z}, {m})\n"
    text += "}\n"
    (HERE/"golden_tests.blood").write_text(text)


def main():
    rows = load_rows()
    groups = {s:[r for r in rows if r.split == s] for s in ("train","dev","test")}
    model = fit(groups["train"])
    threshold = tune(groups["dev"],model)
    weight_payload = json.dumps({"bias":model[0],"weights":model[1]},separators=(",",":")).encode()
    report = {
        "schema":"actwire-goal-charhash-v1","seed":SEED,"epochs":EPOCHS,"bins":DIM,
        "score_scale":SCALE,"feature_scale":FEATURE_SCALE,"margin_threshold":threshold,
        "int32_weight_bytes":(DIM+1)*len(LABELS)*4,
        "weight_sha256":sha256(weight_payload).hexdigest(),
        "corpus_sha256":sha256((HERE/"corpus.tsv").read_bytes()).hexdigest(),"splits":{}
    }
    for split, rs in groups.items():
        chosen = [predict(r.text,model,threshold)[0] for r in rs]
        raw = [raw_predict(r.text,model)[0] for r in rs]
        report["splits"][split] = {
            "families":len({r.family for r in rs}),
            "baseline":metrics(rs,[baseline(r.text) for r in rs]),
            "raw_argmax":metrics(rs,raw),
            "guard_only":metrics(rs,[predict(r.text,model,1)[0] for r in rs]),
            "shadow":metrics(rs,chosen),
            "guarded":sum(guarded(r.text) for r in rs),
            "wrong_rows":[{"family":r.family,"text":r.text,"expected":r.label,"suggested":p} for r,p in zip(rs,chosen) if p != "abstain" and p != r.label]
        }
        # Margin is not a probability; report empirical bins before margin and gate.
        # These diagnostic bins are not used to select a new threshold.
        raw_bins = []
        for lower, upper in ((0,1024),(1024,2048),(2048,4096),(4096,10**9)):
            subset = [(r,raw_predict(r.text,model)) for r in rs if not guarded(r.text)]
            pairs = [(r.label,p) for r,(p,m,_) in subset if lower <= m < upper and p != "abstain"]
            raw_bins.append({"score_range":[lower,upper],"suggestions":len(pairs),"correct":sum(a==b for a,b in pairs)})
        report["splits"][split]["margin_bins_unguarded_non_abstain"] = raw_bins
    write_blood(model,threshold)
    write_golden(groups["dev"]+groups["test"],model,threshold)
    (HERE/"evaluation.json").write_text(json.dumps(report,indent=2)+"\n")
    for s,v in report["splits"].items():
        print(s, v["families"], "families")
        for key in ("baseline","raw_argmax","guard_only","shadow"):
            print(" ",key, {k:x for k,x in v[key].items() if k not in ("confusion",)})
        print(" wrong",v["wrong_rows"])
    print("development-selected quantized margin",threshold)

if __name__ == "__main__":
    main()
