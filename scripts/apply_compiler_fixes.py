#!/usr/bin/env python3
"""Apply narrowly scoped, verified source fixes to the Mila Browse bundle."""

from pathlib import Path
import sys

root = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
source = root / "app/src/main/java/com/mila/browse/BrowserActivity.kt"
if not source.is_file():
    raise SystemExit(f"Browser source not found: {source}")

text = source.read_text(encoding="utf-8")

def replace_exact(old: str, new: str, expected: int = 1) -> None:
    global text
    actual = text.count(old)
    if actual == 0 and text.count(new) == expected:
        return  # already patched; keep this script idempotent
    if actual != expected:
        raise SystemExit(
            f"Refusing unexpected source state: expected {expected} occurrence(s) "
            f"of {old!r}, found {actual}."
        )
    text = text.replace(old, new)

replace_exact(
    "import com.materialkolor.dynamicColorScheme",
    "import com.materialkolor.material3.rememberDynamicColorScheme",
)
replace_exact(
    "val colorScheme = dynamicColorScheme(",
    "val colorScheme = rememberDynamicColorScheme(",
)
replace_exact(
    "windowInsets = WindowInsets.navigationBars,",
    "contentWindowInsets = { WindowInsets.navigationBars },",
    expected=2,
)
replace_exact(
    "compileSdk = 36",
    """compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }""",
)

if "import com.materialkolor.dynamicColorScheme" in text:
    raise SystemExit("Old MaterialKolor import remains.")
if "val colorScheme = dynamicColorScheme(" in text:
    raise SystemExit("Old MaterialKolor function call remains.")
if "windowInsets = WindowInsets.navigationBars," in text:
    raise SystemExit("Old ModalBottomSheet inset parameter remains.")
if "compileSdk = 36" in text:
    raise SystemExit("Old compileSdk setting remains.")

source.write_text(text, encoding="utf-8")
print("Mila Browse API compatibility fixes applied.")
