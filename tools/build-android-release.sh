#!/usr/bin/env bash
# Build with the pinned toolchain; the local path signs on this Mac, the hemvm
# path builds, signs and verifies natively inside the ARM64 VM guest.
set +x
set -euo pipefail
umask 077
ROOT=$(cd "$(dirname "$0")/.." && pwd)
APP="$ROOT/apps/android"
if [[ $# != 2 || ( "$1" != local && "$1" != hemvm ) ]]; then
    echo 'Usage: bash tools/build-android-release.sh local|hemvm VERSION' >&2
    exit 2
fi
backend=$1
version=$2
code=$("$APP/version-code.sh" "$version")
(( code >= 6 )) || { echo 'Release versions must be >= 0.0.6.' >&2; exit 2; }

source "$APP/toolchain.sh"
keystore=${ACTWIRE_RELEASE_KEYSTORE:-"$HOME/.actwire-signing/actwire-release.p12"}
password_file=${ACTWIRE_RELEASE_PASSWORD_FILE:-"$HOME/.actwire-signing/actwire-release-password"}
[[ -r "$keystore" && -r "$password_file" ]] || { echo 'The local release keystore or password file is missing.' >&2; exit 2; }

if [[ "$backend" == local ]]; then
    android_toolchain install
    ACTWIRE_VERSION_NAME="$version" ACTWIRE_SIGNING=deferred "$APP/build.sh"
    aligned="$APP/build/apk/aligned.apk"
else
    hemvm=${HEMVM:-}
    if [[ -z "$hemvm" ]]; then
        for candidate in hemvm "$ROOT/../HemVM/bin/hemvm" "$ROOT/../hemvm/bin/hemvm"; do
            if command -v "$candidate" >/dev/null 2>&1 && "$candidate" android build --help 2>&1 | grep -q -- '--cache-dir'; then
                hemvm=$candidate
                break
            fi
        done
    fi
    if [[ -z "$hemvm" ]] && command -v hemvm >/dev/null 2>&1 && hemvm android build --help 2>&1 | grep -q -- '--command'; then
        hemvm=hemvm
    fi
    [[ -n "$hemvm" ]] || { echo 'Set HEMVM to a HemVM binary with Android script-build support.' >&2; exit 1; }
    context=${HEMVM_ANDROID_CONTEXT:-android}
    platform=${HEMVM_ANDROID_PLATFORM:-linux/arm64}
    if ! docker --context "$context" info >/dev/null 2>&1; then
        echo "Starting dedicated HemVM profile '$context' on demand..." >&2
        "$hemvm" -p "$context" start --docker-only --no-activate --cpu 4 --memory 8 --disk 64
    fi
    extra_args=()
    if "$hemvm" android build --help 2>&1 | grep -q -- '--cache-dir'; then
        extra_args+=(--cache-dir /root/.blood --cache-dir /root/.cache)
    fi
    if [[ -n "${HEMVM_ANDROID_IMAGE:-}" ]]; then
        image=$HEMVM_ANDROID_IMAGE
    else
        image="actwire-builder:arm64-jdk$ACTWIRE_JAVA_VERSION-sdk$ACTWIRE_ANDROID_PLATFORM-bt$ACTWIRE_ANDROID_BUILD_TOOLS-ndkr31b1-blood$ACTWIRE_BLOOD_VERSION-kotlin$ACTWIRE_KOTLIN_VERSION"
        if ! docker --context "$context" image inspect "$image" >/dev/null 2>&1; then
            docker --context "$context" build --platform "$platform" --tag "$image" --file "$APP/hemvm.Dockerfile" "$APP"
        fi
    fi
    work=$(mktemp -d)
    verify_vol="actwire-verify-$$"
    cleanup() {
        rm -rf "$work"
        docker --context "$context" volume rm -f "$verify_vol" >/dev/null 2>&1 || true
    }
    trap cleanup EXIT
    # Sign inside the VM: HemVM streams the keystore and passwords into its
    # offline signing container (network none, read-only). Nothing is written
    # to the workspace snapshot.
    HEMVM_ANDROID_STORE_PASSWORD=$(cat "$password_file")
    HEMVM_ANDROID_KEY_PASSWORD=$HEMVM_ANDROID_STORE_PASSWORD
    export HEMVM_ANDROID_STORE_PASSWORD HEMVM_ANDROID_KEY_PASSWORD
    "$hemvm" android build "$ROOT" --context "$context" --image "$image" "${extra_args[@]}" \
        --command "ACTWIRE_VERSION_NAME=$version ACTWIRE_SIGNING=deferred ACTWIRE_ASR_CACHE_DIR=/root/.cache/actwire/asr ACTWIRE_OCR_CACHE_DIR=/root/.cache/actwire/ocr ./apps/android/build.sh" \
        --artifact apps/android/build/apk/aligned.apk \
        --keystore "$keystore" --alias "${ACTWIRE_RELEASE_KEY_ALIAS:-actwire-release}" \
        --output "$work/result"
    unset HEMVM_ANDROID_STORE_PASSWORD HEMVM_ANDROID_KEY_PASSWORD
    signed="$work/result/apps/android/build/apk/aligned-signed.apk"
    [[ -f "$signed" ]] || { echo 'HemVM signing did not produce the signed APK.' >&2; exit 1; }
    expected=$(cat "$APP/release-cert.sha256")
    # Verify inside the VM with the pinned image before publishing.
    docker --context "$context" volume create "$verify_vol" >/dev/null
    docker --context "$context" run --rm -i --platform "$platform" \
        -v "$verify_vol:/work" --entrypoint bash "$image" \
        -c 'cat > /work/app.apk' < "$signed"
    docker --context "$context" run --rm -i --platform "$platform" \
        -v "$verify_vol:/work:ro" \
        -e EXPECTED_CERT="$expected" -e ACTWIRE_VERSION_NAME="$version" \
        -e ACTWIRE_VERSION_CODE="$code" -e ACTWIRE_ANDROID_BUILD_TOOLS="$ACTWIRE_ANDROID_BUILD_TOOLS" \
        --entrypoint bash "$image" -s <<'VERIFY'
set -euo pipefail
tools="$ANDROID_HOME/build-tools/$ACTWIRE_ANDROID_BUILD_TOOLS"
badging=$("$tools/aapt2" dump badging /work/app.apk)
printf '%s\n' "$badging" | grep -F "package: name='com.pylotlight.actwire' versionCode='$ACTWIRE_VERSION_CODE' versionName='$ACTWIRE_VERSION_NAME'" >/dev/null
printf '%s\n' "$badging" | grep -Fx "native-code: 'arm64-v8a'" >/dev/null
"$tools/zipalign" -c -P 16 4 /work/app.apk
verify=$("$tools/apksigner" verify --verbose --print-certs /work/app.apk)
actual=$(printf '%s\n' "$verify" | awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}')
signers=$(printf '%s\n' "$verify" | grep -c '^Signer #[0-9][0-9]* certificate SHA-256 digest:' || true)
if [[ "$signers" != 1 || "$actual" != "$EXPECTED_CERT" ]]; then
    echo 'Signing certificate does not match the pinned repository fingerprint; refusing release.' >&2
    exit 2
fi
VERIFY
    out="$ROOT/dist/android/$version"
    mkdir -p "$out"
    cp "$signed" "$out/Actwire-android-arm64.apk"
    (cd "$out" && {
        if command -v sha256sum >/dev/null; then sha256sum Actwire-android-arm64.apk; else shasum -a 256 Actwire-android-arm64.apk; fi
    } > Actwire-android-arm64.apk.sha256)
    printf '%s\n' "$expected" > "$out/Actwire-signing-cert.sha256"
    echo "Verified signed ARM64 APK (version $version, code $code, certificate $expected)"
    exit 0
fi

export ACTWIRE_RELEASE_KEYSTORE="$keystore" ACTWIRE_RELEASE_KEY_ALIAS=${ACTWIRE_RELEASE_KEY_ALIAS:-actwire-release}
ACTWIRE_RELEASE_STORE_PASSWORD=$(cat "$password_file")
export ACTWIRE_RELEASE_STORE_PASSWORD ACTWIRE_RELEASE_KEY_PASSWORD="$ACTWIRE_RELEASE_STORE_PASSWORD"
export ACTWIRE_RELEASE_CERT_SHA256=$(cat "$APP/release-cert.sha256")
"$APP/sign-release.sh" "$version" "$ROOT/dist/android/$version" "$aligned"
