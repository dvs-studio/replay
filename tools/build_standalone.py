#!/usr/bin/env python3
"""Build a one-file Replay variant with the local Three.js runtime embedded."""
from pathlib import Path
import argparse
import base64
import re

ROOT = Path(__file__).resolve().parents[1]
VENDOR = ROOT / "JS"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--app", default="Universal-Media-Player.html")
    parser.add_argument("--output", default="Universal-Media-Player-Standalone.html")
    args = parser.parse_args()
    app_path, output_path = ROOT / args.app, ROOT / args.output
    html = app_path.read_text(encoding="utf-8")

    start = "<!--__REPLAY_VENDOR_BUNDLE_START__-->"
    end = "<!--__REPLAY_VENDOR_BUNDLE_END__-->"
    if start in html and end in html:
        before, rest = html.split(start, 1)
        _, after = rest.split(end, 1)
        html = before + after

    sources = [
        ("three-core", VENDOR / "three.min.js"),
        ("OrbitControls", VENDOR / "three" / "three.umd.OrbitControls.js"),
        ("DRACOLoader", VENDOR / "three" / "three.umd.DRACOLoader.js"),
        ("GLTFLoader", VENDOR / "three" / "three.umd.GLTFLoader.js"),
        ("OBJLoader", VENDOR / "three" / "three.umd.OBJLoader.js"),
        ("MTLLoader", VENDOR / "three" / "three.umd.MTLLoader.js"),
        ("STLLoader", VENDOR / "three" / "three.umd.STLLoader.js"),
        ("PLYLoader", VENDOR / "three" / "three.umd.PLYLoader.js"),
        ("TDSLoader", VENDOR / "three" / "three.umd.TDSLoader.js"),
        ("LWOLoader", VENDOR / "three" / "three.umd.LWOLoader.js"),
        ("FBXLoader", VENDOR / "three" / "three.umd.FBXLoader.js"),
        ("BVHLoader", VENDOR / "three" / "three.umd.BVHLoader.js"),
        ("KTX2Loader", VENDOR / "three" / "three.umd.KTX2Loader.js"),
        ("MeshoptDecoder", VENDOR / "three" / "three.umd.MeshoptDecoder.js"),
        ("basis-transcoder-js", VENDOR / "three" / "basis" / "basis_transcoder.js"),
        ("basis-transcoder-wasm", VENDOR / "three" / "basis" / "basis_transcoder.wasm"),
        ("draco-wasm-wrapper", VENDOR / "three" / "draco" / "gltf" / "draco_wasm_wrapper.js"),
        ("draco-decoder-wasm", VENDOR / "three" / "draco" / "gltf" / "draco_decoder.wasm"),
        ("draco-decoder-js", VENDOR / "three" / "draco" / "gltf" / "draco_decoder.js"),
    ]
    blocks = [start, "\n<!-- Third-party code below is Base64-embedded and loaded on demand. -->"]
    for key, path in sources:
        if not path.is_file() or path.stat().st_size == 0:
            raise SystemExit("Standalone dependency missing: " + str(path))
        encoded = base64.b64encode(path.read_bytes()).decode("ascii")
        blocks.append(
            '<script type="application/x-replay-vendor" id="vendor-%s">%s</script>' %
            (key, encoded)
        )
    blocks.append(end)
    block = "\n".join(blocks) + "\n"

    script = re.search(r"<script(?:\s[^>]*)?>", html, re.I)
    if not script:
        raise SystemExit("Application script tag not found.")
    html = html[:script.start()] + block + html[script.start():]
    html = html.replace("<title>Universal Media Player", "<title>Universal Media Player Standalone", 1)
    output_path.write_text(html, encoding="utf-8")
    print("Built %s (%d bytes, %d embedded vendor libraries)." %
          (output_path, output_path.stat().st_size, len(sources)))


if __name__ == "__main__":
    main()
