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
parser.add_argument('--voxlock', type=pathlib.Path, help='Optional pinned target-speaker models from experiments/voice-isolation/benchmark.py')
params=parser.parse_args()
folder=params.folder.resolve()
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
if params.voxlock is not None:
    import hashlib
    import sherpa_onnx
    import numpy as np
    from scipy.io import wavfile
    expected = {
        "voxlock_enroll.onnx": "850ed19ec52ff80421e4746b0028647f36ffba4997ab776b5180c49bd948f41e",
        "voxlock_chunk_int8.onnx": "2d1716a0df324188ec43e134ec72ba22d8ae13a7f2ce3a976a81113db844a65a",
    }
    for name, digest in expected.items():
        with (params.voxlock / name).open("rb") as model:
            assert hashlib.file_digest(model, "sha256").hexdigest() == digest, name
    # Separate enrollment phrase, same synthetic target voice; no user recording.
    with tempfile.TemporaryDirectory() as td:
        enroll=pathlib.Path(td)/"enroll.wav"
        wavfile.write(enroll,16000,np.asarray(phrase("This voice is the target. I am reading a separate sentence to provide a clean enrollment sample.","slt"),dtype=np.int16))
        config=sherpa_onnx.OnlineSpeechDenoiserConfig(model=sherpa_onnx.OfflineSpeechDenoiserModelConfig(
            voxlock=sherpa_onnx.OfflineSpeechDenoiserVoxLockModelConfig(
                enroll_model=str(params.voxlock/"voxlock_enroll.onnx"),
                chunk_model=str(params.voxlock/"voxlock_chunk_int8.onnx"),voice_sample=str(enroll)),
            num_threads=2,provider="cpu",debug=False))
        assert config.validate()
        for label,audio in list(cases):
            engine=sherpa_onnx.OnlineSpeechDenoiser(config)
            padded=np.asarray([0]*8000+audio+[0]*8000,dtype=np.float32)/32768
            chunks=[]
            for off in range(0,len(padded),512):
                chunks.append(np.array(engine(padded[off:off+512],16000).samples,dtype=np.float32))
            chunks.append(np.array(engine.flush().samples,dtype=np.float32))
            denoised=(np.clip(np.concatenate(chunks),-1,32767/32768)*32768).astype(np.int16).tolist()
            cases.append(("isolated "+label,denoised))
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
