#!/bin/sh
# Exercise the parked probe with a controlled stub, without a phone or car.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT HUP INT TERM
cat > "$work/adb" <<'ADB'
#!/bin/sh
printf '%s\n' "$*" >> "$PROBE_CALLS"
case "$1 $2 $3" in
'get-state  ') echo device;;
'shell getprop ro.product.model') echo 'Fixture Phone';;
'shell getprop ro.build.version.sdk') echo 35;;
'shell getprop '*) echo fixture;;
'shell dumpsys package') printf '    versionCode=5 minSdk=28\n    versionName=0.0.5\n    unrelated private line\n';;
'shell settings get') echo 'com.example.assistant/.Service';;
'shell dumpsys activity') printf 'ServiceRecord com.pylotlight.actwire/.CaptureService\n  isForeground=true\n';;
'shell dumpsys audio') printf 'unrelated private line\nfocus: com.pylotlight.actwire 12:34:56:78:9a:bc\n';;
'shell pidof com.pylotlight.actwire') echo 1234;;
'logcat --pid=1234 -d') printf 'Actwire fixture event user@example.test\n';;
*) printf 'UNEXPECTED COMMAND\n' >> "$PROBE_CALLS"; exit 1;;
esac
ADB
chmod +x "$work/adb"
PROBE_CALLS="$work/calls" CAR_PROBE_DIR="$work/snapshot" ADB="$work/adb" "$ROOT/tools/car-probe.sh" phone-alone >/dev/null
file=$(find "$work/snapshot" -type f | head -1)
grep -q 'Fixture Phone' "$file"
grep -q 'versionName=0.0.5' "$file"
grep -q 'assistant: com.example.assistant/.Service' "$file"
grep -q 'focus: com.pylotlight.actwire \[DEVICE\]' "$file"
! grep -q 'unrelated private line\|12:34:56:78:9a:bc\|recent logs' "$file"
! grep -q '^logcat ' "$work/calls"
PROBE_CALLS="$work/calls" CAR_PROBE_DIR="$work/opt-in" ADB="$work/adb" "$ROOT/tools/car-probe.sh" car-parked --actwire-log >/dev/null
file=$(find "$work/opt-in" -type f | head -1)
grep -q 'Actwire fixture event \[EMAIL\]' "$file"
! grep -q 'user@example.test' "$file"
! grep -q 'UNEXPECTED COMMAND\|settings put\|pm grant\|appops set\|cmd role add-role-holder' "$work/calls"
if PROBE_CALLS="$work/calls" CAR_PROBE_DIR="$work/invalid" ADB="$work/adb" "$ROOT/tools/car-probe.sh" '../bad-label' >/dev/null 2>&1; then
    echo 'Invalid label unexpectedly accepted' >&2; exit 1
fi
# Intentional nonzero for ambiguous/unauthorized/no-device situations.
cat > "$work/offline" <<'ADB'
#!/bin/sh
exit 1
ADB
chmod +x "$work/offline"
if CAR_PROBE_DIR="$work/invalid" ADB="$work/offline" "$ROOT/tools/car-probe.sh" disconnected >/dev/null 2>&1; then
    echo 'Offline device unexpectedly accepted' >&2; exit 1
fi
printf '%s\n' 'PASS: parked probe filters, optional Actwire-only logs, invalid label and offline device handling.'
