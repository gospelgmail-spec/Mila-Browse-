#!/usr/bin/env python3
"""Apply narrowly scoped, verified source fixes to the Mila Browse bundle."""

from pathlib import Path
import sys


def replace_exact(content: str, old: str, new: str, expected: int = 1) -> str:
    actual = content.count(old)
    if actual == 0 and content.count(new) == expected:
        return content  # already patched; keep this script idempotent
    if actual != expected:
        raise SystemExit(
            f"Refusing unexpected source state: expected {expected} occurrence(s) "
            f"of {old!r}, found {actual}."
        )
    return content.replace(old, new)


root = Path(sys.argv[1] if len(sys.argv) > 1 else ".")

browser_source = root / "app/src/main/java/com/mila/browse/BrowserActivity.kt"
if not browser_source.is_file():
    raise SystemExit(f"Browser source not found: {browser_source}")

browser = browser_source.read_text(encoding="utf-8")
browser = replace_exact(
    browser,
    "import com.materialkolor.dynamicColorScheme",
    "import com.materialkolor.material3.rememberDynamicColorScheme",
)
browser = replace_exact(
    browser,
    "import androidx.webkit.WebViewCompat",
    "import androidx.webkit.ProfileStore\nimport androidx.webkit.WebViewCompat",
)
browser = replace_exact(
    browser,
    "val colorScheme = dynamicColorScheme(",
    "val colorScheme = rememberDynamicColorScheme(",
)
browser = replace_exact(
    browser,
    "windowInsets = WindowInsets.navigationBars,",
    "contentWindowInsets = { WindowInsets.navigationBars },",
    expected=2,
)
browser = replace_exact(
    browser,
    """        if (multiProfileSupported && profileId != DEFAULT_PROFILE_ID) {
            // Assign the profile before touching settings, clients, or navigation.
            WebViewCompat.setProfile(this, profileId)
        }""",
    """        if (multiProfileSupported && profileId != DEFAULT_PROFILE_ID) {
            ProfileStore.getInstance().getOrCreateProfile(profileId)
            // Assign the profile before touching settings, clients, or navigation.
            WebViewCompat.setProfile(this, profileId)
        }""",
)
if "com.materialkolor.dynamicColorScheme" in browser:
    raise SystemExit("Old MaterialKolor import remains.")
if "val colorScheme = dynamicColorScheme(" in browser:
    raise SystemExit("Old MaterialKolor function call remains.")
if "windowInsets = WindowInsets.navigationBars," in browser:
    raise SystemExit("Old ModalBottomSheet inset parameter remains.")
if "ProfileStore.getInstance().getOrCreateProfile(profileId)" not in browser:
    raise SystemExit("Secondary WebView profiles are not created before assignment.")
browser_source.write_text(browser, encoding="utf-8")

gradle_file = root / "app/build.gradle.kts"
if not gradle_file.is_file():
    raise SystemExit(f"Android build file not found: {gradle_file}")

gradle = gradle_file.read_text(encoding="utf-8")
gradle = replace_exact(
    gradle,
    "compileSdk = 36",
    """compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }""",
)
if "compileSdk = 36" in gradle:
    raise SystemExit("Old compileSdk setting remains.")
gradle_file.write_text(gradle, encoding="utf-8")

print("Mila Browse API, multi-profile, and compile SDK fixes applied.")
