# PLY to GLB Converter — recovered reproducible source

This source project was reconstructed from the current, user-approved standalone HTML. It is a source recovery operation, not a rewrite of the converter algorithms.

## Files
- `page.html` — HTML/CSS/UI shell with four explicit build markers.
- `three.min.js` — embedded Three.js r128.
- `free-orbit.js` — existing FreeOrbit implementation.
- `worker.js` — existing compute worker, extracted verbatim.
- `app.js` — existing application code, extracted verbatim.
- `build.py` — deterministic inliner that recreates `../PLY_to_GLB_Converter.html`.

## Build
Run `python3 build.py` from this directory. The output is the standalone file in the parent `Others/` directory.

## Preservation constraints
The worker algorithms for splat sampling, density construction, solidification, Marching Cubes, mesh cleanup, UV unwrapping, texture/displacement baking and quad conversion must remain untouched unless explicitly requested. The UI refresh belongs in the HTML shell. Keep all embedded upstream licence notices.

## Validation state
The source components were extracted from the current standalone file. Rebuild comparison and browser smoke testing are still required before claiming byte-identical reproducibility or runtime validation.
