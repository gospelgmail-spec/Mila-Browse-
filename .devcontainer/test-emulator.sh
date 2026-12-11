#!/usr/bin/env bash
set -euo pipefail

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:/opt/gradle/gradle-9.6.0/bin:$PATH"

AVD_NAME="mila-api36"
SYSTEM_IMAGE="system-images;android-36;google_apis;x86_64"
APK="project/app/build/outputs/apk/debug/app-debug.apk"
PACKAGE="com.mila.browse.debug"
ACTIVITY="com.mila.browse.BrowserActivity"
ARTIFACTS="artifacts/emulator"
mkdir -p "$ARTIFACTS"

test -s "$APK" || {
  echo "Debug APK not found. Run .devcontainer/setup-android.sh first." >&2
  exit 1
}

if ! avdmanager list avd | grep -q "Name: $AVD_NAME"; then
  echo "Creating Android API 36 Pixel 6 emulator..."
  echo no | avdmanager create avd -n "$AVD_NAME" -k "$SYSTEM_IMAGE" -d pixel_6 --force
fi

if [ -r /dev/kvm ] && [ -w /dev/kvm ]; then
  ACCEL="auto"
  echo "KVM acceleration is available."
else
  ACCEL="off"
  echo "KVM is not exposed to this Codespace; using software emulation."
fi

echo "Starting Android emulator (headless)..."
emulator -avd "$AVD_NAME" \
  -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data \
  -gpu swiftshader_indirect -accel "$ACCEL" -memory 3072 -cores 2 \
  >"$ARTIFACTS/emulator.log" 2>&1 &
EMULATOR_PID=$!

cleanup() {
  adb emu kill >/dev/null 2>&1 || true
  wait "$EMULATOR_PID" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "Waiting for emulator device..."
timeout 300 adb wait-for-device

BOOTED=0
for _ in $(seq 1 300); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    BOOTED=1
    break
  fi
  sleep 1
done
if [ "$BOOTED" -ne 1 ]; then
  echo "Emulator failed to complete boot. Last emulator log:"
  tail -100 "$ARTIFACTS/emulator.log" || true
  exit 1
fi

adb shell input keyevent 82 >/dev/null 2>&1 || true
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

echo "Installing Mila Browse debug APK..."
adb install -r "$APK" | tee "$ARTIFACTS/install.log"

adb logcat -c
echo "Launching BrowserActivity..."
adb shell am start -W -n "$PACKAGE/$ACTIVITY" | tee "$ARTIFACTS/launch.log"
sleep 15

if ! adb shell pidof "$PACKAGE" >/dev/null 2>&1; then
  echo "Mila Browse process is not running after launch." >&2
  adb logcat -d -t 1500 > "$ARTIFACTS/logcat.txt"
  exit 1
fi

adb logcat -d -t 3000 > "$ARTIFACTS/logcat.txt"
if grep -q "FATAL EXCEPTION" "$ARTIFACTS/logcat.txt"; then
  echo "Android runtime crash detected:"
  grep -A30 -B5 "FATAL EXCEPTION" "$ARTIFACTS/logcat.txt" | tail -100
  exit 1
fi

adb exec-out screencap -p > "$ARTIFACTS/mila-browse-home.png"
adb shell dumpsys activity activities > "$ARTIFACTS/activities.txt"
adb shell pm dump "$PACKAGE" > "$ARTIFACTS/package.txt"

cat > "$ARTIFACTS/test-results.txt" <<EOF
Mila Browse Android Emulator Test
=================================
Emulator: $AVD_NAME
Android API: 36 (Google APIs, x86_64)
KVM acceleration: $ACCEL
APK: $APK
Package: $PACKAGE
Activity: $ACTIVITY

PASS: emulator booted
PASS: debug APK installed
PASS: BrowserActivity launch command completed
PASS: app process remained alive for 15 seconds
PASS: no FATAL EXCEPTION found in captured logcat
PASS: emulator screenshot captured
EOF

cat "$ARTIFACTS/test-results.txt"
echo
echo "Test artifacts: $ARTIFACTS/"
