#!/usr/bin/env python3
"""Rebuild the offline PLY converter from its extracted source components."""
from pathlib import Path
HERE = Path(__file__).resolve().parent
OUT = HERE.parent / "PLY_to_GLB_Converter.html"
result = (HERE / "page.html").read_text(encoding="utf-8")
PARTS = {"THREE_JS":"three.min.js","FREE_ORBIT_JS":"free-orbit.js","WORKER_JS":"worker.js","APP_JS":"app.js"}
for token, filename in PARTS.items():
    marker = "{{" + token + "}}"
    if marker not in result: raise SystemExit(f"Missing build marker: {marker}")
    result = result.replace(marker, (HERE / filename).read_text(encoding="utf-8"))
if "{{" in result: raise SystemExit("Unresolved build marker remains")
OUT.write_text(result, encoding="utf-8")
print(f"Built {OUT} ({OUT.stat().st_size:,} bytes)")
