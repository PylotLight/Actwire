#!/bin/sh
# Build the pinned, offline BloodASR engine and verify the exact English model.
# Usage: tools/build-asr.sh macos|android|linux OUTPUT_DIR
set -eu
[ "$#" = 2 ] || { echo 'Usage: tools/build-asr.sh macos|android|linux OUTPUT_DIR' >&2; exit 2; }
platform=$1
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BLOOD=${BLOOD:-blood}
mkdir -p "$2"
out=$(cd "$2" && pwd)
source_commit=0ff88a0c09c547f6d0f14ae1c81e01301e784fdc
model_sha=c713954c2c20783b69137478aa4330fe66e5e21dac39aef8862dd6dc0f045ba5
model_size=30389548
case "$("$BLOOD" --version)" in 'blood 0.0.28 '*) ;; *) echo 'Actwire ASR requires Blood 0.0.28' >&2; exit 2;; esac
case "$platform" in
  macos) [ "$(uname -s)-$(uname -m)" = Darwin-arm64 ] || { echo 'Build macOS ASR on Apple Silicon' >&2; exit 2; }; target=; lib=libactwire_asr.dylib; arm=true; cpu=native;;
  android) target=aarch64-linux-android; lib=libactwire_asr.so; arm=false; cpu=-march=armv8-a;;
  linux) [ "$(uname -s)-$(uname -m)" = Linux-x86_64 ] || { echo 'Linux ASR smoke test needs x86_64 Linux' >&2; exit 2; }; target=x86_64-unknown-linux-gnu; lib=libactwire_asr.so; arm=false; cpu=x86-64-v3;;
  *) echo "Unknown ASR platform: $platform" >&2; exit 2;;
esac
check_model() {
  [ -f "$1" ] && [ "$(wc -c < "$1" | tr -d ' ')" = "$model_size" ] || return 1
  if command -v shasum >/dev/null 2>&1; then hash=$(shasum -a 256 "$1" | awk '{print $1}'); else hash=$(sha256sum "$1" | awk '{print $1}'); fi
  [ "$hash" = "$model_sha" ]
}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT HUP INT TERM
# No mutable branch, no upstream build scripts executed. Fetch and verify the source ref.
git -C "$work" init -q
git -C "$work" remote add origin https://github.com/SaddexRnx/BloodASR.git
git -C "$work" fetch -q --depth 1 origin "$source_commit"
git -C "$work" checkout -q --detach FETCH_HEAD
[ "$(git -C "$work" rev-parse HEAD)" = "$source_commit" ]
# Local patch: baseline SIMD on Android, dot product on Apple Silicon; never enable x86 VNNI.
# FUSED uses portable Blood SIMD FMA/FP16 lowering. Keep all inference in Blood.
cat > "$work/asr/build_kind.blood" <<KINDS
namespace asr
pub const VNNI: bool = false
pub const FUSED: bool = true
pub const ARM: bool = $arm
KINDS
cat >> "$work/web/engine.blood" <<'PATCH'

// Actwire extension: release a closed recognition session and its model descriptor.
@export("asr_close") pub fn close(desk: u64) {
    provide { std.sys.Host } {
        let .Some(d) = std.hot.try_box_take<Desk>(desk) else { return }
        d.voice.close()
    }
}
PATCH
# Stateful Silero probability stream for the live endpoint; no extra model.
cat "$HERE/asr-patches/stream-vad.blood" >> "$work/asr/speech.blood"
cat "$HERE/asr-patches/stream-vad-ffi.blood" >> "$work/web/engine.blood"
# Use the exported namespace, not the Linux standalone app (which contains Linux-only services).
if [ -n "$target" ]; then set -- --target "$target"; else set --; fi
(cd "$work" && BLOOD_CPU="$cpu" "$BLOOD" build web "$@" --emit cdylib --release -o "$out/$lib" --emit-header "$out/asr.h")
if [ "$platform" = macos ]; then install_name_tool -id @rpath/libactwire_asr.dylib "$out/$lib"; fi
if ! check_model "$out/small"; then
  curl -fL --retry 2 --connect-timeout 20 --max-time 240 https://bloodasr.sdxrnx.xyz/languages/en -o "$work/small"
  check_model "$work/small" || { echo 'BloodASR English model size or SHA-256 mismatch' >&2; exit 1; }
  cp "$work/small" "$out/small.tmp"
  mv "$out/small.tmp" "$out/small"
fi
cp "$work/LICENSE" "$work/NOTICE" "$work/THIRD-PARTY.md" "$out/"
printf '%s\n' "$source_commit" > "$out/SOURCE_COMMIT"
echo "Built $out/$lib; English model verified."
