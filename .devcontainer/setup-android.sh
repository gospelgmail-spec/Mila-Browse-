#!/usr/bin/env bash
set -euo pipefail

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_HOME="${GRADLE_HOME:-/opt/gradle/gradle-9.6.0}"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$GRADLE_HOME/bin:$PATH"

mkdir -p "$ANDROID_HOME/cmdline-tools" /opt/gradle

if ! command -v sdkmanager >/dev/null 2>&1; then
  echo "Installing Android command-line tools..."
  curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip" -o /tmp/android-cli.zip
  unzip -q /tmp/android-cli.zip -d "$ANDROID_HOME/cmdline-tools"
  mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -f /tmp/android-cli.zip
fi

if ! command -v gradle >/dev/null 2>&1; then
  echo "Installing Gradle 9.6.0..."
  curl -fsSL "https://services.gradle.org/distributions/gradle-9.6.0-bin.zip" -o /tmp/gradle.zip
  unzip -q /tmp/gradle.zip -d /opt/gradle
  rm -f /tmp/gradle.zip
fi

echo "Accepting Android SDK licenses..."
yes | sdkmanager --licenses >/tmp/mila-sdk-licenses.log 2>&1 || true

echo "Installing Android SDK, emulator, and API 36 Google APIs image..."
sdkmanager --install \
  "platform-tools" \
  "platforms;android-37.2" \
  "build-tools;37.0.0" \
  "emulator" \
  "system-images;android-36;google_apis;x86_64"

if [ ! -f mila-browse-source.zip ]; then
  echo "Reconstructing the checked-in Android source bundle..."
  cat mila-browse-source.zip.b64.* | base64 --decode > mila-browse-source.zip
fi

if [ ! -d project ]; then
  mkdir -p project
  unzip -q mila-browse-source.zip -d project
fi

python3 scripts/apply_compiler_fixes.py project
if [ -f scripts/install_branding.py ]; then
  python3 scripts/install_branding.py project
fi

echo "Building Mila Browse debug and release variants (release remains unsigned here)..."
(
  cd project
  gradle --no-daemon clean assembleDebug assembleRelease
)

echo
echo "Codespace setup complete."
echo "Run: bash .devcontainer/test-emulator.sh"
