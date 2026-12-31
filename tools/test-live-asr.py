#!/usr/bin/env python3
"""Native neural VAD and repeated finalization with one model/ASR handle.
Usage: python3 tools/test-live-asr.py ASR_OUTPUT_DIR
Requires CC, ffmpeg with flite, Python 3. Synthesized local test audio only.
"""
import ctypes as c
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
import wave

root=Path(__file__).resolve().parents[1]
folder=Path(sys.argv[1]).resolve()
lib=c.CDLL(str(folder / ('libactwire_asr.dylib' if sys.platform=='darwin' else 'libactwire_asr.so')))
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
    ('blood_thread_enter',[],c.c_int32),
    ('blood_thread_leave',[],None),
]:
    f=getattr(lib,name);f.argtypes=args;f.restype=result

with tempfile.TemporaryDirectory(prefix='actwire-vad-') as tmp:
    tmp=Path(tmp)
    # Use the exact production C endpoint detector rather than a Python duplicate.
    shim=tmp/'shim.c'; shim.write_text('#include "vad.h"\nstatic AwVad state;\nint score(unsigned p){return aw_vad_frame(&state,p);}\nvoid reset(void){aw_vad_reset(&state);}\n')
    suffix='.dylib' if sys.platform=='darwin' else '.so'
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
        for phrase in ['Click next.', 'Open calculator.']:
            wav=tmp/'speech.wav'
            subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-f','lavfi','-i',f"flite=text='{phrase}':voice=slt",'-af','apad=pad_dur=2','-ar','16000','-ac','1','-c:a','pcm_s16le','-y',str(wav)],check=True)
            with wave.open(str(wav),'rb') as w: audio=w.readframes(w.getnframes())
            audio=b'\0'*(16000*2//2)+audio # 500ms silence before speech
            lib.asr_begin(handle,1,0);lib.asr_vad_reset(vad);endpoint.reset()
            words=[];pre=bytearray();segment=bytearray();final=None;start=False
            scores=[];start_time=time.perf_counter()
            for i in range(0,len(audio)-1023,1024):
                raw=audio[i:i+1024];buf=c.create_string_buffer(raw)
                prob=lib.asr_vad_probability(vad,buf,512)
                assert 0<=prob<=1000,prob
                scores.append(prob);evt=endpoint.score(prob)
                if evt in (0,1):
                    pre.extend(raw);pre=pre[-8192:]
                    if evt==0: continue
                    start=True; segment.extend(pre);pre.clear()
                else: segment.extend(raw)
                assert evt!=4
                if evt==3:
                    assert not feed(bytes(segment),2,words)
                    final=' '.join(words);break
                if len(segment)>=6400:
                    feed(bytes(segment),1,words);segment.clear()
            assert start and final is not None,(max(scores),len(scores),final)
            assert final.lower().rstrip('.!?')==phrase.lower().rstrip('.!?'),final
            print(f'{final!r} endpoint at {(i+1024)/32000:.3f}s audio; total compute {time.perf_counter()-start_time:.2f}s; probability max {max(scores)}')
        print('PASS: two separate voice endpoints with one model and one capture-equivalent recognition handle')
    finally:
        if vad:lib.asr_vad_close(vad)
        if handle:lib.asr_close(handle)
        lib.blood_thread_leave()
