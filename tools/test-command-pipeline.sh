#!/bin/sh
# Linux native end-to-end speech -> Blood decision; no OS accessibility dispatch.
# Requires pre-built shared ASR output (tools/build-asr.sh linux build/asr),
# Blood 0.0.29, Clang, Python 3, and an FFmpeg build with the flite audio filter.
set -eu
[ "$#" = 1 ] || { echo 'Usage: tools/test-command-pipeline.sh ASR_OUTPUT_DIR' >&2; exit 2; }
ROOT=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
ASR=$(cd "$1" && pwd)
BLOOD=${BLOOD:-blood}
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
cp "$ROOT/pkg/core/decision.blood" "$WORK/decision.blood"
cat > "$WORK/package.blood" <<'PACKAGE'
Package { name: "actwire.core", caps: [], ffi: Ffi { symbols: ["actwire_decide"] } }
PACKAGE
cat > "$WORK/export.blood" <<'BLOOD'
namespace actwire.core
@export("actwire_decide") pub fn command_export(transcript: [u8], candidates: [u8], mut out: [u8]) -> u32 { decide_packet(transcript, candidates, mut out) }
BLOOD
(cd "$WORK" && "$BLOOD" build actwire.core --emit cdylib --release -o "$WORK/libactwire_command.so" --emit-header "$WORK/command.h")
# Synthetic fixture, not someone's microphone or private voice.
ffmpeg -hide_banner -loglevel error -f lavfi -i "flite=text='Click next.':voice=slt" -af apad=pad_dur=2 -ar 16000 -ac 1 -c:a pcm_s16le -y "$WORK/command.wav"
BLOOD_THREADS=2 python3 "$ROOT/tools/test-command-pipeline.py" "$ASR" "$WORK/libactwire_command.so" "$WORK/command.wav"
