# Hematite training spike

This standalone package pins Blood 0.0.28 and Hematite 0.4.0. It is deliberately not in the app workspace, so the overlay binaries do not carry ML dependencies.

From this directory with Blood 0.0.28 installed:

```sh
blood pkg fetch
blood test --engine vm
# Native compiler separately (Clang >= 16):
blood test
```

Two executable tests exercise the actual library: exact autodiff of a simple function, then 80 steps of least-squares gradient descent over six synthetic three-feature candidates. Loss must decrease by >70% and the matching synthetic probe must outrank an unrelated or contradictory candidate. This verifies that a small model can be trained from scratch using Hematite with a pure Blood BLAS provider. It does not train a linguistic or production UI model, does not collect commands, and does not connect to device control. There are no weights bundled in an app. The tests ran 2/2 on Blood's VM on 31 Dec 2026; native and phone inference performance remain untested.

Next: real isolated UI fixture dataset; feature schema; train/test split by app and paraphrase family; confidence calibration including abstain; versioned/checksummed weight export and bit/tolerance parity with the lightweight Blood inference loop.
