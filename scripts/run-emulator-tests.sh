#!/usr/bin/env bash
# Run connected Android tests from the reconstructed Gradle project and collect diagnostics.
set -uo pipefail

repo_root="${GITHUB_WORKSPACE:-$(cd "$(dirname "$0")/.." && pwd)}"
project_dir="$repo_root/project"

if [[ ! -f "$project_dir/settings.gradle" && ! -f "$project_dir/settings.gradle.kts" ]]; then
  echo "Reconstructed Gradle project not found at $project_dir" >&2
  exit 2
fi

cd "$project_dir" || exit 2
bash "$repo_root/scripts/retry-gradle-task.sh" gradle --no-daemon connectedDebugAndroidTest
test_exit=$?

mkdir -p emulator-artifacts
for name in tabs-two-column customizations tools user-scripts private-mode profile-color-pills profiles; do
  adb shell run-as com.mila.browse.debug cat "files/ui-screens/$name.png" > "emulator-artifacts/$name.png" 2>/dev/null || true
done

adb shell am force-stop com.mila.browse.debug || true
adb shell am start -W -n com.mila.browse.debug/com.mila.browse.BrowserActivity || true
sleep 5
adb exec-out screencap -p > emulator-artifacts/browser-home.png || true
adb logcat -d -v threadtime > emulator-artifacts/logcat.txt || true

exit "$test_exit"
