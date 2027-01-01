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
api=${ACTWIRE_EMULATOR_API:-$ACTWIRE_ANDROID_MIN_SDK}
[[ "$api" =~ ^[1-9][0-9]$ ]] && (( api >= ACTWIRE_ANDROID_MIN_SDK )) || {
    echo "Use an emulator API of $ACTWIRE_ANDROID_MIN_SDK or newer." >&2; exit 2
}
avd="Actwire_API_${api}_ARM64"
# Android 17 SDK package IDs include the minor level. The guest still reports 37.
image_api=$api
if [[ "$api" == 37 ]]; then image_api=37.0; fi
image="system-images;android-$image_api;google_apis;arm64-v8a"
emulator="$ANDROID_HOME/emulator/emulator"
serial=emulator-5580
out="target/android-smoke/api-$api"
apk=${2:-apps/android/build/Actwire-dev.apk}

case ${1:-} in
    setup)
        sdkmanager --sdk_root="$ANDROID_HOME" --install "platforms;android-$ACTWIRE_ANDROID_PLATFORM" platform-tools emulator "$image"
        if ! "$emulator" -list-avds | grep -Fxq "$avd"; then
            printf 'no\n' | avdmanager create avd --name "$avd" --package "$image" --device pixel_6
        fi
        "$emulator" -accel-check
        exit
        ;;
    smoke) ;;
    help|-h|--help|*)
        echo "Usage: [ACTWIRE_EMULATOR_API=37] bash tools/android-emulator.sh setup | smoke [APK]"
        echo "Default API $ACTWIRE_ANDROID_MIN_SDK. See docs/ANDROID_EMULATOR.md for reuse and interactive launch."
        case ${1:-} in help|-h|--help) exit 0 ;; *) exit 2 ;; esac
        ;;
esac

[[ -x "$emulator" ]] && "$emulator" -list-avds | grep -Fxq "$avd" || {
    echo "Run ACTWIRE_EMULATOR_API=$api bash tools/android-emulator.sh setup first." >&2; exit 1
}
[[ -f "$apk" ]] || { echo "Build apps/android/build.sh or supply an ARM64 APK." >&2; exit 1; }
mkdir -p "$out"
"${BLOOD:-blood}" build experiments/goals --release --target android-arm64 -o "$out/goals"
if [[ -n ${ACTWIRE_SMOKE_ATOMS:-} ]]; then
    # Only allow the public, pinned fixture. Never forward arbitrary audio.
    hash=$(shasum -a 256 "$ACTWIRE_SMOKE_ATOMS")
    [[ ${hash%% *} == 36718ccfb636286c28b33bdd416b9df15e469c5dbfe591dc9e6d07ca749b7816 ]] || {
        echo "Expected pinned BloodASR bench/atoms.wav" >&2; exit 1
    }
    source apps/android/toolchain.sh
    android_toolchain check
    jar="$ANDROID_HOME/platforms/android-$ACTWIRE_ANDROID_PLATFORM/android.jar"
    classes="$PWD/apps/android/build/apk/classes"
    "$KOTLIN_HOME/bin/kotlinc" -Xfriend-paths="$classes" -classpath "$classes:$jar" \
        apps/android/tests/emulator/SpeechProbe.kt -d "$out/probe.jar"
    "$ANDROID_HOME/build-tools/$ACTWIRE_ANDROID_BUILD_TOOLS/d8" --min-api "$ACTWIRE_ANDROID_MIN_SDK" \
        --lib "$jar" --output "$out/probe.zip" "$out/probe.jar"
fi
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
[[ $(device shell getprop ro.build.version.sdk | tr -d '\r') == "$api" ]]
device install -r "$apk"
device shell am start -W -n com.pylotlight.actwire/.MainActivity
# am start -W can return before the first accessibility root exists. Some
# uiautomator versions even return success for a null root.
for attempt in {1..6}; do
    xml="/sdcard/actwire-$attempt.xml"
    if device shell uiautomator dump "$xml" &&
       device exec-out cat "$xml" >"$out/window.xml" &&
       grep -q 'package="com.pylotlight.actwire"' "$out/window.xml"; then
        break
    fi
    if [[ $attempt == 6 ]]; then
        echo "No Actwire foreground UI after launch." >&2
        device logcat -d -b crash -t 40 >&2
        exit 1
    fi
    sleep 1
done
device exec-out screencap -p >"$out/window.png"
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
if [[ -n ${ACTWIRE_SMOKE_ATOMS:-} ]]; then
    # This read-only AVD session is discarded on exit, including prepared weights.
    dir=/data/local/tmp/actwire-probe
    device shell mkdir "$dir"
    device push "$apk" "$dir/app.apk"
    device push "$out/probe.zip" "$dir/probe.zip"
    device push "$ACTWIRE_SMOKE_ATOMS" "$dir/atoms.wav"
    unzip -p "$apk" assets/actwire-asr/small | device shell -T "cat >$dir/small"
    for lib in libactwire.so libactwire_asr.so libactwire_asr_dotprod.so; do
        if unzip -Z1 "$apk" | grep -Fx "lib/arm64-v8a/$lib" >/dev/null; then
            unzip -p "$apk" "lib/arm64-v8a/$lib" | device shell -T "cat >$dir/$lib"
        fi
    done
    device shell "cd $dir && chmod 444 app.apk probe.zip &&
        export CLASSPATH=$dir/probe.zip:$dir/app.apk LD_LIBRARY_PATH=$dir &&
        app_process -Djava.library.path=$dir /system/bin com.pylotlight.actwire.SpeechProbeKt $dir" \
        | tr -d '\r' | tee "$out/speech.log"
    grep -q 'Blood JNI speech passed twice' "$out/speech.log"
fi
echo "Android smoke passed. Screenshot, UI hierarchy and goal timings in $out"
