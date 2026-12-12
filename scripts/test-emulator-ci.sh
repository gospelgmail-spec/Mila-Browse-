#!/usr/bin/env bash
set -euo pipefail

WORKSPACE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT_DIR="$WORKSPACE/project"
ARTIFACTS="$WORKSPACE/artifacts/emulator"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
PACKAGE_DEFAULT="com.mila.browse.debug"

mkdir -p "$ARTIFACTS"

if [[ ! -s "$APK" ]]; then
  echo "Debug APK not found: $APK" >&2
  find "$PROJECT_DIR" -type f -name '*.apk' -print >&2 || true
  exit 1
fi

AAPT="$ANDROID_HOME/build-tools/37.0.0/aapt"
if [[ ! -x "$AAPT" ]]; then
  echo "Android aapt tool is missing: $AAPT" >&2
  exit 1
fi

BADGING="$("$AAPT" dump badging "$APK")"
APP_ID="$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\\([^']*\\)'.*/\\1/p" | head -1)"
ACTIVITY="$(printf '%s\n' "$BADGING" | sed -n "s/^launchable-activity: name='\\([^']*\\)'.*/\\1/p" | head -1)"
APP_ID="${APP_ID:-$PACKAGE_DEFAULT}"

if [[ -z "$ACTIVITY" ]]; then
  echo "No launchable activity declared in debug APK." >&2
  exit 1
fi

{
  printf 'APK: %s\n' "$APK"
  printf 'Application ID: %s\n' "$APP_ID"
  printf 'Launcher activity: %s\n' "$ACTIVITY"
} | tee "$ARTIFACTS/manifest.txt"

if ! timeout 180s adb wait-for-device; then
  adb devices -l > "$ARTIFACTS/devices.txt" || true
  echo "ADB did not detect the Android emulator within 180 seconds." >&2
  exit 1
fi
BOOTED=false
for attempt in $(seq 1 300); do
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then
    BOOTED=true
    break
  fi
  sleep 1
done
if [[ "$BOOTED" != true ]]; then
  echo "Android emulator did not finish booting." >&2
  adb devices -l > "$ARTIFACTS/devices.txt" || true
  exit 1
fi

adb logcat -c
timeout 90s adb install -r "$APK" | tee "$ARTIFACTS/install.log"
timeout 60s adb shell am start -W -n "$APP_ID/$ACTIVITY" | tee "$ARTIFACTS/launch.log"
sleep 15

if ! timeout 30s adb shell pidof "$APP_ID" > "$ARTIFACTS/process.txt"; then
  echo "Mila Browse process is not running after launch." >&2
  timeout 45s adb logcat -d -t 3000 > "$ARTIFACTS/logcat.txt" || true
  exit 1
fi

adb logcat -d -t 3000 > "$ARTIFACTS/logcat.txt"
if grep -q "FATAL EXCEPTION" "$ARTIFACTS/logcat.txt"; then
  echo "Android runtime crash detected:" >&2
  grep -A30 -B5 "FATAL EXCEPTION" "$ARTIFACTS/logcat.txt" | tail -100 >&2
  exit 1
fi

timeout 60s adb exec-out screencap -p > "$ARTIFACTS/mila-browse-home.png"
timeout 45s adb shell dumpsys activity activities > "$ARTIFACTS/activities.txt"
timeout 45s adb shell pm dump "$APP_ID" > "$ARTIFACTS/package.txt"

cat > "$ARTIFACTS/test-results.txt" <<EOF
Mila Browse Android Emulator Smoke Test
=======================================
Emulator: Android API 36, Google APIs, x86_64
Application ID: $APP_ID
Launcher activity: $ACTIVITY

PASS: emulator booted
PASS: debug APK installed
PASS: launcher activity started
PASS: application process remained alive for 15 seconds
PASS: no FATAL EXCEPTION found in captured logcat
PASS: emulator screenshot captured
EOF

cat "$ARTIFACTS/test-results.txt"
