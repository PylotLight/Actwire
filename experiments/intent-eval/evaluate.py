#!/usr/bin/env python3
"""Compare the native Blood executable with the pinned deterministic model.
Explicit offline benchmark for the shadow-only experiment, not an app run.
"""
import argparse
import json
import math
import os
from pathlib import Path
import subprocess

import train


def percentile(values, p):
    values = sorted(values)
    return values[math.ceil(len(values)*p)-1]/1000


def main():
    cli = argparse.ArgumentParser()
    cli.add_argument("binary", type=Path)
    cli.add_argument("--repeat", type=int, default=10)
    args = cli.parse_args()
    if not 1 <= args.repeat <= 100:
        cli.error("--repeat must be 1..100")
    rows = train.load_rows()
    dev = [r for r in rows if r.split == "dev"]
    test = [r for r in rows if r.split == "test"]
    model = train.fit([r for r in rows if r.split == "train"])
    threshold = train.tune(dev, model)
    # The held-out benchmark compares EXACT integer logits, chosen label, and
    # real Blood baseline with the Python reference for every repeat.
    expected = []
    for r in test:
        p,m,z = train.predict(r.text,model,threshold)
        expected.append([train.baseline(r.text),p,str(m),*map(str,z)])
    base_ns, shadow_ns = [], []
    for i in range(args.repeat+1):
        out = subprocess.run([str(args.binary.resolve())], env={**os.environ,
            "ACTWIRE_SHADOW_GOALS":"\n".join(r.text for r in test)},
            check=True,capture_output=True,text=True,timeout=60)
        data = [s.split("\t") for s in out.stdout.splitlines()]
        assert len(data) == len(expected), "unexpected row count"
        for row, exp in zip(data, expected):
            assert row[:8] == exp, (row,exp)
            assert len(row) == 10
            b, s = map(int,row[8:])
            assert b >= 0 and s >= 0
            if i:  # exclude one full warm-up pass; do not include process startup
                base_ns.append(b)
                shadow_ns.append(s)
    print(json.dumps({"heldout_rows":len(test), "native_parity":True,
          "warm_measured_rows":len(base_ns),
          "baseline_p50_us":percentile(base_ns,.50),
          "baseline_p95_us":percentile(base_ns,.95),
          "shadow_p50_us":percentile(shadow_ns,.50),
          "shadow_p95_us":percentile(shadow_ns,.95),
          "binary_bytes":args.binary.stat().st_size},indent=2))


if __name__ == "__main__":
    main()
