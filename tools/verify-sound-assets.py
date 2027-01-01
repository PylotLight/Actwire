#!/usr/bin/env python3
"""Verify the immutable local Blood Sound palette before APK packaging."""
import hashlib, json, pathlib, re, sys
root=pathlib.Path(sys.argv[1])
doc=json.loads((root/"catalog.json").read_text())
assert doc["schema"]==1 and re.fullmatch(r"[0-9a-f]{40}",doc["revision"])
seen=set()
for clip in doc["clips"]:
    ident=clip["id"]
    assert re.fullmatch(r"[a-z0-9_]+",ident) and ident not in seen
    assert clip["file"]==ident+".ogg" and 1<=clip["duration_ms"]<=3000
    data=(root/clip["file"]).read_bytes()
    assert data.startswith(b"OggS") and hashlib.sha256(data).hexdigest()==clip["sha256"],ident
    seen.add(ident)
assert {p.stem for p in root.glob("*.ogg")}==seen and (root/"NOTICE.md").is_file() and (root/"BLOOD-SOUND-LICENSE.txt").is_file()
assert len(seen)==35, "Expected the curated 35-clip palette"
print(f"Verified {len(seen)} local sound assets")
