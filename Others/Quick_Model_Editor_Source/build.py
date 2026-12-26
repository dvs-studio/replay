#!/usr/bin/env python3
"""Build the Quick Model Editor standalone from its self-contained source."""
from pathlib import Path
import shutil

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "src" / "index.html"
OUTPUT = HERE.parent / "Quick_Model_Editor.html"

if not SOURCE.is_file():
    raise SystemExit(f"Missing source: {SOURCE}")
shutil.copyfile(SOURCE, OUTPUT)
print(f"Built {OUTPUT} ({OUTPUT.stat().st_size:,} bytes)")
