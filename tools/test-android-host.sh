#!/usr/bin/env bash
# Run after apps/android/build.sh. Exercise the actual Blood ranker and JNI
# array bridge in the JVM without loading Android's Vulkan/activity host.
set -euo pipefail
cd "$(dirname "$0")/.."
source apps/android/toolchain.sh
android_toolchain check
app=$PWD/apps/android
out=$app/build/host-tests
classes=$app/build/apk/classes
jar=$ANDROID_HOME/platforms/android-$ACTWIRE_ANDROID_PLATFORM/android.jar
[[ -d "$classes" ]] || { echo "Build the Android app first." >&2; exit 1; }
case $(uname -s) in
    Darwin) ext=dylib; jni=darwin ;;
    Linux)
        ext=so; jni=linux
        JAVA_HOME=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
        ;;
    *) echo 'Expected macOS or Linux.' >&2; exit 1 ;;
esac
mkdir -p "$out"
# The platform android.jar is a compile-time stub. The manifest parser test
# requires a real org.json implementation, only on the host JVM, never in APK.
json="$out/json-20250517.jar"
json_sha=3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796
json_checksum() {
    if command -v sha256sum >/dev/null; then sha256sum "$1" | awk '{print $1}'
    else shasum -a 256 "$1" | awk '{print $1}'; fi
}
if [[ ! -f "$json" || "$(json_checksum "$json")" != "$json_sha" ]]; then
    curl -fLSs --retry 2 https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar -o "$json.tmp"
    [[ "$(json_checksum "$json.tmp")" == "$json_sha" ]] || { rm -f "$json.tmp"; echo "Host JSON test dependency checksum mismatch." >&2; exit 1; }
    mv "$json.tmp" "$json"
fi
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
cp pkg/core/spoken.blood pkg/core/decision.blood pkg/core/policy.blood pkg/core/session.blood pkg/core/cue.blood pkg/core/hud.blood pkg/core/ocr_telegram.blood pkg/core/bridge.blood pkg/core/context.blood "$app"/tests/host/*.blood "$stage/"
(cd "$stage" && "$BLOOD" build . --emit cdylib --release -o "$out/libspoken.$ext" --emit-header "$out/spoken.h")
cc -Wall -Wextra -Werror -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/$jni" \
    -I"$app/host" -include "$out/spoken.h" "$app/tests/host/spoken.c" \
    -L"$out" -lspoken -Wl,-rpath,"$out" -o "$out/libactwire.$ext"
cc -std=c11 -Wall -Wextra -Werror "$app/tests/AsrVariantTest.c" -o "$out/variant"
"$out/variant"
"$KOTLIN_HOME/bin/kotlinc" -Xfriend-paths="$classes" -classpath "$classes:$jar" "$app"/tests/*.kt -d "$out/tests.jar"
for file in "$app"/tests/*.kt; do
    name=$(basename "$file" .kt)
    java -Djava.library.path="$out" -classpath "$classes:$out/tests.jar:$KOTLIN_HOME/lib/kotlin-stdlib.jar:$json:$jar" \
        "com.pylotlight.actwire.${name}Kt"
done
