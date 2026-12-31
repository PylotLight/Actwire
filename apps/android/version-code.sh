#!/usr/bin/env bash
# A strict numeric SemVer maps to an Android versionCode without collisions.
set -euo pipefail
version=${1:-}
if [[ ! "$version" =~ ^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]]; then
    echo 'Version must be MAJOR.MINOR.PATCH (minor/patch 0–999, no leading zeroes).' >&2
    exit 2
fi
major=${BASH_REMATCH[1]}; minor=${BASH_REMATCH[2]}; patch=${BASH_REMATCH[3]}
code=$((10#$major * 1000000 + 10#$minor * 1000 + 10#$patch))
if (( code < 1 || code > 2100000000 )); then
    echo 'Version code must be between 1 and 2100000000.' >&2
    exit 2
fi
printf '%d\n' "$code"
