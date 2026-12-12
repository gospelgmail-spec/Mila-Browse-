#!/usr/bin/env python3
"""Overlay reviewable browser implementation sources onto the reconstructed Android project."""
from pathlib import Path
import shutil
import sys

repo_root = Path(__file__).resolve().parents[1]
project_root = Path(sys.argv[1] if len(sys.argv) > 1 else "project").resolve()
source_root = repo_root / "android-source" / "app" / "src" / "main" / "java"
target_root = project_root / "app" / "src" / "main" / "java"

if not source_root.is_dir():
    raise SystemExit(f"Browser implementation source directory is missing: {source_root}")
if not target_root.is_dir():
    raise SystemExit(f"Reconstructed Android Java/Kotlin source directory is missing: {target_root}")

copied = []
for source in sorted(source_root.rglob("*.kt")):
    relative = source.relative_to(source_root)
    target = target_root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    copied.append(relative.as_posix())

if not copied:
    raise SystemExit("No versioned browser implementation sources were found.")
required = {
    "com/mila/browse/BrowserActivity.kt",
    "com/mila/browse/BrowserEngine.kt",
}
missing = required.difference(copied)
if missing:
    raise SystemExit("Required implementation files are missing: " + ", ".join(sorted(missing)))

print("Overlaid browser source files:")
for path in copied:
    print(f"  {path}")
