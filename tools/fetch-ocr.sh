#!/usr/bin/env bash
set -euo pipefail
# Pinned released Android AAR and official English model; no runtime downloads.
OUT=${1:?provide OCR staging directory}
CACHE=${ACTWIRE_OCR_CACHE_DIR:-$OUT}
mkdir -p "$OUT" "$CACHE"
hash() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | awk '{print $1}'; else shasum -a 256 "$1" | awk '{print $1}'; fi
}
fetch() {
  local url="$1" name="$2" digest="$3" dst="$OUT/$2" cached="$CACHE/$2"
  if [[ ! -f "$cached" ]] || [[ "$(hash "$cached")" != "$digest" ]]; then
    curl -fsSL --retry 3 --connect-timeout 20 --max-time 180 "$url" -o "$cached.partial"
    [[ "$(hash "$cached.partial")" == "$digest" ]] || { echo "OCR checksum mismatch" >&2; exit 1; }
    mv "$cached.partial" "$cached"
  fi
  if [[ "$cached" != "$dst" ]]; then
    if [[ ! -f "$dst" ]] || [[ "$(hash "$dst")" != "$digest" ]]; then cp "$cached" "$dst"; fi
  fi
}
fetch https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar tesseract.aar bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a
fetch https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/88169441a5a6de8aa40939d709b3db1ab4270774/eng.traineddata eng.traineddata 7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2
unzip -oq "$OUT/tesseract.aar" classes.jar 'jni/arm64-v8a/*' -d "$OUT"
# Tesseract4Android uses annotation 1.3.0 (runtime annotation only).
fetch https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar annotation.jar 97dc45afefe3a1e421da42b8b6e9f90491477c45fc6178203e3a5e8a05ee8553
