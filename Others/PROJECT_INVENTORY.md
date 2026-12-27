# Others/ — Project Inventory and Development Status

Last updated: 2026-12-27.

## Active independent projects

| Project | Entry point | Source | Status |
|---|---|---|---|
| MotionBridge Studio | `MotionBridge_Studio.html` | Standalone active file; original source modules are not recovered | Existing animation suite; unchanged |
| PLY to GLB Converter | `PLY_to_GLB_Converter.html` | `PLY_Converter_Source/` | User-confirmed real PLY testing complete; UI refresh and source recovery committed |
| Quick Model Editor | `Quick_Model_Editor.html` | `Quick_Model_Editor_Source/src/index.html` | GLB texture replacement and embedded PBR bridge repaired; source and standalone synchronized. Full browser and external round-trip acceptance testing remain outstanding |

## Archived / removed
- `MotionBridge Studio - original.html` was included in `Others_PreDevelopment_Backup_2026-12-26.zip` and then removed from the live directory as requested.
- The active `MotionBridge_Studio.html` remains.
- The active `PLY_to_GLB_Converter.html` remains.
- `Others_PreDevelopment_Backup_2026-12-26.zip` is the pre-development snapshot of all nine original entries in this directory.

## PLY Converter
- User-confirmed real SAM 3D PLY testing is marked complete.
- Interface refreshed with responsive dark studio styling and embedded MIT-licensed Tabler SVG icons.
- Cavity control remains and its algorithm is untouched.
- Splat parsing, density field, solidification, Marching Cubes, mesh cleanup, UV unwrap, colour/displacement baking, quad conversion and exporters were not intentionally changed.
- Reproducible source recovered in `PLY_Converter_Source/`.
- Rebuild from source was verified to reproduce the current standalone exactly.
- Browser smoke test of the refreshed UI remains outstanding.

## Quick Model Editor
- Standalone embeds Three.js r128, FreeOrbit, fflate, NURBS helpers, TGALoader, GLTFLoader, FBXLoader and Seamless-Cam PBR Studio.
- Implemented: GLB 2.0 material texture discovery; PNG/JPEG replacement; preview application; Keep replacement / Restore original; undo/redo; changed-texture export; copy-on-write GLB image embedding; byte-for-byte verification of replacement image payloads before export.
- Preview repair preserves the original texture sampler and UV transform properties. Material lookup includes glTF association and name fallbacks.
- Embedded PBR Studio now invalidates prior map outputs on source-image import and blocks sending stale or still-generating maps to the GLB.
- PBR output reports whether the target viewport material actually updated; it no longer describes an unverified update as successful.
- External URI images/buffers are rejected; FBX is preview-only and has no binary material export.
- Packed ORM/MRS influence sliders are preview-only and are not baked into GLB export.
- Source and standalone are synchronized by the QME build contract.
- Validation performed on 2026-12-27: outer application script and embedded PBR Studio script passed syntax parsing; isolated GLB builder tests passed copy-on-write preservation of original accessor-shared geometry, replacement byte embedding, and no-existing-bufferViews handling. This is not a browser acceptance test. Full desktop/mobile PNG/JPEG picker tests, visible model-texture confirmation, exported-file reopen in a second viewer, and Blender/Khronos validation remain outstanding.

## Boundaries
- MotionBridge and PLY remain independent applications.
- Quick Model Editor is independent and must not modify Seamless-Cam's standalone source or the PLY Converter, except for its deliberately embedded PBR Studio bridge payload.
- Universal Media Player Pro remains exclusively assigned to Claude and is out of scope.
- Work directly on `main`; no persistent feature branches.
