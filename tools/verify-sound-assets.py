#!/usr/bin/env python3
"""Verify the immutable, local Blood Sound catalogue before APK packaging."""
import hashlib, json, pathlib, re, struct, sys

root=pathlib.Path(sys.argv[1])
doc=json.loads((root/"catalog.json").read_text())
assert doc["schema"]==1 and re.fullmatch(r"[0-9a-f]{40}",doc["revision"])
assert len(doc["clips"]) in range(1,513), "Sound catalog exceeds bound or is empty"

def vorbis_ms(data):
    """Read the Vorbis identification header and final Ogg granule position.
    Independent duration check protects microphone guard timing without decoding.
    """
    offset=0
    rate=None
    granule=0
    serial=None
    ended=False
    while offset<len(data):
        assert not ended and data[offset:offset+5]==b"OggS\0"
        flags=data[offset+5]
        g,stream=struct.unpack_from("<QI",data,offset+6)
        count=data[offset+26]
        header=offset+27+count
        end=header+sum(data[offset+27:header])
        assert end<=len(data) and end>offset
        if rate is None:
            serial=stream
            assert flags&2 and data[header:header+7]==b"\x01vorbis"
            assert data[header+11]==1, "Expected mono"
            rate=struct.unpack_from("<I",data,header+12)[0]
            assert rate==48000
        assert stream==serial, "Chained Ogg streams are not supported"
        if g!=2**64-1:
            assert g>=granule
            granule=g
        ended=bool(flags&4)
        offset=end
    assert ended and rate and granule>0
    return (granule*1000+rate-1)//rate

seen=set()
for clip in doc["clips"]:
    ident=clip["id"]
    assert re.fullmatch(r"[a-z0-9_]{1,64}",ident) and ident not in seen
    assert clip["file"]==ident+".ogg" and 1<=clip["duration_ms"]<=3000
    if "category" in clip: assert isinstance(clip["category"],str) and 1<=len(clip["category"].strip())<=48
    if "label" in clip: assert isinstance(clip["label"],str) and 1<=len(clip["label"].strip())<=80
    if "tags" in clip: assert isinstance(clip["tags"],list) and len(clip["tags"])<=12 and all(isinstance(t,str) and 1<=len(t.strip())<=40 for t in clip["tags"])
    data=(root/clip["file"]).read_bytes()
    assert len(data)<=1024*1024 and hashlib.sha256(data).hexdigest()==clip["sha256"],ident
    ms=vorbis_ms(data)
    assert 1<=ms<=3000 and -25<=ms-clip["duration_ms"]<=5,(ident,ms,clip["duration_ms"])
    seen.add(ident)
assert {p.stem for p in root.glob("*.ogg")}==seen
assert (root/"NOTICE.md").is_file() and (root/"BLOOD-SOUND-LICENSE.txt").is_file()
packs=doc["packs"]
assert 1<=len(packs)<=16 and packs.get("off",{})=={}
for pack,events in packs.items():
    assert re.fullmatch(r"[a-z0-9_]{1,64}",pack) and isinstance(events,dict)
    assert all(value in seen for value in events.values()),pack
print(f"Verified {len(seen)} local mono Vorbis sound assets, durations, checksums and pack references")
