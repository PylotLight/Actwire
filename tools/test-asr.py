#!/usr/bin/env python3
"""Native integration smoke test using the upstream pinned 16kHz speech fixture.
Build first: tools/build-asr.sh linux build/asr
Download the donor bench/atoms.wav fixture from SOURCE_COMMIT (see docs/ASR.md).
No microphone, external inference service or persistent recording is involved.
"""
import ctypes as c
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile
import time
import wave

if len(sys.argv) != 3:
    raise SystemExit('Usage: tools/test-asr.py ASR_OUTPUT_DIR atoms.wav')
output, fixture = map(Path, sys.argv[1:])
assert hashlib.sha256(fixture.read_bytes()).hexdigest() == '36718ccfb636286c28b33bdd416b9df15e469c5dbfe591dc9e6d07ca749b7816', 'Fixture hash mismatch'
lib_path = output / ('libactwire_asr.dylib' if sys.platform == 'darwin' else 'libactwire_asr.so')
lib = c.CDLL(str(lib_path.resolve()), mode=c.RTLD_LOCAL)
lib.asr_prepare.argtypes = [c.c_char_p, c.c_size_t, c.c_uint32, c.c_uint32]
lib.asr_prepare.restype = c.c_uint32
lib.asr_open.argtypes = lib.asr_prepare.argtypes
lib.asr_open.restype = c.c_uint64
lib.asr_begin.argtypes = [c.c_uint64, c.c_uint32, c.c_uint32]
lib.asr_begin.restype = None
lib.asr_hear.argtypes = [c.c_uint64, c.c_void_p, c.c_size_t, c.c_uint32, c.c_void_p, c.c_size_t]
lib.asr_hear.restype = c.c_uint32
lib.asr_close.argtypes = [c.c_uint64]
lib.asr_close.restype = None
lib.blood_thread_enter.argtypes = []
lib.blood_thread_enter.restype = c.c_int32
lib.blood_thread_leave.argtypes = []
lib.blood_thread_leave.restype = None
lib.blood_last_trap_msg.argtypes = []
lib.blood_last_trap_msg.restype = c.c_char_p
expected = 'Everything in the universe is made of matter. All matter is made of tiny particles called atoms.'
assert lib.blood_thread_enter() == 0
try:
    with tempfile.TemporaryDirectory(prefix='actwire-asr-smoke-') as temp:
        directory = os.fsencode(temp)
        model = Path(temp) / 'small'
        shutil.copyfile(output / 'small', model)
        started = time.monotonic()
        size = lib.asr_prepare(directory, len(directory), model.stat().st_size, 1)
        assert size > 0, lib.blood_last_trap_msg()
        print(f'Model prepared in {time.monotonic() - started:.2f}s')
        for run in range(2):  # prove close/open and fresh session, not one lucky handle
            handle = lib.asr_open(directory, len(directory), size, 1)
            assert handle, lib.blood_last_trap_msg()
            try:
                lib.asr_begin(handle, 1, 0)
                words = []
                live_count = 0
                out = c.create_string_buffer(2**21)
                def feed(raw, mode):
                    pcm = c.create_string_buffer(raw or b'\x00\x00')
                    length = lib.asr_hear(handle, pcm, len(raw)//2, mode, out, len(out))
                    assert length > 0, lib.blood_last_trap_msg()
                    return json.loads(out.raw[:length])
                with wave.open(str(fixture), 'rb') as recording:
                    assert (recording.getframerate(), recording.getnchannels(), recording.getsampwidth()) == (16000, 1, 2)
                    while raw := recording.readframes(6400):
                        result = feed(raw, 1)
                        assert 0 <= result['from'] <= len(words)
                        words = words[:result['from']] + [x[0] for x in result['words']]
                        if result['open']:
                            live_count += 1
                result = feed(b'', 2)
                assert 0 <= result['from'] <= len(words)
                words = words[:result['from']] + [x[0] for x in result['words']]
                final = ' '.join(words)
                assert live_count > 0 and result['open'] == '', (live_count, result)
                assert final == expected, final
                print(f'Run {run+1}: {live_count} live partials; final: {final}')
            finally:
                lib.asr_close(handle)
finally:
    lib.blood_thread_leave()
print('PASS: native streaming, final flush and session cleanup')
