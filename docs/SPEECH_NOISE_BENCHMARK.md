# Competing speech baseline (synthetic, single-channel)
 
Run on an x86-64 Linux host using the pinned local BloodASR engine:

```sh
tools/build-asr.sh linux /tmp/actwire-linux-asr
python3 tools/test-live-asr.py /tmp/actwire-linux-asr
python3 tools/test-competing-speech.py /tmp/actwire-linux-asr
```

The first test verifies exact production Blood streaming/reference endpoint parity
on synthetic silence, low absolute white noise and repeated command phrases. The
second deliberately mixes two independent flite voices (slt, awb), or seeded
uniform noise, with a known intended phrase. It reports final decoder outputs
and compute time, not Android actions. Clean speech must match `Click next`.
The other cases are measurements, not assertions of good transcription.
Both scripts use the same native engine as Android; they do not apply Android
NoiseSuppressor or AcousticEchoCanceler, and do not model room response, microphone
arrays or actual human speakers. Signal-to-interferer ratio is RMS over complete
zero-padded signals; gain is jointly limited to avoid intentional clipping.

Observed 1 January 2027 in cloud Linux x86-64, Blood 0.0.29, pinned model:
 
| Synthetic input | Final transcript |
|---|---|
| Intended alone | Click next. |
| Rival alone | The open calculator. |
| Intended + white noise (+10, 0, -10 dB) | Blank, all three |
| Intended + rival (+10 dB intended/rival) | I'll help you later. |
| Intended + rival (0 dB) | Open calculator. |
| Intended + rival (-10 dB) | The open calculator. |

The code makes the risk tangible: **the equal-level competing voice can
produce an unrelated but valid command**. Neural VAD identifies voice activity,
not the user's voice, and even a dominant voice can be mistranscribed. These
single examples do not establish accuracy/error rates, nor that any processing
improvement works. A silence/rejected result is not speaker identification.

For Android, compare clean/competing conditions with the new per-session noise
suppression, optional echo cancellation, media attenuation/headphones, guarded
cues/quiet mode and optional explicit Actwire command prefix. The marker blocks
unmarked final text before decision dispatch; it is not a biometric guarantee
or an alternative to appropriate review/confirmation. Record intended/recognized/
attempted/verified counts and redacted stage timing on actual devices. Any future
speaker-aware model requires calibrated noise/overlap testing, false-reject/
false-accept reporting, explicit opt-in and private local voice enrollment;
there is no such model in this release.
