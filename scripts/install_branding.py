#!/usr/bin/env python3
"""Install Mila Browse's squirrel-and-globe launcher artwork into the Android project."""

from __future__ import annotations

import base64
import re
import sys
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[1]
ARTWORK_B64 = REPO_ROOT / "branding" / "mila-browse-squirrel.png.b64"
RESOURCE_NAME = "mila_browse_squirrel"
RESOURCE_PATH = Path("app/src/main/res/drawable-nodpi") / f"{RESOURCE_NAME}.png"
MANIFEST_PATH = Path("app/src/main/AndroidManifest.xml")
ANDROID_ICON = f"@drawable/{RESOURCE_NAME}"


def replace_manifest_icon(manifest: str) -> str:
    """Point both launcher icon attributes at the new density-independent PNG."""
    match = re.search(r"<application\\b[^>]*>", manifest, flags=re.DOTALL)
    if match is None:
        raise SystemExit(f"Android application element not found in {MANIFEST_PATH}")

    application_tag = match.group(0)
    for attribute in ("icon", "roundIcon"):
        pattern = re.compile(
            rf"android:{attribute}\\s*=\\s*(?:\\"[^\\"]*\\"|'[^']*')"
        )
        replacement = f'android:{attribute}="{ANDROID_ICON}"'
        if pattern.search(application_tag):
            application_tag = pattern.sub(replacement, application_tag, count=1)
        else:
            application_tag = application_tag[:-1] + f" {replacement}>"

    return manifest[: match.start()] + application_tag + manifest[match.end() :]


def main() -> None:
    project_root = Path(sys.argv[1] if len(sys.argv) > 1 else "project").resolve()
    manifest_path = project_root / MANIFEST_PATH
    resource_path = project_root / RESOURCE_PATH

    if not ARTWORK_B64.is_file():
        raise SystemExit(f"Brand artwork bundle part is missing: {ARTWORK_B64}")
    if not manifest_path.is_file():
        raise SystemExit(f"Android manifest not found: {manifest_path}")

    encoded = "".join(ARTWORK_B64.read_text(encoding="ascii").split())
    try:
        image_bytes = base64.b64decode(encoded, validate=True)
    except Exception as exc:
        raise SystemExit(f"Invalid Base64 brand artwork: {exc}") from exc

    if not image_bytes.startswith(b"\\x89PNG\\r\\n\\x1a\\n"):
        raise SystemExit("Brand artwork is not a valid PNG image.")

    manifest = manifest_path.read_text(encoding="utf-8")
    updated_manifest = replace_manifest_icon(manifest)

    resource_path.parent.mkdir(parents=True, exist_ok=True)
    resource_path.write_bytes(image_bytes)
    if updated_manifest != manifest:
        manifest_path.write_text(updated_manifest, encoding="utf-8")

    print(
        "Mila Browse squirrel launcher icon installed "
        f"({len(image_bytes)} bytes) and manifest verified."
    )


if __name__ == "__main__":
    main()
