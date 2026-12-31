#!/bin/sh
# Build the native Blood application and package it as a local agent .app.
set -eu
if [ "$(uname -s)" != Darwin ] || [ "$(uname -m)" != arm64 ]; then
    echo "Actwire's macOS build requires an Apple Silicon Mac." >&2
    exit 2
fi
if ! xcode-select -p >/dev/null 2>&1; then
    echo "Install Xcode Command Line Tools first: xcode-select --install" >&2
    exit 2
fi
BLOOD=${BLOOD:-blood}
# Ad-hoc by default, or reuse a development identity already in the user’s Keychain.
# Never create/import keys or modify trust/TCC settings in the build.
SIGN_IDENTITY=${ACTWIRE_SIGN_IDENTITY:--}
HERE=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH='' cd -- "$HERE/../.." && pwd)
APP="$ROOT/dist/macos/Actwire.app"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Frameworks" "$APP/Contents/Resources"
cd "$ROOT"
"$BLOOD" pkg fetch
ASR="$ROOT/dist/macos/asr"
BLOOD="$BLOOD" sh "$ROOT/tools/build-asr.sh" macos "$ASR"
cp "$ASR/libactwire_asr.dylib" "$APP/Contents/Frameworks/"
cp "$ASR/small" "$APP/Contents/Resources/"
mkdir -p "$APP/Contents/Resources/BloodASR"
cp "$ASR/LICENSE" "$ASR/NOTICE" "$ASR/THIRD-PARTY.md" "$APP/Contents/Resources/BloodASR/"
"$BLOOD" build actwire.macos.main --release -o "$APP/Contents/MacOS/Actwire"
cp "$HERE/Info.plist" "$APP/Contents/Info.plist"
# Show the exact source revision in the native menu for local rebuild diagnostics.
REV=$(git -C "$ROOT" rev-parse --short=8 HEAD 2>/dev/null || printf source)
/usr/libexec/PlistBuddy -c "Add :ActwireBuildCommit string $REV" "$APP/Contents/Info.plist"
plutil -lint "$APP/Contents/Info.plist"
# Independent real native accessibility test target; never opens a network or microphone.
FIXTURE="$APP/Contents/Helpers/Actwire Command Test.app"
mkdir -p "$FIXTURE/Contents/MacOS"
xcrun clang -fobjc-arc -framework AppKit "$HERE/fixture/main.m" -o "$FIXTURE/Contents/MacOS/ActwireCommandTest"
cp "$HERE/fixture/Info.plist" "$FIXTURE/Contents/Info.plist"
plutil -lint "$FIXTURE/Contents/Info.plist"
codesign --force --sign "$SIGN_IDENTITY" "$FIXTURE"
codesign --force --sign "$SIGN_IDENTITY" "$APP/Contents/Frameworks/libactwire_asr.dylib"
codesign --force --sign "$SIGN_IDENTITY" "$APP"
codesign --verify --deep --strict "$APP"
if [ "$SIGN_IDENTITY" = - ]; then
    echo "Local ad-hoc signature; macOS may ask for permissions again after rebuilds."
fi
printf '%s\n' "Built $APP" "Start with: open \"$APP\""
