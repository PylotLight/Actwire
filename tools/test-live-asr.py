#!/usr/bin/env python3
"""Exercise neural VAD, silence, noise and repeated endpoints on one ASR handle.
Use --pair with a macos-pair build on Apple Silicon. Default fixtures require
FFmpeg with flite. Use --pcm-dir for pre-rendered synthetic 16 kHz mono signed
16-bit little-endian commands, or --atoms for the pinned donor speech.
"""
import argparse
import ctypes as c
import hashlib
import json
import os
from pathlib import Path
import random
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import wave

root = Path(__file__).resolve().parents[1]
suffix = '.dylib' if sys.platform == 'darwin' else '.so'


def fixtures(atoms, pcm_dir):
    rng = random.Random(42)
    yield None, bytes(32000)
    yield None, struct.pack('<16000h', *(rng.randint(-800, 800) for _ in range(16000)))
    if atoms:
        assert hashlib.sha256(atoms.read_bytes()).hexdigest() == '36718ccfb636286c28b33bdd416b9df15e469c5dbfe591dc9e6d07ca749b7816'
        with wave.open(str(atoms), 'rb') as wav:
            assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
            speech = wav.readframes(wav.getnframes())
        expected = ['Everything in the universe is made of matter.', 'All matter is made of tiny particles called atoms.']
        for _ in range(2):
            yield expected, bytes(16000) + speech + bytes(64000)
    else:
        for phrase, filename in [('Click next.', 'click_next.pcm'), ('Open calculator.', 'open_calculator.pcm')]:
            if pcm_dir:
                speech = (pcm_dir / filename).read_bytes()
            else:
                speech = subprocess.check_output([
                    'ffmpeg', '-v', 'error', '-f', 'lavfi', '-i', f"flite=text='{phrase}':voice=slt",
                    '-ar', '16000', '-ac', '1', '-f', 's16le', '-'])
            assert speech and len(speech) % 2 == 0
            for _ in range(2):
                yield [phrase], bytes(16000) + speech + bytes(64000)


def run(folder, variant, fixtures):
    lib = c.CDLL(str(folder / ('libactwire_asr' + variant + suffix)), mode=c.RTLD_LOCAL)
    for name, args, result in [
        ('asr_prepare',[c.c_char_p,c.c_size_t,c.c_uint32,c.c_uint32],c.c_uint32),
        ('asr_open',[c.c_char_p,c.c_size_t,c.c_uint32,c.c_uint32],c.c_uint64),
        ('asr_begin',[c.c_uint64,c.c_uint32,c.c_uint32],None),
        ('asr_hear',[c.c_uint64,c.c_void_p,c.c_size_t,c.c_uint32,c.c_void_p,c.c_size_t],c.c_uint32),
        ('asr_close',[c.c_uint64],None),
        ('asr_vad_open',[c.c_uint64],c.c_uint64),
        ('asr_vad_probability',[c.c_uint64,c.c_void_p,c.c_size_t],c.c_uint32),
        ('asr_vad_reset',[c.c_uint64],None),
        ('asr_vad_close',[c.c_uint64],None),
        ('asr_stream_reset', [c.c_uint64, c.c_bool], c.c_bool),
        ('asr_stream_frame', [c.c_uint64, c.c_void_p, c.c_size_t], c.c_uint32),
        ('asr_stream_read', [c.c_uint64, c.c_uint64, c.c_void_p, c.c_size_t], c.c_uint32),
        ('blood_thread_enter',[],c.c_int32),
        ('blood_thread_leave',[],None),
    ]:
        f=getattr(lib,name);f.argtypes=args;f.restype=result

    with tempfile.TemporaryDirectory(prefix='actwire-vad-') as tmp:
        tmp=Path(tmp)
        # Use the exact production C endpoint detector rather than a Python duplicate.
        shim=tmp/'shim.c'; shim.write_text('#include "vad.h"\nstatic AwVad state;\nint score(unsigned p){return aw_vad_frame(&state,p);}\nvoid reset(void){aw_vad_reset(&state);}\n')
        subprocess.run([os.getenv('CC','cc'),'-std=c11','-shared','-fPIC','-I',str(root/'apps/macos/host'),str(shim),'-o',str(tmp/('vad'+suffix))],check=True)
        endpoint=c.CDLL(str(tmp/('vad'+suffix)))
        endpoint.score.argtypes=[c.c_uint32];endpoint.score.restype=c.c_int
        endpoint.reset.argtypes=[];endpoint.reset.restype=None
        shutil.copyfile(folder/'small',tmp/'small')
        path=os.fsencode(tmp)
        assert lib.blood_thread_enter()==0
        handle=vad=0
        try:
            size=lib.asr_prepare(path,len(path),(tmp/'small').stat().st_size,1)
            assert size
            handle=lib.asr_open(path,len(path),size,1); assert handle
            vad=lib.asr_vad_open(handle); assert vad
            out=c.create_string_buffer(262144)
            def feed(data,mode,words):
                buf=c.create_string_buffer(data or b'\0\0')
                n=lib.asr_hear(handle,buf,len(data)//2,mode,out,len(out))
                assert n>0
                res=json.loads(out.raw[:n])
                assert 0<=res['from']<=len(words)
                words[res['from']:]=[x[0] for x in res['words']]
                return res['open']
            results = []
            def reset():
                lib.asr_begin(handle, 1, 0)
                lib.asr_vad_reset(vad)
                endpoint.reset()

            for expected, audio in fixtures:
                reset()
                words, actual = [], []
                pre, segment = bytearray(), bytearray()
                start_time = time.perf_counter()
                for i in range(0, len(audio) - 1023, 1024):
                    raw = audio[i:i+1024]
                    buf = c.create_string_buffer(raw)
                    prob = lib.asr_vad_probability(vad, buf, 512)
                    assert 0 <= prob <= 1000, prob
                    evt = endpoint.score(prob)
                    if expected is None:
                        assert evt == 0, 'Unexpected speech activation'
                        continue
                    if evt in (0, 1):
                        pre.extend(raw)
                        pre = pre[-8192:]
                        if evt == 0:
                            continue
                        segment.extend(pre)
                        pre.clear()
                    else:
                        segment.extend(raw)
                    assert evt != 4
                    if evt == 3:
                        assert not feed(bytes(segment), 2, words)
                        final = ' '.join(words)
                        actual.append(final)
                        results.append((final, i))
                        reset()
                        words.clear()
                        segment.clear()
                    elif len(segment) >= 8192:
                        feed(bytes(segment), 1, words)
                        segment.clear()
                if expected is None:
                    continue
                assert [s.lower().rstrip('.!?') for s in actual] == [s.lower().rstrip('.!?') for s in expected], actual
                print(f'{len(actual)} endpoints; total compute {time.perf_counter()-start_time:.2f}s')
            # Replay the very same bytes through the Android Blood path.
            # A decode is consumed once. Only END can commit the returned text.
            assert lib.asr_stream_reset(vad, True)
            zero = c.create_string_buffer(1024)
            assert lib.asr_stream_frame(vad, zero, 511) == 0
            assert [lib.asr_stream_frame(vad, zero, 512) for _ in range(12)] == [7] * 11 + [8]
            replay = []
            for expected, audio in fixtures:
                lib.asr_begin(handle, 1, 0)
                assert lib.asr_stream_reset(vad, False)
                for i in range(0, len(audio) - 1023, 1024):
                    buf = c.create_string_buffer(audio[i:i+1024])
                    status = lib.asr_stream_frame(vad, buf, 512)
                    event = status & 15
                    assert 1 <= event <= 4
                    if expected is None:
                        assert status == 1
                    if status & 32:
                        n = lib.asr_stream_read(handle, vad, out, len(out))
                        assert 1 <= n <= len(out) + 1
                        assert lib.asr_stream_read(handle, vad, out, len(out)) == 0
                        if event == 4:
                            replay.append((out.raw[:n-1].decode(), i))
                            assert lib.asr_stream_frame(vad, zero, 512) == 0
                            lib.asr_begin(handle, 1, 0)
                            assert lib.asr_stream_reset(vad, False)
            assert results == replay, (results, replay)
            print('PASS: Blood streaming matches reference transcript and endpoint positions')
            return results
        finally:
            if vad:lib.asr_vad_close(vad)
            if handle:lib.asr_close(handle)
            lib.blood_thread_leave()


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('folder', type=Path)
parser.add_argument('--pair', action='store_true')
source = parser.add_mutually_exclusive_group()
source.add_argument('--atoms', type=Path)
source.add_argument('--pcm-dir', type=Path, help='directory containing click_next.pcm and open_calculator.pcm')
args = parser.parse_args()
folder = args.folder.resolve()
if args.pair:
    if sys.platform != 'darwin' or os.uname().machine != 'arm64':
        parser.error('--pair requires Apple Silicon')
    flag = c.c_int()
    rc = c.CDLL(None).sysctlbyname(b'hw.optional.arm.FEAT_DotProd', c.byref(flag),
                                   c.byref(c.c_size_t(c.sizeof(flag))), None, 0)
    if rc != 0 or flag.value != 1:
        parser.error('ARM dot product unavailable')
cases = list(fixtures(args.atoms, args.pcm_dir))
baseline = run(folder, '', cases)
if args.pair:
    fast = run(folder, '_dotprod', cases)
    assert fast == baseline, 'Transcript or endpoint mismatch'
    print('PASS: identical endpoints and committed transcripts across both engines')
print('PASS: silence, noise and repeated speech with one handle per engine')
