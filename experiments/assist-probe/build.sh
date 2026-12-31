#!/bin/bash
# Standalone local test APK. No Actwire signing key or native libraries required.
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-34/android.jar"
if [[ -z "${JAVA_HOME:-}" && -x /opt/homebrew/opt/openjdk/bin/javac ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk
fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
umask 077
mkdir -p build
work=$(mktemp -d "$PWD/build/run.XXXXXX")
mkdir "$work/classes"
"$tools/aapt2" compile --dir res -o "$work/res.zip"
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml -o "$work/raw.apk" "$work/res.zip"
javac -source 8 -target 8 -bootclasspath "$android:$tools/core-lambda-stubs.jar" -d "$work/classes" Probe.java
"$tools/d8" --min-api 31 --lib "$android" --output "$work" "$work"/classes/com/pylotlight/actwire/probe/*.class
(cd "$work" && zip -q raw.apk classes.dex)
"$tools/zipalign" -f 4 "$work/raw.apk" "$work/aligned.apk"
key=build/probe-debug.jks
if [[ ! -f "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias probe \
        -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Actwire Assist Probe Debug"
fi
apk=build/Actwire-Assist-Probe.apk
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --out "$apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$apk"
echo "$PWD/$apk"
