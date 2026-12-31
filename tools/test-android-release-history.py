#!/usr/bin/env python3
"""Exercise the real release guard with a local mock gh; never call GitHub."""
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
CERT = (ROOT / "apps/android/release-cert.sha256").read_text().strip()
PREVIEW_TAG = "android-dev-ff44fa4"
PREVIEW_ASSETS = [
    "Actwire-dev-ff44fa4-arm64.apk",
    "Actwire-dev-ff44fa4-arm64.apk.sha256",
    "Actwire-dev-ff44fa4-signing-cert.sha256",
]
STABLE_ASSETS = ["Actwire-android-arm64.apk", "Actwire-signing-cert.sha256"]

def release(tag, assets, prerelease=False, draft=False):
    return {"tag_name": tag, "assets": [{"name": a} for a in assets],
            "prerelease": prerelease, "draft": draft}

preview = release(PREVIEW_TAG, PREVIEW_ASSETS, prerelease=True)
stable = release("v0.0.6", STABLE_ASSETS)
preview2_assets = [
    "Actwire-dev-0.0.5-arm64.apk",
    "Actwire-dev-0.0.5-arm64.apk.sha256",
    "Actwire-dev-0.0.5-signing-cert.sha256",
]
preview2 = release("android-dev-0.0.5", preview2_assets, prerelease=True)

with tempfile.TemporaryDirectory() as temp:
    mock = Path(temp) / "gh"
    mock.write_text("""#!/usr/bin/env python3
import os, sys
args = sys.argv[1:]
if args[:1] == ["api"] and args[1].endswith("/releases"):
    print(os.environ["MOCK_RELEASES"])
elif args[:1] == ["api"] and "/git/matching-refs/" in args[1]:
    print(os.environ.get("MOCK_REFS", ""))
elif args[:2] == ["release", "download"]:
    print(os.environ["MOCK_PREVIEW_CERT"] if args[2] == "android-dev-0.0.5" else os.environ["MOCK_CERT"])
else:
    sys.exit("Unexpected gh invocation: " + str(args))
""")
    mock.chmod(0o755)
    def check(label, releases, version="0.0.6", cert=CERT, refs="", expect=True, message="", preview_cert=CERT, expected=CERT):
        env = dict(os.environ, PATH=temp+os.pathsep+os.environ.get("PATH", ""),
                   ACTWIRE_RELEASE_CERT_SHA256=expected, MOCK_CERT=cert, MOCK_PREVIEW_CERT=preview_cert,
                   MOCK_RELEASES=json.dumps([releases]), MOCK_REFS=refs)
        run = subprocess.run(
            ["bash", str(ROOT / "tools/check-android-release.sh"), version],
            env=env, text=True, capture_output=True,
        )
        output = run.stdout + run.stderr
        assert (run.returncode == 0) == expect, f"{label}: {output}"
        assert not message or message in output, f"{label}: {output}"
        print(f"PASS {label}")

    check("exact published prerelease ignored", [preview])
    check("old preview ignored and canonical 0.0.5 certificate verified", [preview, preview2])
    check("0.0.5 preview wrong certificate rejected", [preview2], preview_cert="b"*64,
          expect=False, message="different signing certificate")
    check("version must advance past installed preview", [preview2], "0.0.5", expect=False, message=">=0.0.6")
    check("repository fingerprint cannot silently change", [preview2], expected="b"*64,
          expect=False, message="canonical identity")
    check("second preview wrong manifest rejected", [release("android-dev-0.0.5", PREVIEW_ASSETS, True)],
          expect=False, message="unexpected status or assets")
    check("second preview normal release rejected", [release("android-dev-0.0.5", preview2_assets)],
          expect=False, message="unexpected status or assets")
    check("second preview extra APK rejected", [release("android-dev-0.0.5", preview2_assets+["extra.apk"], True)],
          expect=False, message="unexpected status or assets")
    check("preview does not bypass matching stable history", [preview, stable], "0.0.7")
    check("preview does not bypass different stable certificate", [preview, stable],
          "0.0.7", cert="b"*64, expect=False, message="different signing certificate")
    check("same stable release rejected", [preview, stable], expect=False, message="already exists")
    check("higher stable version rejects downgrade", [preview, release("v0.0.7", STABLE_ASSETS)],
          "0.0.6", expect=False, message="choose >7")
    check("exact tag but normal release rejected", [release(PREVIEW_TAG, PREVIEW_ASSETS)],
          expect=False, message="unexpected status or assets")
    check("exact tag but draft rejected", [release(PREVIEW_TAG, PREVIEW_ASSETS, True, True)],
          expect=False, message="unexpected status or assets")
    check("exact tag but missing asset rejected", [release(PREVIEW_TAG, PREVIEW_ASSETS[:-1], True)],
          expect=False, message="unexpected status or assets")
    check("exact tag but extra APK rejected", [release(PREVIEW_TAG, PREVIEW_ASSETS+["Actwire-extra.apk"], True)],
          expect=False, message="unexpected status or assets")
    check("exact tag but duplicate name rejected", [release(PREVIEW_TAG, PREVIEW_ASSETS+[PREVIEW_ASSETS[0]], True)],
          expect=False, message="unexpected status or assets")
    check("different prerelease tag not exempted", [release("android-dev-other", PREVIEW_ASSETS, True)],
          expect=False, message="Cannot infer versionCode")
    check("ordinary malformed tag rejected", [release("broken-tag", STABLE_ASSETS)],
          expect=False, message="Cannot infer versionCode")
    check("stable release missing certificate rejected", [release("v0.0.6", [STABLE_ASSETS[0]])],
          "0.0.7", expect=False, message="lacks a certificate fingerprint")
    check("existing source tag rejected", [preview], refs="refs/tags/v0.0.6",
          expect=False, message="Tag v0.0.6 already exists")
print("All 21 release history regression cases passed.")
