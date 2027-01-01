#!/usr/bin/env python3
"""Reproduce an offline, enrolled target-speaker streaming proof of concept.

No microphone access, no app integration, no audio or embeddings committed.
Download the upstream *test fixture* and models explicitly with --fetch.
For private voice tests supply local files; outputs are opt-in and local.
"""
import argparse
import hashlib
import json
import pathlib
import statistics
import time
import urllib.request

BASE = "https://github.com/arbazsiddiqui/voxlock/releases/download/sherpa-onnx-models-v2/"
FILES = {
    "voxlock_chunk_int8.onnx": "2d1716a0df324188ec43e134ec72ba22d8ae13a7f2ce3a976a81113db844a65a",
    "voxlock_enroll.onnx": "850ed19ec52ff80421e4746b0028647f36ffba4997ab776b5180c49bd948f41e",
    "voxlock_test_call.wav": "16342ff0b5cefb64cc012a3185c641f8762a78803fa0d9f4966b288669b132b4",
    "voxlock_test_voice_sample.wav": "a3cd4eba63f33ae1001a73144286e877802c141f8189c84ea1461b332817255f",
}


def verified(path, digest):
    return path.is_file() and hashlib.file_digest(path.open("rb"), "sha256").hexdigest() == digest


def prepare(directory, allow_fetch):
    directory.mkdir(parents=True, exist_ok=True)
    for name, digest in FILES.items():
        path = directory / name
        if not verified(path, digest):
            if not allow_fetch:
                raise RuntimeError(f"Missing or changed fixture: {name}. Run with --fetch.")
            temporary = path.with_suffix(path.suffix + ".tmp")
            with urllib.request.urlopen(BASE + name, timeout=60) as response, temporary.open("wb") as output:
                while block := response.read(1024 * 1024):
                    output.write(block)
            if not verified(temporary, digest):
                temporary.unlink(missing_ok=True)
                raise RuntimeError(f"Fixture checksum mismatch: {name}")
            temporary.replace(path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--models", type=pathlib.Path, required=True)
    parser.add_argument("--fetch", action="store_true")
    parser.add_argument("--input", type=pathlib.Path, help="Local input WAV; defaults to public test fixture")
    parser.add_argument("--enrollment", type=pathlib.Path, help="Local 3+ seconds of clean target speech")
    parser.add_argument("--output", type=pathlib.Path, help="Optional local result WAV")
    parser.add_argument("--threads", type=int, choices=(1, 2, 4), default=1)
    parser.add_argument("--chunk-ms", type=int, choices=(32, 64, 128), default=32)
    args = parser.parse_args()
    prepare(args.models, args.fetch)
    import numpy as np
    import sherpa_onnx
    from scipy.io import wavfile

    target = args.enrollment or args.models / "voxlock_test_voice_sample.wav"
    source = args.input or args.models / "voxlock_test_call.wav"
    rate, pcm = wavfile.read(source)
    enroll_rate, enroll_pcm = wavfile.read(target)
    if rate != 16000 or pcm.ndim != 1 or pcm.dtype != np.int16:
        raise ValueError("Input must be 16 kHz mono signed-16 WAV")
    if enroll_rate != 16000 or enroll_pcm.ndim != 1 or len(enroll_pcm) < 48000:
        raise ValueError("Enrollment must be 16 kHz mono with >=3 seconds of target speech")
    if len(pcm) > 16000 * 120:
        raise ValueError("Bound this experiment between 0 and 120 seconds")
    samples = pcm.astype(np.float32) / 32768.0
    config = sherpa_onnx.OnlineSpeechDenoiserConfig(
        model=sherpa_onnx.OfflineSpeechDenoiserModelConfig(
            voxlock=sherpa_onnx.OfflineSpeechDenoiserVoxLockModelConfig(
                enroll_model=str(args.models / "voxlock_enroll.onnx"),
                chunk_model=str(args.models / "voxlock_chunk_int8.onnx"),
                voice_sample=str(target),
            ),
            debug=False,
            num_threads=args.threads,
            provider="cpu",
        )
    )
    if not config.validate():
        raise RuntimeError("Invalid denoiser configuration")
    start = time.monotonic()
    engine = sherpa_onnx.OnlineSpeechDenoiser(config)
    initialization = time.monotonic() - start
    times = []
    chunks = []
    chunk = rate * args.chunk_ms // 1000
    start = time.monotonic()
    for offset in range(0, len(samples), chunk):
        t = time.monotonic()
        result = engine(samples[offset:offset + chunk], rate)
        times.append((time.monotonic() - t) * 1000)
        chunks.append(np.asarray(result.samples, dtype=np.float32))
    chunks.append(np.asarray(engine.flush().samples, dtype=np.float32))
    elapsed = time.monotonic() - start
    enhanced = np.concatenate(chunks)
    assert len(enhanced) > 0 and np.isfinite(enhanced).all()
    result = {
        "sherpa_onnx": sherpa_onnx.__version__,
        "threads": args.threads,
        "input_seconds": round(len(samples) / rate, 3),
        "model_bytes": sum((args.models / f).stat().st_size for f in FILES if f.endswith(".onnx")),
        "initialize_seconds": round(initialization, 3),
        "stream_seconds": round(elapsed, 3),
        "real_time_factor": round(elapsed / (len(samples) / rate), 3),
        "chunk_ms": args.chunk_ms,
        "chunk_compute_p50_ms": round(statistics.median(times), 3),
        "chunk_compute_p95_ms": round(float(np.quantile(times, .95)), 3),
        "output_seconds": round(len(enhanced) / engine.sample_rate, 3),
        "output_sample_rate": engine.sample_rate,
        "input_rms": round(float(np.sqrt(np.mean(samples ** 2))), 5),
        "output_rms": round(float(np.sqrt(np.mean(enhanced ** 2))), 5),
        "interpretation": "Computational smoke test only; no clean target reference or accuracy claim.",
    }
    print(json.dumps(result, indent=2))
    if args.output:
        wavfile.write(args.output, engine.sample_rate, (np.clip(enhanced, -1, 32767 / 32768) * 32768).astype(np.int16))


if __name__ == "__main__":
    main()
