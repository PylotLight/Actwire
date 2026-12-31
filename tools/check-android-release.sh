#!/usr/bin/env bash
# Read-only GitHub release/tag history check. Called before fetching toolchains and again before publish.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
VERSION=${1:?Usage: check-android-release.sh VERSION}
CODE=$("$ROOT/apps/android/version-code.sh" "$VERSION")
(( CODE >= 5 )) || { echo 'Release versions must be >=0.0.5.' >&2; exit 2; }
REPO=${GITHUB_REPOSITORY:-PylotLight/Actwire}
EXPECTED=${ACTWIRE_RELEASE_CERT_SHA256:?Missing pinned certificate fingerprint}
history=$(mktemp)
trap 'rm -f "$history"' EXIT
gh api "repos/$REPO/releases" --paginate --slurp > "$history"
# Check exact ref separately; do not accidentally reuse an existing manually-created source tag.
refs=$(gh api "repos/$REPO/git/matching-refs/tags/v$VERSION" --jq '.[] | .ref')
if printf '%s\n' "$refs" | grep -Fx "refs/tags/v$VERSION" >/dev/null; then
    echo "Tag v$VERSION already exists. Choose a new version." >&2
    exit 2
fi
PRIOR=$(python3 - "$history" "$VERSION" "$CODE" <<'PY'
import json,re,sys
history,version,wanted=sys.argv[1],sys.argv[2],int(sys.argv[3])
latest=None
for page in json.load(open(history)):
    for release in page:
        tag=release["tag_name"]
        if tag=="v"+version: sys.exit(f"Release {tag} already exists; choose a new version")
        asset_names=[asset["name"] for asset in release.get("assets",[])]
        assets=set(asset_names)
        # Only explicitly documented debug-signed previews. Never exempt a
        # stable release, a different preview tag, or a changed asset manifest.
        preview_manifests={
            "android-dev-ff44fa4": {
                "Actwire-dev-ff44fa4-arm64.apk",
                "Actwire-dev-ff44fa4-arm64.apk.sha256",
                "Actwire-dev-ff44fa4-signing-cert.sha256",
            },
            "android-dev-0.0.5": {
                "Actwire-dev-0.0.5-arm64.apk",
                "Actwire-dev-0.0.5-arm64.apk.sha256",
                "Actwire-dev-0.0.5-signing-cert.sha256",
            },
        }
        if tag in preview_manifests:
            preview_assets=preview_manifests[tag]
            if (release.get("prerelease") is True and release.get("draft") is False
                    and len(asset_names)==len(preview_assets) and assets==preview_assets):
                continue
            sys.exit(f"Preview release {tag} has unexpected status or assets; audit it first")
        if not any(asset.lower().startswith("actwire") and asset.lower().endswith(".apk") for asset in assets):
            continue
        m=re.fullmatch(r"v(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})",tag)
        if not m: sys.exit(f"Cannot infer versionCode for prior Android release {tag}; audit it first")
        major,minor,patch=map(int,m.groups())
        code=major*1000000+minor*1000+patch
        if code>=wanted: sys.exit(f"Android release {tag} has versionCode {code}; choose >{code}")
        if "Actwire-signing-cert.sha256" not in assets:
            sys.exit(f"Prior Android release {tag} lacks a certificate fingerprint; audit signing identity first")
        if latest is None or code>latest[0]: latest=(code,tag)
if latest: print(latest[1])
PY
)
if [[ -n "$PRIOR" ]]; then
    actual=$(gh release download "$PRIOR" --repo "$REPO" --pattern Actwire-signing-cert.sha256 --output - | tr -d '\r\n')
    if [[ "$actual" != "$EXPECTED" ]]; then
        echo "Prior Android release $PRIOR uses a different signing certificate; refusing incompatible update." >&2
        exit 2
    fi
fi
echo "Release v$VERSION (versionCode $CODE) is newer than existing Android releases."
