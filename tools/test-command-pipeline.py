#!/usr/bin/env python3
"""Prove local waveform -> final words -> native decision ABI; never execute."""
import ctypes as c
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile
import wave

asr_dir, command_lib, recording = map(Path, sys.argv[1:])
asr = c.CDLL(str((asr_dir / 'libactwire_asr.so').resolve()), mode=c.RTLD_LOCAL)
asr.asr_prepare.argtypes = [c.c_char_p, c.c_size_t, c.c_uint32, c.c_uint32]
asr.asr_prepare.restype = c.c_uint32
asr.asr_open.argtypes = asr.asr_prepare.argtypes
asr.asr_open.restype = c.c_uint64
asr.asr_begin.argtypes = [c.c_uint64, c.c_uint32, c.c_uint32]
asr.asr_begin.restype = None
asr.asr_hear.argtypes = [c.c_uint64, c.c_void_p, c.c_size_t, c.c_uint32, c.c_void_p, c.c_size_t]
asr.asr_hear.restype = c.c_uint32
asr.asr_close.argtypes = [c.c_uint64]
asr.asr_close.restype = None
for library in (asr,):
    library.blood_thread_enter.argtypes = []
    library.blood_thread_enter.restype = c.c_int32
    library.blood_thread_leave.argtypes = []
    library.blood_thread_leave.restype = None
assert asr.blood_thread_enter() == 0
try:
    with tempfile.TemporaryDirectory(prefix='actwire-command-test-') as tmp:
        folder = os.fsencode(tmp)
        model = Path(tmp) / 'small'
        shutil.copyfile(asr_dir / 'small', model)
        size = asr.asr_prepare(folder, len(folder), model.stat().st_size, 1)
        assert size > 0
        handle = asr.asr_open(folder, len(folder), size, 1)
        assert handle
        try:
            asr.asr_begin(handle, 1, 0)
            out = c.create_string_buffer(2**21)
            words = []
            open_count = 0
            def feed(raw, mode):
                pcm = c.create_string_buffer(raw or b'\x00\x00')
                length = asr.asr_hear(handle, pcm, len(raw)//2, mode, out, len(out))
                assert length > 0
                result = json.loads(out.raw[:length])
                assert 0 <= result['from'] <= len(words)
                words[result['from']:] = [x[0] for x in result['words']]
                return result['open']
            with wave.open(str(recording), 'rb') as wav:
                assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
                while raw := wav.readframes(4000):
                    if feed(raw, 1):
                        open_count += 1
            assert not feed(b'', 2)  # final excludes unstable preview
            final = ' '.join(words)
            assert open_count > 0 and final.lower().rstrip('.!?') == 'click next', (open_count, final)
            print(f'Final audio transcript: {final!r}; received {open_count} nonempty partials')
        finally:
            asr.asr_close(handle)
finally:
    asr.blood_thread_leave()

matcher = c.CDLL(str(command_lib.resolve()), mode=c.RTLD_LOCAL)
matcher.blood_thread_enter.argtypes = []
matcher.blood_thread_enter.restype = c.c_int32
matcher.blood_thread_leave.argtypes = []
matcher.blood_thread_leave.restype = None
matcher.actwire_decide.argtypes = [c.c_char_p, c.c_size_t, c.c_char_p, c.c_size_t, c.c_void_p, c.c_size_t]
matcher.actwire_decide.restype = c.c_uint32
assert matcher.blood_thread_enter() == 0
try:
    for rows, expected in [
        (b'1\tCancel\n2\tNext', 'ready\t2\tnext'),
        (b'1\tNext\n2\tNEXT', 'ambiguous\t0\tnext'),
        (b'1\tRefresh', 'no_match\t0\tnext'),
    ]:
        text = final.encode('utf8')
        response = c.create_string_buffer(1024)
        n = matcher.actwire_decide(text, len(text), rows, len(rows), response, len(response))
        actual = response.raw[:n].decode('utf8')
        assert actual == expected, actual
        print(f'Matcher result: {actual}')
finally:
    matcher.blood_thread_leave()
print('PASS: real local ASR -> native Blood proposal/abstention; no OS action executed')
