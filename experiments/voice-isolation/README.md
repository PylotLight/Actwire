# Noisy rooms and target-speaker isolation

This is a **separate, offline model experiment**, not an Android dependency or a
claim that the APK recognizes its owner. Device noise suppression and acoustic echo
cancellation (where Android actually supports them), guarded cue playback, media
attenuation and an optional explicit "Actwire" command prefix are much lighter
first steps. None identifies a person. Echo cancellation cannot reliably remove
another person talking nearby.

## Candidates

| Approach | Use | Decision |
|---|---|---|
| Android [noise suppression](https://developer.android.com/reference/android/media/audiofx/NoiseSuppressor) and [AEC](https://developer.android.com/reference/android/media/audiofx/AcousticEchoCanceler) | Existing capture session, device-specific | Native first; check actual effect availability, compare Off/On |
| [GTCRN](https://github.com/Xiaobin-Rong/gtcrn), [RNNoise](https://github.com/xiph/rnnoise) | Non-speech noise, CPU denoising | Evaluate 16 kHz ASR-aware GTCRN or RNNoise with explicit resampling; no speaker distinction |
| [VoxLock](https://github.com/arbazsiddiqui/voxlock) | **Enrolled target-speaker extraction**, streaming CPU | Promising, but 27M parameters and ~74 MiB model before runtime; isolate in experiment |
| [Sherpa speaker identification](https://k2-fsa.github.io/sherpa/onnx/speaker-identification/) | Compare a short utterance to an enrollment embedding | Optional explicit owner filter; reject uncertain matches, not identity authentication |

VoxLock upstream source and its [model card](https://huggingface.co/arbazsiddiqui/voxlock)
identify Apache-2.0. The pinned test fixture uses the upstream release
[sherpa-onnx-models-v2](https://github.com/arbazsiddiqui/voxlock/releases/tag/sherpa-onnx-models-v2)
with SHA-256 checks. [Sherpa's streaming API](https://github.com/k2-fsa/sherpa-onnx/blob/master/python-api-examples/online-speech-enhancement-voxlock-with-voice-sample.py)
allows an explicit >=3 second sample. We **require** an intentional enrollment
instead of automatically choosing the loudest person in a noisy room.

## Run the same proof

```sh
python3 -m venv /tmp/actwire-speaker-env
source /tmp/actwire-speaker-env/bin/activate
pip install sherpa-onnx==2.0.4 scipy numpy
python experiments/voice-isolation/benchmark.py --models /tmp/actwire-voice-models --fetch --threads 1 --chunk-ms 32
python experiments/voice-isolation/benchmark.py --models /tmp/actwire-voice-models --threads 2 --chunk-ms 32
```

On the Linux x86_64 host, 1 January 2027, pinned 77,585,672-byte enroll + INT8
chunk models, upstream 14.01-second fixture, 16 kHz stream:

| CPU threads | Initialize | Compute / audio | Real-time factor | chunk p50 / p95 |
|---:|---:|---:|---:|---:|
| 1 | 0.237 s | 5.651 s / 14.01 s | 0.403 | 12.60 / 14.98 ms |
| 2 | 0.310 s | 4.171 s / 14.01 s | 0.298 | 9.66 / 11.30 ms |

Both produced finite 14.01 s mono 16 kHz output. The upstream fixture has no
isolated ground-truth target track available here; these numbers establish
that streaming enrollment and inference execute, **not** target-speaker
accuracy, ASR improvement, phone power/real-time performance or protection from
recorded/replayed voices. Chunk compute time excludes algorithm buffering and
ASR/VAD/command dispatch. No audio, voiceprint, model binaries or dependencies are
bundled in Actwire.

## Integration gate

1. Collect opt-in local clean enrollment (3–10 sec) and distinct held-out
   commands, two talkers at several distances/SNRs, TV/music, vehicle noise,
   Bluetooth. Store only explicit owner enrollment, encrypted with platform
   key store; offer delete/re-enroll. No enrollment or microphone on background.
2. Test existing native capture Off/On, prefix, GTCRN and VoxLock; compare
   target command recall, false commands from other speaker, rejection rate,
   WER and postcondition receipts rather than perceived sound alone.
3. Keep AudioRecord at 16 kHz, native effects -> optional streaming extraction
   -> Silero VAD -> BloodASR. Warm only when armed by the user; time-bounded worker
   with no pass-through of uncertain frames while owner-only mode is selected.
   Compare ARM64 native CPU/GPU and phone thermals; 32 ms frame p95 must leave
   room for ASR, not simply be below 32 ms alone.
4. Optional speaker verifier after endpoint may abstain on too-short/unclear
   voice. Never treat it as authorization for payment, credential, send or
   protected actions. If model is missing or overloaded, explicitly pause;
   do not quietly disable an owner-only gate. On Stop/lock/capture change,
   reset extraction, identity and queued state; no automatic replay.
5. Only adopt a native Blood or narrow C ABI backend once measured device
   results justify model weight, dependencies, memory and power. Keep
   ordinary mode free of the extra model.
