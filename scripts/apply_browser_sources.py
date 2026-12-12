#!/usr/bin/env python3
"""Overlay reviewable browser implementation sources onto the reconstructed Android project."""
from pathlib import Path
import shutil
import sys

repo_root = Path(__file__).resolve().parents[1]
project_root = Path(sys.argv[1] if len(sys.argv) > 1 else "project").resolve()
copied = []
for source_set in ("main", "androidTest"):
    source_root = repo_root / "android-source" / "app" / "src" / source_set / "java"
    target_root = project_root / "app" / "src" / source_set / "java"
    if not source_root.is_dir():
        continue
    if not target_root.is_dir():
        target_root.mkdir(parents=True, exist_ok=True)
    for source in sorted(source_root.rglob("*.kt")):
        relative = source.relative_to(source_root)
        target = target_root / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
        copied.append(f"{source_set}/{relative.as_posix()}")

required = {
    "main/com/mila/browse/BrowserActivity.kt",
    "main/com/mila/browse/BrowserEngine.kt",
    "androidTest/com/mila/browse/BrowserArchitectureTest.kt",
}
missing = required.difference(copied)
if missing:
    raise SystemExit("Required implementation or test files are missing: " + ", ".join(sorted(missing)))

manifest_source = repo_root / "android-source" / "app" / "src" / "main" / "AndroidManifest.xml"
manifest_target = project_root / "app" / "src" / "main" / "AndroidManifest.xml"
if manifest_source.is_file():
    shutil.copy2(manifest_source, manifest_target)
    copied.append("main/AndroidManifest.xml")

print("Overlaid browser source and test files:")
for path in copied:
    print(f"  {path}")
