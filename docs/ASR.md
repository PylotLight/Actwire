# M1: streaming local voice recognition

Mac and Android use a separate stateful Silero endpoint stream on top of this ABI. See [live voice control](LIVE_VOICE.md) for the current flow. The manual-stop diagram below records the original milestone.

Actwire uses the same native **BloodASR** TinyASR engine on both platforms. No OS/cloud speech service; no audio uploads, no dip into user transcripts for training, and no text insertion or automated actions from partial transcripts. A final transcript can enter the explicit M2 command proposal path.

```mermaid
flowchart LR
  Trigger[Explicit shortcut or overlay] --> Permission[OS microphone permission]
  Permission --> Capture[Platform capture: 16 kHz mono PCM16]
  Capture --> Queue[Bounded transient audio queue]
  Queue --> ASR[BloodASR: VAD and streaming inference]
  ASR --> Preview[Committed words + revisable partial]
  Capture --> Stop[Release microphone]
  Stop --> Final[Drain and finish recognition]
  Final --> Display[Final transcript / future command input]
  Display -. future explicit action approval .-> Decision[Typed command matcher]
```

## Android streaming interface

[SpeechWindow](../pkg/core/speech.blood) runs in the same runtime as BloodASR. [The build](../tools/build-asr.sh) stages that file in the isolated decoder namespace and includes it in the cache key. Android keeps its AudioRecord thread and a bounded queue. One inference worker owns the decoder and VAD handles.

1. Begin an untidied live take. Pass exactly 512 PCM16 samples to `asr_stream_frame` per call. The low four bits describe the event, bit 4 marks voice and bit 5 requests one read. Zero signals failure.
2. On a read request, call `asr_stream_read` once with both handles. A successful result is the number of UTF-8 bytes plus one. Zero signals failure. Live text includes a provisional suffix. Only an END event can dispatch committed words. A pending read or completed phrase rejects further frames.
3. For a completed decision or overflow, start a new take and call `asr_stream_reset`. Require 12 consecutive quiet frames if audio was discarded. For an overlong phrase reset the take alone so the window keeps draining until quiet. Stop or lock discards unfinished speech.

The original JSON ABI remains available to macOS and the [paired fixture test](../tools/test-live-asr.py). The test compares endpoint positions and final text from both interfaces.

## Build and model

`tools/build-asr.sh` fetches upstream source at commit [0ff88a0](https://github.com/SaddexRnx/BloodASR/tree/0ff88a0c09c547f6d0f14ae1c81e01301e784fdc), builds its exported engine namespace with Blood 0.0.30 (applying the `std.os.Libc` service-wiring patch that version requires), and adds resource-release and stateful Silero VAD exports. No upstream binaries or upstream build scripts are executed. Platform builds package the native library, English model and license notices; rebuilds check the cached model SHA-256 or download the exact model again. No weights in Git.

The donor's [English model](https://bloodasr.sdxrnx.xyz/languages/en) is 30,389,548 bytes with SHA-256 `c713954c2c20783b69137478aa4330fe66e5e21dac39aef8862dd6dc0f045ba5`. The model is Apache-2.0 (Telegram TinyASR, adapted by BloodASR), with MIT Silero VAD. Build packages retain the donor's `LICENSE`, `NOTICE` and `THIRD-PARTY.md`. Native model cache is approximately 37 MB after preparation. The application needs no network to recognize speech. English only in this milestone.

macOS uses ARM dot product. Android bundles one English asset and two engines. The serial ASR worker checks `AT_HWCAP & HWCAP_ASIMDDP` before opening the fast library. A missing capability, library or required symbol selects the baseline. The selected runtime stays bound for the process lifetime. Existing baseline prepared weights retain their path. The fast engine uses a separate `-dotprod-v1` directory so switching engines can cost another prepared cache on disk. See the [P0 measurements](ANDROID_NATIVE_PERFORMANCE.md#p0-instrument-before-changing-behavior-enable-arm-dot-product-asr) before drawing device performance conclusions.

## Native ABI

Generated `asr.h` defines the authoritative C ABI. Keep a single worker per engine session; use `blood_thread_enter`/`blood_thread_leave` for the foreign worker lifetime and check trap/error returns. Mic buffers are valid only for the call (immutable while borrowed). The `asr_hear` destination is exclusively owned by the caller during the call and the result is UTF-8 JSON, not NUL-terminated. Zero result means failure; use a non-null dummy sample pointer with zero samples to finalize. No PCM persisted.

1. `asr_prepare(folder, folder_len, size, 1)` converts verified `small` model to `ready1`, returning prepared size; keep under app-private storage. Cache keyed by the model identity. Prepare outside the UI thread.
2. `asr_open(folder, folder_len, ready_size, 1)` opens a model and returns a session handle, or zero. `asr_begin(handle, 1, 0)` begins live recognition without tidying the user's words.
3. Feed 16,000 signed little-endian PCM samples per second using `asr_hear(handle, pcm, n, 1, out, cap)`. The response `{"open":"new partial", "from":3,"words":[["new",0.2,0.4]]}` means replace committed tokens from index `from` onward with `words` and replace (never append) `open`. Committed text and open text are a preview, not a command trigger.
4. Stop capture, then drain and feed `what=2` with zero samples for finalization. The final `open` is empty; only final text is eligible for the future decision stage. Interrupted/cancelled sessions are discarded and may not trigger actions.
5. `asr_close(handle)` frees the live session/model descriptor. The host must reject stale events using its current session identity and invalidate callbacks on cancellation.

## Native integration test

A reproducible smoke test uses a donor speech fixture (`bench/atoms.wav`, not committed here). With Blood 0.0.30, Clang 16+ and Python 3:

```sh
tools/build-asr.sh linux build/asr
curl -fL https://raw.githubusercontent.com/SaddexRnx/BloodASR/0ff88a0c09c547f6d0f14ae1c81e01301e784fdc/bench/atoms.wav -o build/asr/atoms.wav
BLOOD_THREADS=2 python3 tools/test-asr.py build/asr build/asr/atoms.wav
```

The test checks the fixture digest and requires real partials and the exact final sentence across two consecutive open/close sessions. On 31 December 2026, a **native Linux** build with Clang 19 and Blood 0.0.28 passed both runs: 11 partial responses each and exact complete text. Model preparation took 0.44 seconds on that cloud environment. This is not a native macOS/Android performance measurement; actual device microphone routing, permission/overlay UX and latency are gates.

## Next phase

[M2 command path](COMMANDS.md) starts from a final, non-empty, current-epoch transcript only, and uses a bounded typed grammar and exact normalized accessibility candidate match with abstention and explicit approval. Typed postcondition verification follows. In M3 train the Hematite ranker using sanitized fixture pairs and retain an explicit abstain outcome. Never execute on provisional text or continuously infer while idle.
