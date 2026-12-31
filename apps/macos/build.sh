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
HERE=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH='' cd -- "$HERE/../.." && pwd)
APP="$ROOT/dist/macos/Actwire.app"
mkdir -p "$APP/Contents/MacOS"
cd "$ROOT"
"$BLOOD" pkg fetch
"$BLOOD" build actwire.macos.main --release -o "$APP/Contents/MacOS/Actwire"
cp "$HERE/Info.plist" "$APP/Contents/Info.plist"
plutil -lint "$APP/Contents/Info.plist"
codesign --force --sign - "$APP"
codesign --verify --strict "$APP"
printf '%s\n' "Built $APP" "Start with: open \"$APP\""
