#!/usr/bin/env python3
"""Baseline only: real BloodASR, synthetic clean/noisy/two-speaker fixtures.
No recording, no Android actions, no biometric enrollment. SNR is controlled
over whole zero-padded synthetic signals, not an in-room acoustic benchmark.
Requires Linux native build from tools/build-asr.sh and FFmpeg with flite.
"""
import argparse
import ctypes as c, pathlib, subprocess, struct, random, math, tempfile, shutil, os, time
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('folder', type=pathlib.Path, help='Linux BloodASR output directory')
folder=parser.parse_args().folder.resolve()
lib=c.CDLL(str(folder/'libactwire_asr.so'))
for name,args,result in [
('asr_prepare',[c.c_char_p,c.c_size_t,c.c_uint32,c.c_uint32],c.c_uint32),
('asr_open',[c.c_char_p,c.c_size_t,c.c_uint32,c.c_uint32],c.c_uint64),
('asr_begin',[c.c_uint64,c.c_uint32,c.c_uint32],None),
('asr_close',[c.c_uint64],None), ('asr_vad_open',[c.c_uint64],c.c_uint64),
('asr_vad_close',[c.c_uint64],None), ('asr_stream_reset',[c.c_uint64,c.c_bool],c.c_bool),
('asr_stream_frame',[c.c_uint64,c.c_void_p,c.c_size_t],c.c_uint32),
('asr_stream_read',[c.c_uint64,c.c_uint64,c.c_void_p,c.c_size_t],c.c_uint32),
('blood_thread_enter',[],c.c_int32),('blood_thread_leave',[],None)]:
    f=getattr(lib,name);f.argtypes=args;f.restype=result
def phrase(text,voice):
    b=subprocess.check_output(['ffmpeg','-v','error','-f','lavfi','-i',f"flite=text='{text}':voice={voice}",'-ar','16000','-ac','1','-f','s16le','-'])
    return list(struct.unpack('<'+'h'*(len(b)//2),b))
def rms(a): return math.sqrt(sum(x*x for x in a)/len(a))
def mix(a,b,snr):
    n=max(len(a),len(b));a=a+[0]*(n-len(a));b=b+[0]*(n-len(b))
    scale=rms(a)/max(rms(b),1)/10**(snr/20)
    result=[x+y*scale for x,y in zip(a,b)]
    gain=min(1,30000/max(1,max(map(abs,result))))
    return [int(x*gain) for x in result]
primary=phrase('Click next.','slt')
rival=phrase('Open calculator.','awb')
random.seed(27)
noise=[random.uniform(-1,1) for _ in primary]
cases=[('clean',primary),('rival only',rival)]
for snr in [10,0,-10]:
    cases.append((f'noise {snr:+}dB',mix(primary,noise,snr)))
    cases.append((f'talker {snr:+}dB',mix(primary,rival,snr)))
assert lib.blood_thread_enter()==0
try:
    with tempfile.TemporaryDirectory() as tmp:
        shutil.copyfile(folder/'small',pathlib.Path(tmp)/'small')
        p=os.fsencode(tmp); size=lib.asr_prepare(p,len(p),(folder/'small').stat().st_size,1)
        h=lib.asr_open(p,len(p),size,1); assert h
        v=lib.asr_vad_open(h); assert v
        try:
            out=c.create_string_buffer(262144)
            for label,audio in cases:
                lib.asr_begin(h,1,0); assert lib.asr_stream_reset(v,False)
                samples=[0]*8000+audio+[0]*32000
                results=[];start=time.perf_counter()
                for i in range(0,len(samples)-511,512):
                    frame=(c.c_int16*512)(*samples[i:i+512]);status=lib.asr_stream_frame(v,frame,512)
                    if status&32:
                        n=lib.asr_stream_read(h,v,out,len(out)); assert n
                        if status&15==4:
                            results.append(out.raw[:max(0,n-1)].decode(errors='replace'))
                            lib.asr_begin(h,1,0); assert lib.asr_stream_reset(v,False)
                print(f'{label:14}  {results!r} · {time.perf_counter()-start:.2f}s compute',flush=True)
                if label == 'clean': assert [r.lower().rstrip('.!?') for r in results] == ['click next'], results
        finally:lib.asr_vad_close(v);lib.asr_close(h)
finally:lib.blood_thread_leave()
