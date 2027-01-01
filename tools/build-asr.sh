#!/bin/sh
# Build the pinned, offline BloodASR engine and verify the exact English model.
# macos-pair is for Apple Silicon fixture parity tests only.
set -eu
[ "$#" = 2 ] || { echo 'Usage: tools/build-asr.sh macos|macos-pair|android|linux OUTPUT_DIR' >&2; exit 2; }
platform=$1
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BLOOD=${BLOOD:-blood}
mkdir -p "$2"
out=$(cd "$2" && pwd)
source_commit=0ff88a0c09c547f6d0f14ae1c81e01301e784fdc
model_sha=c713954c2c20783b69137478aa4330fe66e5e21dac39aef8862dd6dc0f045ba5
model_size=30389548
case "$("$BLOOD" --version)" in 'blood 0.0.29 '*) ;; *) echo 'Actwire ASR requires Blood 0.0.29' >&2; exit 2;; esac
fast=
fast_cpu=-march=armv8-a+dotprod
case "$platform" in
  macos) [ "$(uname -s)-$(uname -m)" = Darwin-arm64 ] || { echo 'Build macOS ASR on Apple Silicon' >&2; exit 2; }; target=; lib=libactwire_asr.dylib; arm=true; cpu=native;;
  macos-pair) [ "$(uname -s)-$(uname -m)" = Darwin-arm64 ] || exit 2
    target=; lib=libactwire_asr.dylib; fast=libactwire_asr_dotprod.dylib; arm=false; cpu=-march=armv8-a;;
  android) target=aarch64-linux-android; lib=libactwire_asr.so; fast=libactwire_asr_dotprod.so; arm=false; cpu=-march=armv8-a;;
  linux) [ "$(uname -s)-$(uname -m)" = Linux-x86_64 ] || { echo 'Linux ASR smoke test needs x86_64 Linux' >&2; exit 2; }; target=x86_64-unknown-linux-gnu; lib=libactwire_asr.so; arm=false; cpu=x86-64-v3;;
  *) echo "Unknown ASR platform: $platform" >&2; exit 2;;
esac
check_model() {
  [ -f "$1" ] && [ "$(wc -c < "$1" | tr -d ' ')" = "$model_size" ] || return 1
  if command -v shasum >/dev/null 2>&1; then hash=$(shasum -a 256 "$1" | awk '{print $1}'); else hash=$(sha256sum "$1" | awk '{print $1}'); fi
  [ "$hash" = "$model_sha" ]
}
sha256_text() {
  if command -v shasum >/dev/null 2>&1; then shasum -a 256 | awk '{print $1}'; else sha256sum | awk '{print $1}'; fi
}
cache_dir=${ACTWIRE_ASR_CACHE_DIR:-$out}
mkdir -p "$cache_dir"
build_key=$( {
  "$BLOOD" --version
  printf '%s\n' "$platform" "$target" "$lib" "$arm" "$cpu" "$fast" "$fast_cpu" "$source_commit" "$model_sha" "$model_size"
  if [ "$platform" = android ]; then cat "${ANDROID_NDK_HOME:?}/source.properties"; fi
  cat "$0" "$HERE/../pkg/core/speech.blood" "$HERE/asr-patches/stream-vad.blood" "$HERE/asr-patches/stream-vad-ffi.blood"
} | sha256_text )
cache_ok() {
  d=$1
  [ -f "$d/.build-key" ] && [ "$(cat "$d/.build-key")" = "$build_key" ] || return 1
  for f in "$lib" $fast asr.h LICENSE NOTICE THIRD-PARTY.md SOURCE_COMMIT; do
    [ -f "$d/$f" ] || return 1
  done
  check_model "$d/small"
}
copy_outputs() {
  for f in "$lib" $fast asr.h small LICENSE NOTICE THIRD-PARTY.md SOURCE_COMMIT .build-key; do
    cp "$1/$f" "$2/"
  done
}
verify_android() {
  if [ "$platform" = android ]; then bash "$HERE/verify-android-asr.sh" "$out"; fi
}
if cache_ok "$cache_dir"; then
  if [ "$cache_dir" != "$out" ]; then
    copy_outputs "$cache_dir" "$out"
  fi
  verify_android
  echo "Reused cached $lib $fast; English model verified."
  exit 0
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT HUP INT TERM
# No mutable branch, no upstream build scripts executed. Fetch and verify the source ref.
git -C "$work" init -q
git -C "$work" remote add origin https://github.com/SaddexRnx/BloodASR.git
git -C "$work" fetch -q --depth 1 origin "$source_commit"
git -C "$work" checkout -q --detach FETCH_HEAD
[ "$(git -C "$work" rev-parse HEAD)" = "$source_commit" ]
# Blood 0.0.29 service wiring: std.os.from_raw (used by ModelFile IO) requires
# std.os.Libc. Declare it on every definition between the exported roots and
# ModelFile IO, and provide it at the roots. The pinned source is patched
# mechanically; every listed definition must be found exactly once.
command -v python3 >/dev/null || { echo 'python3 is required to apply the Blood 0.0.29 ASR wiring patch' >&2; exit 2; }
if command -v uv >/dev/null; then set -- uv run --no-project --offline python3; else set -- python3; fi
"$@" - "$work" <<'PY'
import pathlib, re, sys
work = pathlib.Path(sys.argv[1])
needs = {
 'asr/encoder.blood': ['Encoder.open', 'Encoder.run', 'Encoder.start'],
 'asr/front.blood': ['Front.open'],
 'asr/layer.blood': ['Pair.open', 'Conv.open', 'feed', 'Layer.listen', 'Layer.hear', 'Layer.hear_gated', 'Layer.convolve', 'Layer.run'],
 'asr/model_file.blood': ['ModelFile.open', 'close_file', 'ModelFile.close', 'read_file', 'ModelFile.open_as', 'ModelFile.read', 'ModelFile.text', 'ModelFile.floats', 'ModelFile.codes', 'ModelFile.dense', 'ModelFile.matrix', 'ModelFile.grid'],
 'asr/ready.blood': ['ModelFile.lay', 'make_ready', 'lay_one'],
 'asr/speech.blood': ['Listener.open', 'Watch.open'],
 'asr/tongue.blood': ['Reel.next', 'Reel.thought', 'which_language', 'Reel.first_look', 'Reel.verdict'],
 'asr/voice.blood': ['Voice.open', 'Voice.close', 'Voice.tokens', 'Voice.listen', 'Voice.heard', 'Voice.hear_again', 'Voice.new_live', 'Voice.speech_in', 'Voice.write_down', 'Voice.live', 'Voice.finish', 'Voice.only_speech', 'Voice.fit'],
 'asr/writer.blood': ['Writer.open'],
 'web/engine.blood': ['lay_out', 'fitting', 'guess', 'answer'],
}
for rel, fns in needs.items():
    path = work / rel
    lines = path.read_text().splitlines()
    for fn in fns:
        hits = [i for i, line in enumerate(lines) if re.search(r'\bfn\s+' + re.escape(fn) + r'\s*\(', line)]
        assert len(hits) == 1, f'{rel}: {fn} found {len(hits)} times'
        done = False
        for j in range(hits[0], min(hits[0] + 3, len(lines))):
            m = re.search(r'needs\s*\{([^}]*)\}', lines[j])
            if m:
                assert 'std.os.Libc' not in m.group(1), f'{rel}: {fn} already declares Libc'
                lines[j] = lines[j].replace(m.group(0), 'needs {' + m.group(1).rstrip() + ', std.os.Libc }', 1)
                done = True
                break
        assert done, f'{rel}: {fn} has no needs clause to extend'
    path.write_text('\n'.join(lines) + '\n')
engine = work / 'web/engine.blood'
text = engine.read_text()
n1 = text.count('provide { std.sys.Host, std.tasks.PoolTasks }')
n2 = text.count('provide { std.sys.Host }')
assert (n1, n2) == (4, 2), f'engine roots: {n1} pooled + {n2} plain provides, expected 4+2'
text = text.replace('provide { std.sys.Host, std.tasks.PoolTasks }', 'provide { std.sys.Host, std.tasks.PoolTasks, std.os.Libc }')
text = text.replace('provide { std.sys.Host }', 'provide { std.sys.Host, std.os.Libc }')
engine.write_text(text)
PY
cat >> "$work/web/engine.blood" <<'PATCH'

// Actwire extension: release a closed recognition session and its model descriptor.
@export("asr_close") pub fn close(desk: u64) {
    provide { std.sys.Host, std.os.Libc } {
        let .Some(d) = std.hot.try_box_take<Desk>(desk) else { return }
        d.voice.close()
    }
}
PATCH
# Stateful Silero probability stream for the live endpoint; no extra model.
# Compile the tested reducer inside the isolated decoder runtime.
sed '1s/^namespace actwire.core$/namespace asr/' "$HERE/../pkg/core/speech.blood" > "$work/asr/actwire_speech.blood"
cat "$HERE/asr-patches/stream-vad.blood" >> "$work/asr/speech.blood"
cat "$HERE/asr-patches/stream-vad-ffi.blood" >> "$work/web/engine.blood"
# Use the exported namespace, not the Linux standalone app (which contains Linux-only services).
build_variant() (
  cd "$work"
  name=$1
  export BLOOD_CPU="$2"
  cat > asr/build_kind.blood <<KINDS
namespace asr
pub const VNNI: bool = false
pub const FUSED: bool = true
pub const ARM: bool = $3
KINDS
  if [ -n "$target" ]; then set -- --target "$target"; else set --; fi
  "$BLOOD" build web "$@" --emit cdylib --release -o "$out/$name" --emit-header "$work/asr.h"
  if [ -z "$target" ]; then install_name_tool -id "@rpath/$name" "$out/$name"; fi
)
build_variant "$lib" "$cpu" "$arm"
cp "$work/asr.h" "$out/asr.h"
if [ -n "$fast" ]; then
  build_variant "$fast" "$fast_cpu" true
  cmp "$work/asr.h" "$out/asr.h"
fi
verify_android
if ! check_model "$out/small"; then
  if check_model "$cache_dir/small"; then
    cp "$cache_dir/small" "$out/small.tmp"
    mv "$out/small.tmp" "$out/small"
  else
    curl -fL --retry 2 --connect-timeout 20 --max-time 240 https://bloodasr.sdxrnx.xyz/languages/en -o "$work/small"
    check_model "$work/small" || { echo 'BloodASR English model size or SHA-256 mismatch' >&2; exit 1; }
    cp "$work/small" "$out/small.tmp"
    mv "$out/small.tmp" "$out/small"
  fi
fi
cp "$work/LICENSE" "$work/NOTICE" "$work/THIRD-PARTY.md" "$out/"
printf '%s\n' "$source_commit" > "$out/SOURCE_COMMIT"
printf '%s\n' "$build_key" > "$out/.build-key"
if [ "$cache_dir" != "$out" ]; then
  copy_outputs "$out" "$cache_dir"
fi
echo "Built $lib $fast; English model verified."
