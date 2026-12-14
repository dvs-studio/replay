#!/usr/bin/env python3
"""Bundle official Three.js r149 FBXLoader and BVHLoader with global THREE imports."""
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent
SOURCE_FILES = [
    ROOT / "loaders" / "FBXLoader.js",
    ROOT / "loaders" / "BVHLoader.js",
    ROOT / "curves" / "NURBSCurve.js",
    ROOT / "curves" / "NURBSUtils.js",
]


def imported_three_symbols():
    result = {}
    pattern = re.compile(r"import\s*\{([^}]*)\}\s*from\s*['\"]three['\"];")
    for path in SOURCE_FILES:
        source = path.read_text(encoding="utf-8")
        for match in pattern.finditer(source):
            for raw in match.group(1).split(","):
                token = raw.strip()
                if not token:
                    continue
                parts = [part.strip() for part in token.split(" as ")]
                result[parts[-1]] = parts[0]
    return result


def main():
    for path in SOURCE_FILES:
        if not path.is_file():
            raise SystemExit("Missing official source module: " + str(path))
    symbols = imported_three_symbols()
    shim = "\n".join(
        "export const %s = globalThis.THREE.%s;" % (local, original)
        for local, original in sorted(symbols.items())
    ) + "\n"

    with tempfile.TemporaryDirectory(prefix="replay-three-bundle-") as temp:
        temp_path = Path(temp)
        shim_path = temp_path / "three-shim.mjs"
        shim_path.write_text(shim, encoding="utf-8")

        for loader in ("FBXLoader", "BVHLoader"):
            entry = temp_path / (loader + "-entry.mjs")
            entry.write_text(
                "import { %s } from %s;\n"
                "globalThis.THREE.%s = %s;\n" % (
                    loader,
                    repr((ROOT / "loaders" / (loader + ".js")).as_posix()),
                    loader,
                    loader,
                ),
                encoding="utf-8",
            )
            output = ROOT / ("three.umd." + loader + ".js")
            command = [
                "npx", "--yes", "esbuild@0.24.2", str(entry),
                "--bundle", "--format=iife", "--platform=browser",
                "--target=es2020", "--alias:three=" + str(shim_path),
                "--outfile=" + str(output),
            ]
            subprocess.run(command, cwd=ROOT, check=True)
            content = output.read_text(encoding="utf-8")
            if "globalThis.THREE." + loader not in content:
                raise SystemExit("Generated loader did not register: " + loader)
            print("built", output.name, output.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
