# PLY to GLB Converter: API Reference and Code Bookmarks

The reproducible recovered source now lives in `PLY_Converter_Source/` (`app.js`, `worker.js`, `free-orbit.js`, `three.min.js`, `page.html`, `build.py`). Line bookmarks below describe the extracted implementation; search by symbol if they have moved. `build.py` inlines the embedded Three.js r128, FreeOrbit, worker (with Marching Cubes tables) and app into `page.html`, producing one offline file, `PLY_to_GLB_Converter.html`. The HTML shell contains the UI refresh and embedded MIT Tabler SVG icon data URIs; the reconstruction algorithms remain in the extracted worker/app sources.

## 1. Pipeline

Load PLY → splat preview → **Construct Model** (density field, fill, Marching Cubes, clean) → **Generate UVs and Bake Texture** (colour, plus displacement) → Export. Nothing later in the chain runs on its own. Optional: quad conversion.

## 2. `app.js` (main thread)

| Symbol | Line | Purpose |
|---|---|---|
| `parsePLY(buffer)` | 27 | Binary little/big-endian and ASCII |
| `toSplats(d)` | 83 | Gaussian properties, or surfel samples for coloured meshes and point clouds |
| `buildSplatObject(S)` | 199 | Instanced anisotropic Gaussian preview |
| `sortSplats()` | 231 | Back-to-front counting sort |
| `makeMatcap(kind)` | 249 | Procedural matcaps |
| `renderGeometry(faces)` | 307 | Render/export buffers for triangles or quads |
| `displacedGeometry(faces, disp)` | 341 | Subdivides and displaces; welds shared positions so seams stay closed |
| `rebuildMeshView()` | 395 | Rebuilds the After view |
| `loadFile(file)` | 510 | Parse and preview only |
| `construct()` | 568 | Runs the construction in the worker |
| `bakeTexture(W, H)` | 592 | Splits rows across bake workers |
| `makeDisp(h, range, W, H)` | 631 | Height map plus 8-bit preview |
| `generateAndBake()` | 653 | UV unwrap then bake |
| `rebake()` | 670 | Same mesh and atlas, new size |
| `tryQuads()` | 683 | Experimental quad copy |
| `buildGLB(faces, tex, data)` | 725 | Own GLB writer (unlit, embedded PNG) |
| `png16(disp)` | 763 | 16-bit greyscale PNG encoder |
| `exportOBJ(faces, tex, suffix)` | 784 | OBJ, MTL (with `disp` line), PNGs |
| `wire()` | 801 | UI events |

## 3. `worker.js` (compute)

| Symbol | Line | Purpose |
|---|---|---|
| `buildSampler(S, voxel)` | 25 | [A] Spatial hash with inverse covariances |
| `sampleColor(A, ...)` | 70 | [A] Weighted splat colour at a surface point |
| `autoSettings(S)` | 121 | [B] Voxel size and triangle budget |
| `buildDensity(S, auto)` | 141 | [B] Anisotropic density grid |
| `solidify(G, iso, seal)` | 185 | [B] Fills the hollow shell; a low seal level prevents leaks at high Density |
| `marchingCubes(f, dim, origin, voxel, iso)` | 233 | [C] Outward-wound surface |
| `largestComponent(m)` | 272 | [D] |
| `fillHoles(m)` | 296 | [D] |
| `smooth(m, iters)` | 316 | [D] Taubin |
| `decimate(m, target)` | 333 | [D] |
| `construct(density)` | 436 | [B]-[D] driver |
| `unwrap(P, T, W, H)` | 470 | [E] Charts and skyline packing |
| `splatNormals(A)` | 669 | [F2] Smallest splat axis |
| `sampleHeight(A, ...)` | 682 | [F2] Signed distance from mesh to the splat surface along the normal |
| `finishHeight(h, W, H, passes)` | 732 | [F2] Padding and symmetric range |
| `bakeBand(job)` | 758 | [F] Colour and height for one band |
| `dilate(rgba, W, H, passes)` | 800 | [F] Gutter padding |
| `toQuads(P, T, chart)` | 831 | [G] |

Worker messages: `splats`, `construct`, `unwrap`, `bakeInit`, `bake` (returns `{rgba, height}`), `dilate`, `finishHeight`, `quads`.

## 4. Displacement map

- **Source:** splat geometry only. Colour and texture are never used. Each disc-like splat is intersected with the line through the texel along the surface normal; round splats vote with their centre height; three re-weighting passes reject floaters.
- **Format:** 16-bit greyscale PNG. Mid-grey (0.5) is zero; black is −range, white is +range, in model units. The exact range is shown in the app.
- **Blender:** Displace modifier, texture colour space Non-Color, UV coordinates, Midlevel 0.5, Strength = 2 × range, on a subdivided mesh.
- **glTF:** has no standard displacement slot. "Export Displaced GLB" writes a subdivided mesh with the displacement applied.
- **Measured** on a synthetic shape with fine bumps: RMS surface error fell from about 0.014 to under 0.001 model units.

## 5. Shared component

`shared/free-orbit.js` (also used by MotionBridge): orbit camera with no pole lock; replaces `THREE.OrbitControls` with the same `target` / `update()` / `dispose()` API.
