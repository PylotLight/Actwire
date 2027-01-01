#!/usr/bin/env bash
# Sign the internal aligned APK with the owner's stable, privately held key.
set -euo pipefail
APP=$(cd "$(dirname "$0")" && pwd)
source "$APP/toolchain.env"
VERSION=${1:?Usage: sign-release.sh VERSION OUTPUT_DIRECTORY [ALIGNED_APK]}
OUTPUT=${2:?Usage: sign-release.sh VERSION OUTPUT_DIRECTORY [ALIGNED_APK]}
CODE=$("$APP/version-code.sh" "$VERSION")
(( CODE >= 6 )) || { echo 'Release versions must be >=0.0.6.' >&2; exit 2; }
for name in ACTWIRE_RELEASE_KEYSTORE ACTWIRE_RELEASE_KEY_ALIAS ACTWIRE_RELEASE_STORE_PASSWORD ACTWIRE_RELEASE_KEY_PASSWORD ACTWIRE_RELEASE_CERT_SHA256; do
    [[ -n "${!name:-}" ]] || { echo "Missing signing setting: $name" >&2; exit 2; }
done
[[ -f "$ACTWIRE_RELEASE_KEYSTORE" ]] || { echo 'Release keystore is missing.' >&2; exit 2; }
EXPECTED=$(printf '%s' "$ACTWIRE_RELEASE_CERT_SHA256" | tr '[:upper:]' '[:lower:]')
CANONICAL=$(cat "$APP/release-cert.sha256")
[[ "$EXPECTED" =~ ^[0-9a-f]{64}$ && "$EXPECTED" == "$CANONICAL" ]] || {
    echo 'Signing fingerprint must equal the pinned canonical Android certificate.' >&2; exit 2;
}
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
TOOLS="$SDK/build-tools/$ACTWIRE_ANDROID_BUILD_TOOLS"
for tool in aapt2 apksigner zipalign; do
    [[ -x "$TOOLS/$tool" ]] || { echo "Missing Android Build Tools: $tool" >&2; exit 2; }
done
INPUT=${3:-"$APP/build/apk/aligned.apk"}
[[ -f "$INPUT" ]] || { echo 'Build the aligned APK first (ACTWIRE_SIGNING=deferred).' >&2; exit 2; }
badging=$("$TOOLS/aapt2" dump badging "$INPUT")
printf '%s\n' "$badging" | grep -F "package: name='com.pylotlight.actwire' versionCode='$CODE' versionName='$VERSION'" >/dev/null
printf '%s\n' "$badging" | grep -Fx "native-code: 'arm64-v8a'" >/dev/null
"$TOOLS/zipalign" -c -P 16 4 "$INPUT"
mkdir -p "$OUTPUT"
trap 'rm -f "$OUTPUT/Actwire-android-arm64.apk.tmp" "$OUTPUT/Actwire-android-arm64.apk.tmp.idsig"' EXIT
APK="$OUTPUT/Actwire-android-arm64.apk"
TMP="$APK.tmp"
# Ensure key identity before creating a distributable artifact; password arguments never contain values.
"$TOOLS/apksigner" sign --ks "$ACTWIRE_RELEASE_KEYSTORE" --ks-key-alias "$ACTWIRE_RELEASE_KEY_ALIAS" \
    --ks-pass env:ACTWIRE_RELEASE_STORE_PASSWORD --key-pass env:ACTWIRE_RELEASE_KEY_PASSWORD \
    --out "$TMP" "$INPUT"
verify=$("$TOOLS/apksigner" verify --verbose --print-certs "$TMP")
actual=$(printf '%s\n' "$verify" | awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}')
signers=$(printf '%s\n' "$verify" | grep -c '^Signer #[0-9][0-9]* certificate SHA-256 digest:' || true)
if [[ "$signers" != 1 || "$actual" != "$EXPECTED" ]]; then
    echo 'Signing certificate does not match the pinned repository fingerprint; refusing release.' >&2
    exit 2
fi
"$TOOLS/zipalign" -c -P 16 4 "$TMP"
mv "$TMP" "$APK"
# A digest file with the stable asset filename is directly usable with sha256sum -c.
(cd "$OUTPUT" && {
    if command -v sha256sum >/dev/null; then sha256sum Actwire-android-arm64.apk; else shasum -a 256 Actwire-android-arm64.apk; fi
} > Actwire-android-arm64.apk.sha256)
printf '%s\n' "$actual" > "$OUTPUT/Actwire-signing-cert.sha256"
echo "Verified signed ARM64 APK (version $VERSION, code $CODE, certificate $actual)"
