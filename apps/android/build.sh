#!/usr/bin/env bash
set -euo pipefail
APP=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$APP/../.." && pwd)
source "$APP/toolchain.env"
BLOOD=${BLOOD:-blood}
VERSION_NAME=${ACTWIRE_VERSION_NAME:-0.0.10}
VERSION_CODE=$("$APP/version-code.sh" "$VERSION_NAME")
SIGNING=${ACTWIRE_SIGNING:-debug}
case "$SIGNING" in
    debug) ;;
    deferred)
        # Internal CI handoff only; never a user-distributable APK.
        (( VERSION_CODE >= 6 )) || { echo 'Release versions must be >=0.0.6' >&2; exit 2; }
        ;;
    *) echo 'ACTWIRE_SIGNING must be debug or deferred.' >&2; exit 2 ;;
esac
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -z "$SDK" || ! -d "$SDK" ]]; then
    echo "Set ANDROID_HOME to Android SDK (Platform $ACTWIRE_ANDROID_PLATFORM, Build Tools $ACTWIRE_ANDROID_BUILD_TOOLS, NDK $ACTWIRE_ANDROID_NDK)." >&2
    exit 1
fi
export ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$SDK/ndk/$ACTWIRE_ANDROID_NDK}}
if [[ ! -d "$ANDROID_NDK_HOME" ]]; then echo "Missing Android NDK: $ANDROID_NDK_HOME" >&2; exit 1; fi
JAR="$SDK/platforms/android-$ACTWIRE_ANDROID_PLATFORM/android.jar"
TOOLS="$SDK/build-tools/$ACTWIRE_ANDROID_BUILD_TOOLS"
for tool in "$JAR" "$TOOLS/aapt2" "$TOOLS/d8" "$TOOLS/zipalign" "$TOOLS/apksigner"; do
    [[ -e "$tool" ]] || { echo "Missing Android SDK component: $tool" >&2; exit 1; }
done
# Kotlin 2.2 bytecode/metadata needs D8/R8 >= 8.10.21.
if ! "$TOOLS/d8" --version | awk '/^D8 / { split($2, v, "."); if (v[1]>8 || (v[1]==8 && (v[2]>10 || (v[2]==10 && v[3]>=21)))) ok=1 } END { exit !ok }'; then
    echo "D8 8.10.21+ is required for Kotlin 2.2. Install Android Build Tools $ACTWIRE_ANDROID_BUILD_TOOLS." >&2
    exit 1
fi
KOTLIN_HOME=${KOTLIN_HOME:-}
if [[ -z "$KOTLIN_HOME" || ! -x "$KOTLIN_HOME/bin/kotlinc" || ! -f "$KOTLIN_HOME/lib/kotlin-stdlib.jar" ]]; then
    echo "Set KOTLIN_HOME to the unpacked Kotlin $ACTWIRE_KOTLIN_VERSION compiler distribution (kotlinc directory)." >&2
    exit 1
fi
KOTLINC="$KOTLIN_HOME/bin/kotlinc"
KOTLIN_STDLIB="$KOTLIN_HOME/lib/kotlin-stdlib.jar"
if ! "$KOTLINC" -version 2>&1 | awk -v version="$ACTWIRE_KOTLIN_VERSION" '$2 == "kotlinc-jvm" && $3 == version {ok=1} END {exit !ok}'; then
    echo "Install Kotlin compiler $ACTWIRE_KOTLIN_VERSION to match the tested host sources." >&2
    exit 1
fi
for command in "$BLOOD" javac keytool zip; do
    command -v "$command" >/dev/null || { echo "Missing command: $command" >&2; exit 1; }
done
if ! "$BLOOD" --version | awk -v version="$ACTWIRE_BLOOD_VERSION" '$1 == "blood" && $2 == version {ok=1} END {exit !ok}'; then
    echo "Install Blood $ACTWIRE_BLOOD_VERSION; native host and compiler must match." >&2
    exit 1
fi
BUILD="$APP/build"
mkdir -p "$BUILD"
# Use locked, integrity-verified package sources, matching compiler v0.0.30.
cd "$ROOT"
"$BLOOD" pkg fetch
UI=$("$BLOOD" pkg info ui | sed -n 's/^  cached: //p')
ANDROID_UI=$("$BLOOD" pkg info ui.android | sed -n 's/^  cached: //p')
[[ -f "$ANDROID_UI/AndroidApp.h" && -f "$UI/ui_host_abi.h" ]] || {
    echo 'Unable to locate locked ui and ui.android package sources' >&2; exit 1
}
# Cache files are integrity-protected/read-only; recreate the temporary staged host
# on every build so a second build never tries to overwrite a read-only header.
if [[ -d "$BUILD/native" ]]; then
    chmod -R u+rwX "$BUILD/native"
    rm -rf "$BUILD/native"
fi
mkdir -p "$BUILD/native/android" "$BUILD/native/mac"
cp "$ANDROID_UI/AndroidApp.h" "$BUILD/native/android/"
rm -rf "$BUILD/native/android/host"
cp -R "$ANDROID_UI/host" "$BUILD/native/android/"
for f in ui_host_abi.h ui_host_abi_gen.h ui_clips.h ui_icons.h ui_ime.h; do cp "$UI/$f" "$BUILD/native/"; done
cp "$UI/mac/ui_types.h" "$BUILD/native/mac/"
rm -rf "$BUILD/apk"
mkdir -p "$BUILD/apk/classes" "$BUILD/apk/lib/arm64-v8a" "$BUILD/apk/gen" "$BUILD/apk/dex" "$BUILD/apk/assets/actwire-asr"
ASR_OUT="$BUILD/asr"
BLOOD="$BLOOD" "$ROOT/tools/build-asr.sh" android "$ASR_OUT"
cp "$ASR_OUT/asr.h" "$BUILD/native/asr.h"
cp "$ASR_OUT/libactwire_asr.so" "$BUILD/apk/lib/arm64-v8a/"
DEBUG_APK="$BUILD/Actwire-dev.apk"
if [[ "$SIGNING" == debug && ${ACTWIRE_ASR_BASELINE_ONLY:-0} == 1 ]]; then
    DEBUG_APK="$BUILD/Actwire-dev-baseline.apk"
    echo 'Baseline-only development APK for same-device comparison'
else
    cp "$ASR_OUT/libactwire_asr_dotprod.so" "$BUILD/apk/lib/arm64-v8a/"
fi
cp "$ASR_OUT/small" "$BUILD/apk/assets/actwire-asr/"
for notice in LICENSE NOTICE THIRD-PARTY; do
    for source in "$ASR_OUT/$notice" "$ASR_OUT/$notice.md"; do
        if [[ -f "$source" ]]; then cp "$source" "$BUILD/apk/assets/actwire-asr/"; fi
    done
done
OCR_OUT="$BUILD/ocr"
"$ROOT/tools/fetch-ocr.sh" "$OCR_OUT"
mkdir -p "$BUILD/apk/assets/actwire-ocr/tessdata"
cp "$OCR_OUT/eng.traineddata" "$BUILD/apk/assets/actwire-ocr/tessdata/"
cp "$APP/ocr-notices/"*.txt "$BUILD/apk/assets/actwire-ocr/"
cp "$OCR_OUT/jni/arm64-v8a/"*.so "$BUILD/apk/lib/arm64-v8a/"
# Generated, local Blood Sound palette. Ogg files must be ZIP-stored so native
# AssetManager.openFd/SoundPool can load them without extraction.
"$ROOT/tools/verify-sound-assets.py" "$APP/assets/actwire-sounds"
mkdir -p "$BUILD/apk/assets/actwire-sounds"
cp "$APP/assets/actwire-sounds/"* "$BUILD/apk/assets/actwire-sounds/"
cp "$APP/assets/release-history.json" "$BUILD/apk/assets/release-history.json"
"$BLOOD" build actwire.android.main --release --emit cdylib --target android-arm64 -o "$BUILD/apk/lib/arm64-v8a/libactwire.so"
# zipalign checks APK offsets only. Each ELF segment also needs 16 KB support.
for elf in "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf; do
    if [[ -x "$elf" ]]; then break; fi
done
for so in "$BUILD/apk/lib/arm64-v8a/"*.so; do
    loads=$("$elf" -lW "$so" | awk '$1 == "LOAD" {print $2, $3, $NF}')
    while read -r offset address alignment; do
        (( alignment >= 16384 && (address - offset) % 16384 == 0 )) || {
            echo "ELF segment lacks 16 KB alignment: $so" >&2; exit 1
        }
    done <<< "$loads"
done
# Generate R, compile upstream BloodView Java, then the Actwire Kotlin host.
# D8 packages the Kotlin stdlib with the host; never load it dynamically.
"$TOOLS/aapt2" compile --dir "$APP/res" -o "$BUILD/apk/res.zip"
"$TOOLS/aapt2" link -I "$JAR" --manifest "$APP/AndroidManifest.xml" --min-sdk-version "$ACTWIRE_ANDROID_MIN_SDK" --target-sdk-version "$ACTWIRE_ANDROID_PLATFORM" \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -0 ogg -A "$BUILD/apk/assets" --java "$BUILD/apk/gen" -o "$BUILD/apk/unsigned.apk" "$BUILD/apk/res.zip"
sources=()
while IFS= read -r -d '' source; do sources+=("$source"); done < <(find "$ANDROID_UI/java" "$BUILD/apk/gen" -name '*.java' -print0)
javac -source 8 -target 8 -classpath "$JAR" -d "$BUILD/apk/classes" "${sources[@]}"
kotlin_sources=()
while IFS= read -r -d '' source; do kotlin_sources+=("$source"); done < <(find "$APP/kotlin" -name '*.kt' -print0)
"$KOTLINC" -J-Xmx1024m -no-jdk -no-stdlib -no-reflect -jvm-target 1.8 \
    -classpath "$JAR:$KOTLIN_STDLIB:$BUILD/apk/classes:$OCR_OUT/classes.jar:$OCR_OUT/annotation.jar" -d "$BUILD/apk/classes" "${kotlin_sources[@]}"
classes=()
while IFS= read -r -d '' class; do classes+=("$class"); done < <(find "$BUILD/apk/classes" -name '*.class' -print0)
"$TOOLS/d8" -JXmx1024M --release --min-api "$ACTWIRE_ANDROID_MIN_SDK" --lib "$JAR" --output "$BUILD/apk/dex" "${classes[@]}" "$KOTLIN_STDLIB" "$OCR_OUT/classes.jar" "$OCR_OUT/annotation.jar"
cp "$BUILD/apk/dex/"classes*.dex "$BUILD/apk/"
(cd "$BUILD/apk" && zip -q unsigned.apk classes*.dex && zip -q -0 unsigned.apk lib/arm64-v8a/*.so)
"$TOOLS/zipalign" -f -P 16 4 "$BUILD/apk/unsigned.apk" "$BUILD/apk/aligned.apk"
"$TOOLS/zipalign" -c -P 16 4 "$BUILD/apk/aligned.apk"
badging=$("$TOOLS/aapt2" dump badging "$BUILD/apk/aligned.apk")
if ! grep -Eq "^(minSdkVersion|sdkVersion):'$ACTWIRE_ANDROID_MIN_SDK'$" <<<"$badging" ||
   ! grep -Fxq "targetSdkVersion:'$ACTWIRE_ANDROID_PLATFORM'" <<<"$badging"; then
    echo "Unexpected Android SDK levels in packaged manifest." >&2
    exit 1
fi
if [[ "$SIGNING" == deferred ]]; then
    echo "Internal aligned unsigned APK ready for separate release-signing step: $BUILD/apk/aligned.apk"
    exit 0
fi
# Keep a stable local debug key for update installs. Never commit or upload it.
KEY="$BUILD/actwire-debug.jks"
if [[ ! -f "$KEY" ]]; then
    keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias actwire-dev \
        -dname 'CN=Actwire local development' -keyalg RSA -keysize 2048 -validity 3650 >/dev/null
fi
"$TOOLS/apksigner" sign --ks "$KEY" --ks-key-alias actwire-dev --ks-pass pass:android --key-pass pass:android --out "$DEBUG_APK" "$BUILD/apk/aligned.apk"
"$TOOLS/apksigner" verify --verbose "$DEBUG_APK"
"$TOOLS/zipalign" -c -P 16 4 "$DEBUG_APK"
printf '\nBuilt %s\n' "$DEBUG_APK"
