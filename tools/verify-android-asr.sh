#!/usr/bin/env bash
# Check actual release binaries, including warm cache hits.
set -euo pipefail
dir=${1:?ASR output directory required}
for bin in "${ANDROID_NDK_HOME:?}"/toolchains/llvm/prebuilt/*/bin; do
    if [[ -x "$bin/llvm-objdump" ]]; then break; fi
done
fail() { echo "$name: $*" >&2; exit 1; }
expected=$(sed -nE 's/^extern .* ([*]?)([a-z_]+)\(.*/T \2/p' "$dir/asr.h" | LC_ALL=C sort)
for name in libactwire_asr.so libactwire_asr_dotprod.so; do
    lib="$dir/$name"
    "$bin/llvm-readelf" -d "$lib" | grep -F "(SONAME)" | grep -F "[$name]" >/dev/null || fail 'incorrect SONAME'
    "$bin/llvm-readelf" -h "$lib" | grep -E 'Machine: +AArch64' >/dev/null || fail 'expected ARM64'
    symbols=$("$bin/llvm-nm" -D --defined-only "$lib" | awk '{print $2, $3}' | LC_ALL=C sort)
    [[ "$symbols" == "$expected" && -n "$symbols" ]] || fail 'exports differ from generated ABI'
    counts=$("$bin/llvm-objdump" -d --mattr=+dotprod "$lib" | awk '
        /[[:space:]]sdot[[:space:]]/ { s++ }
        /[[:space:]]udot[[:space:]]/ { u++ }
        END {print s+0, u+0}')
    if [[ "$name" == libactwire_asr.so ]]; then
        [[ "$counts" == "0 0" ]] || fail 'baseline contains dot product instructions'
    else
        [[ ${counts%% *} -gt 0 ]] || fail 'missing SDOT instructions'
    fi
    echo "$name SDOT/UDOT counts: $counts"
done
