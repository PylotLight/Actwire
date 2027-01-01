#!/usr/bin/env bash
# Source this file and call android_toolchain to set up the current shell.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/toolchain.env"

android_toolchain() {
    local mode=$1 tools sdkmanager candidate cache archive hash platform blood_dir
    local packages=()
    if [[ -z "${JAVA_HOME:-}" && $(uname -s) == Darwin ]]; then
        JAVA_HOME=$(/usr/libexec/java_home -F -v "$ACTWIRE_JAVA_VERSION" 2>/dev/null) || JAVA_HOME=
        if [[ -z "$JAVA_HOME" ]] && command -v brew >/dev/null; then
            candidate=$(brew --prefix "openjdk@$ACTWIRE_JAVA_VERSION")/libexec/openjdk.jdk/Contents/Home
            if [[ -x "$candidate/bin/java" ]]; then JAVA_HOME=$candidate; fi
        fi
    fi
    if [[ -n "${JAVA_HOME:-}" ]]; then export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"; fi
    if ! java -version 2>&1 | awk -v version="$ACTWIRE_JAVA_VERSION" 'NR == 1 { ok = $3 ~ ("^\"" version "[.\"+-]") } END { exit !ok }'; then
        echo "Install JDK $ACTWIRE_JAVA_VERSION (macOS: brew install openjdk@$ACTWIRE_JAVA_VERSION), or set JAVA_HOME to its location." >&2
        return 1
    fi

    ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
    if [[ -z "$ANDROID_HOME" ]]; then
        ANDROID_HOME="$HOME/Android/Sdk"
        if [[ $(uname -s) == Darwin ]]; then
            ANDROID_HOME="$HOME/Library/Android/sdk"
            if [[ ! -d "$ANDROID_HOME" ]] && command -v brew >/dev/null; then
                candidate=$(brew --prefix)/share/android-commandlinetools
                if [[ -d "$candidate/cmdline-tools" ]]; then ANDROID_HOME=$candidate; fi
            fi
        fi
    fi
    export ANDROID_HOME ANDROID_SDK_ROOT="$ANDROID_HOME"
    export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$ACTWIRE_ANDROID_NDK"
    tools="$ANDROID_HOME/build-tools/$ACTWIRE_ANDROID_BUILD_TOOLS"
    sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
    if [[ ! -x "$tools/apksigner" || ! -x "$tools/aapt2" || ! -x "$tools/zipalign" ]]; then
        packages+=("build-tools;$ACTWIRE_ANDROID_BUILD_TOOLS")
    fi
    if [[ "$mode" == install ]]; then
        [[ -f "$ANDROID_HOME/platforms/android-$ACTWIRE_ANDROID_PLATFORM/android.jar" ]] || packages+=("platforms;android-$ACTWIRE_ANDROID_PLATFORM")
        [[ -d "$ANDROID_NDK_HOME" ]] || packages+=("ndk;$ACTWIRE_ANDROID_NDK")
    fi
    if [[ "$mode" != check && ${#packages[@]} -gt 0 ]]; then
        if [[ ! -x "$sdkmanager" ]]; then
            sdkmanager=$(command -v sdkmanager) || { echo 'Install Android SDK command-line tools first.' >&2; return 1; }
        fi
        # sdkmanager exits after consuming all prompts. yes then receives SIGPIPE.
        (set +o pipefail; yes | "$sdkmanager" --sdk_root="$ANDROID_HOME" --licenses >/dev/null) || return
        "$sdkmanager" --sdk_root="$ANDROID_HOME" --install "${packages[@]}" || return
    fi
    [[ -x "$tools/apksigner" && -x "$tools/aapt2" && -x "$tools/zipalign" ]] || {
        echo "Missing Android Build Tools $ACTWIRE_ANDROID_BUILD_TOOLS in $ANDROID_HOME" >&2; return 1;
    }
    if [[ "$mode" == signing ]]; then return 0; fi
    [[ -f "$ANDROID_HOME/platforms/android-$ACTWIRE_ANDROID_PLATFORM/android.jar" && -d "$ANDROID_NDK_HOME" ]] || {
        echo "Missing Android Platform $ACTWIRE_ANDROID_PLATFORM or NDK $ACTWIRE_ANDROID_NDK in $ANDROID_HOME" >&2; return 1;
    }

    cache=${ACTWIRE_TOOLCHAIN_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/actwire/android}
    blood_dir="$cache/blood-$ACTWIRE_BLOOD_VERSION"
    if [[ -z "${BLOOD:-}" ]]; then
        candidate="$HOME/.blood/toolchains/v$ACTWIRE_BLOOD_VERSION/blood"
        if [[ -x "$candidate" ]]; then
            BLOOD=$candidate
        elif [[ -d "$blood_dir" ]]; then
            BLOOD=$(find "$blood_dir" -type f -name blood -perm -111 -print -quit)
        elif [[ "$mode" == check ]]; then
            BLOOD=$(command -v blood) || { echo "Blood $ACTWIRE_BLOOD_VERSION is missing." >&2; return 1; }
        else
            case "$(uname -s)-$(uname -m)" in
                Darwin-arm64) platform=macos-arm64; hash=f9d08c66232ecf20ac9b57653e9556fd1f21e956e72cae2ba7cf829e303e7e86 ;;
                Linux-x86_64) platform=linux-x86_64; hash=9b79537d6096747979ea1d63d92a14aacd4a041ab8e1b4c6e8e74329ab421083 ;;
                Linux-aarch64) platform=linux-arm64; hash=7d89c373b932ae318c022644e7101fa9a2cd792ff293e76012c19abcc5b51025 ;;
                *) echo 'Set BLOOD to the pinned compiler for this host.' >&2; return 1 ;;
            esac
            archive="blood-$ACTWIRE_BLOOD_VERSION-$platform.tar.gz"
            android_install_archive "https://github.com/anomalyco/blood/releases/download/v$ACTWIRE_BLOOD_VERSION/$archive" "$hash" "$blood_dir" || return
            BLOOD=$(find "$blood_dir" -type f -name blood -perm -111 -print -quit)
        fi
    fi
    if [[ -z "${KOTLIN_HOME:-}" ]]; then
        candidate="$cache/kotlin-$ACTWIRE_KOTLIN_VERSION"
        if [[ "$mode" == install ]]; then
            android_install_archive "https://github.com/JetBrains/kotlin/releases/download/v$ACTWIRE_KOTLIN_VERSION/kotlin-compiler-$ACTWIRE_KOTLIN_VERSION.zip" \
                a623871f1cd9c938946948b70ef9170879f0758043885bbd30c32f024e511714 "$candidate" || return
        fi
        KOTLIN_HOME="$candidate/kotlinc"
    fi
    export BLOOD KOTLIN_HOME
    if ! "$BLOOD" --version | awk -v version="$ACTWIRE_BLOOD_VERSION" '$1 == "blood" && $2 == version {ok=1} END {exit !ok}'; then
        echo "Expected Blood $ACTWIRE_BLOOD_VERSION at $BLOOD" >&2; return 1
    fi
    if ! "$KOTLIN_HOME/bin/kotlinc" -version 2>&1 | awk -v version="$ACTWIRE_KOTLIN_VERSION" '$2 == "kotlinc-jvm" && $3 == version {ok=1} END {exit !ok}'; then
        echo "Expected Kotlin $ACTWIRE_KOTLIN_VERSION at $KOTLIN_HOME" >&2; return 1
    fi
}

android_install_archive() (
    local url=$1 sha=$2 destination=$3 staging actual extracted
    [[ ! -d "$destination" ]] || return 0
    mkdir -p "$(dirname "$destination")" || exit
    staging=$(mktemp -d "$destination.XXXXXXXX") || exit
    trap 'rm -rf "$staging"' EXIT
    curl -fLSs --retry 2 --connect-timeout 20 --max-time 300 "$url" -o "$staging/archive" || exit
    if command -v sha256sum >/dev/null; then
        actual=$(sha256sum "$staging/archive") || exit
    else
        actual=$(shasum -a 256 "$staging/archive") || exit
    fi
    [[ ${actual%% *} == "$sha" ]] || { echo "Checksum mismatch: $url" >&2; exit 1; }
    extracted="$staging/$(basename "$destination")"
    mkdir "$extracted" || exit
    case "$url" in
        *.zip) unzip -q "$staging/archive" -d "$extracted" || exit ;;
        *.tar.gz) tar -xzf "$staging/archive" -C "$extracted" || exit ;;
    esac
    # Rename on the same filesystem. A concurrent installer can win the race.
    mv -n "$extracted" "$(dirname "$destination")" || [[ -d "$destination" ]]
)

if [[ ${BASH_SOURCE[0]} == "$0" ]]; then
    set -euo pipefail
    case "${1:-install}" in install|signing|check) android_toolchain "${1:-install}" ;; *) exit 2 ;; esac
    if [[ -n "${GITHUB_ENV:-}" ]]; then
        for name in ANDROID_HOME ANDROID_SDK_ROOT ANDROID_NDK_HOME BLOOD KOTLIN_HOME; do
            if [[ -n "${!name:-}" ]]; then printf '%s=%s\n' "$name" "${!name}" >> "$GITHUB_ENV"; fi
        done
    fi
fi
