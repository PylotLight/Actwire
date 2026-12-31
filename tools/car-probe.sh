#!/bin/sh
# Read-only, local diagnostics for PARKED Android Auto compatibility tests.
# Never changes a role, setting, permission, installer, audio route or car state.
# Usage: tools/car-probe.sh LABEL [--actwire-log]
# Optional: ANDROID_SERIAL selects one already-authorized device; CAR_PROBE_DIR
# sets output directory. No screenshots, recordings, raw key events or uploads.
set -eu
if [ "$#" -lt 1 ] || [ "$#" -gt 2 ]; then
    echo 'Usage (parked only): tools/car-probe.sh LABEL [--actwire-log]' >&2; exit 2
fi
label=$1
case "$label" in ''|*[!a-zA-Z0-9_-]*) echo 'Use a simple label (letters, numbers, underscore, dash)' >&2; exit 2;; esac
with_log=false
if [ "$#" -eq 2 ]; then
    [ "$2" = --actwire-log ] || { echo 'Unknown option' >&2; exit 2; }
    with_log=true
fi
ADB=${ADB:-adb}
command -v "$ADB" >/dev/null || { echo 'Install Android platform-tools / adb first.' >&2; exit 2; }
# Do not auto-enable debugging or authorize a device. ADB rejects ambiguous devices.
[ "$("$ADB" get-state 2>/dev/null)" = device ] || { echo 'Connect one already-authorized phone (or set ANDROID_SERIAL).' >&2; exit 2; }
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
umask 077
out=${CAR_PROBE_DIR:-$root/build/car-probe}
mkdir -p "$out"
file=$(mktemp "$out/$(date -u +%Y%m%dT%H%M%SZ)-${label}.XXXXXX")
# Restrict data to explicit metrics; keep even these files local and review first.
ask() { "$ADB" shell "$@" 2>/dev/null | tr -d '\r' || :; }
prop() { printf '%s: ' "$1"; ask getprop "$1"; }
version() {
    printf '\n[%s]\n' "$1"
    result=$(ask dumpsys package "$1" | sed -nE '/^[[:space:]]+(versionName|versionCode)=/p' | head -4)
    if [ -n "$result" ]; then printf '%s\n' "$result"; else printf 'not available\n'; fi
}
# Assistant config is intentionally a package/component name, not the user's assistant history.
{
    printf 'Actwire parked compatibility probe\nWhen UTC: %s\nLabel: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$label"
    prop ro.product.manufacturer
    prop ro.product.model
    prop ro.build.version.release
    prop ro.build.version.sdk
    prop ro.product.cpu.abi
    for pkg in com.pylotlight.actwire com.google.android.projection.gearhead com.google.android.gms com.google.android.googlequicksearchbox; do version "$pkg"; done
    printf '\n[assistant selection — component names only]\n'
    printf 'assistant: '; ask settings get secure assistant
    printf 'voice_interaction_service: '; ask settings get secure voice_interaction_service
    printf '\n[Actwire services only]\n'
    ask dumpsys activity services com.pylotlight.actwire | sed -nE '/ServiceRecord.*com\.pylotlight\.actwire|^[[:space:]]+(isForeground|startRequested|foregroundServiceType)=/p' | head -40
    printf '\n[Audio diagnostics lines mentioning Actwire only]\n'
    ask dumpsys audio | grep -F 'com.pylotlight.actwire' | head -30 | sed -E 's/([[:xdigit:]]{2}:){5}[[:xdigit:]]{2}/[DEVICE]/g; s/[[:alnum:]._%+-]+@[[:alnum:].-]+\.[[:alpha:]]+/[EMAIL]/g' || :
    if [ "$with_log" = true ]; then
        printf '\n[Actwire main process recent logs — opt-in; review before sharing]\n'
        pid=$(ask pidof com.pylotlight.actwire | awk '{print $1}')
        case "$pid" in ''|*[!0-9]*) printf 'Actwire main process not running\n';;
            *) "$ADB" logcat --pid="$pid" -d -t 100 2>/dev/null | sed -E 's/([[:xdigit:]]{2}:){5}[[:xdigit:]]{2}/[DEVICE]/g; s/[[:alnum:]._%+-]+@[[:alnum:].-]+\.[[:alpha:]]+/[EMAIL]/g' || :;;
        esac
    fi
    printf '\n[Record manually, parked — never test while driving]\nCar/head-unit model & software: \nUSB/wireless/phone only: \nShort/long voice button or car mic UI: \nWhich app visibly received the trigger: \nMic/speaker routing and media resume: \nWhat happened after cancel/disconnect: \n'
} > "$file"
printf 'Saved locally: %s\nReview and redact it before sharing. No data has been uploaded.\n' "$file"
