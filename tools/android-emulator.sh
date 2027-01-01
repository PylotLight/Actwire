#!/usr/bin/env bash
# Dedicated Apple Silicon AVD. Never select a USB device or reuse a running AVD.
set -euo pipefail
cd "$(dirname "$0")/.."
source apps/android/toolchain.env
if [[ -z ${JAVA_HOME:-} && -d /opt/homebrew/opt/openjdk@17 ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}
export ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/$ACTWIRE_ANDROID_NDK}
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
avd=Actwire_API_35_ARM64
image='system-images;android-35;google_apis;arm64-v8a'
emulator="$ANDROID_HOME/emulator/emulator"
serial=emulator-5580
out=target/android-smoke
apk=${2:-apps/android/build/Actwire-dev.apk}

case ${1:-} in
    setup)
        sdkmanager --sdk_root="$ANDROID_HOME" --install platform-tools emulator "$image"
        if ! "$emulator" -list-avds | grep -Fxq "$avd"; then
            printf 'no\n' | avdmanager create avd --name "$avd" --package "$image" --device pixel_6
        fi
        "$emulator" -accel-check
        exit
        ;;
    smoke) ;;
    *) echo "Usage: bash tools/android-emulator.sh setup | smoke [APK]" >&2; exit 2 ;;
esac

[[ -x "$emulator" ]] && "$emulator" -list-avds | grep -Fxq "$avd" || {
    echo "Run bash tools/android-emulator.sh setup first." >&2; exit 1
}
[[ -f "$apk" ]] || { echo "Build apps/android/build.sh or supply an ARM64 APK." >&2; exit 1; }
mkdir -p "$out"
"${BLOOD:-blood}" build experiments/goals --release --target android-arm64 -o "$out/goals"
devices=$(adb devices)
if grep -q "^$serial[[:space:]]" <<< "$devices"; then
    echo "$serial is busy. Refusing to use an existing emulator." >&2
    exit 1
fi
"$emulator" -avd "$avd" -port 5580 -no-window -no-audio -no-snapshot -no-boot-anim \
    -gpu software -read-only >"$out/emulator.log" 2>&1 &
pid=$!
cleanup() {
    kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
}
trap cleanup EXIT
device() { adb -s "$serial" "$@"; }
deadline=$((SECONDS + 240))
until [[ $(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do
    if ! kill -0 "$pid" 2>/dev/null || (( SECONDS >= deadline )); then
        tail -30 "$out/emulator.log" >&2
        exit 1
    fi
    sleep 2
done
kill -0 "$pid"
[[ $(device emu avd name | tr -d '\r' | head -1) == "$avd" ]]
[[ $(device shell getprop ro.product.cpu.abi | tr -d '\r') == arm64-v8a ]]
device install -r "$apk"
device shell am start -W -n com.pylotlight.actwire/.MainActivity
device shell uiautomator dump /sdcard/actwire.xml
device pull /sdcard/actwire.xml "$out/window.xml"
device exec-out screencap -p >"$out/window.png"
grep -q 'package="com.pylotlight.actwire"' "$out/window.xml"
device shell pidof com.pylotlight.actwire
device push "$out/goals" /data/local/tmp/actwire-goals
device shell chmod 755 /data/local/tmp/actwire-goals
device shell "ACTWIRE_GOALS='what can i tap here
keep reading
take me back
quiet the music
do not pause the music' /data/local/tmp/actwire-goals" | tr -d '\r' >"$out/goals.tsv"
cat "$out/goals.tsv"
[[ $(cut -f1 "$out/goals.tsv") == $'controls\ndown\nback\npause\nabstain' ]]
echo "Android smoke passed. Screenshot, UI hierarchy and goal timings in $out"
