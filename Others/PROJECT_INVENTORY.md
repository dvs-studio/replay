# Others/ — Project Inventory and Development Status

Last updated: 2026-12-29.

## Active independent projects

| Project | Entry point | Source | Status |
|---|---|---|---|
| MotionBridge Studio | `MotionBridge_Studio.html` | Standalone active file (`Others/MotionBridge_Studio.html`) | v2.0.0 completed (2026-12-26): Phase 1 (`1A–1Q`) + Intelligent Bezier Path Layer & offline AI Gait Choreographer + UI refresh. Headless Chrome verified (0 errors, 0 network). See `MotionBridge_Changelog.md` |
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

- Source: Quick_Model_Editor_Source/src/index.html. Release: Quick_Model_Editor.html (identical).
- Native PBR Studio: per-material slots, swap from file or between slots, generate missing maps along the UV layout, packed ORM/MRS, specular-glossiness colour textures, verified GLB export.
- FBX supports direct in-app material texture replacement (including bump and displacement preview), per-material checkerboard fallbacks for unresolved base-colour textures, an AI-oriented UV rebuild guide, and FBX → GLB conversion. FBX export/save is intentionally not offered. Conversion currently targets static geometry, UV0, normals, material groups and base-colour images; animation/skin/morph and FBX-specific bump/displacement preservation are not guaranteed.
- Other mesh formats are metadata-only in the asset gallery: filenames, paths and extracted texture-reference names from readable OBJ/MTL, DAE, glTF JSON and PLY metadata (best-effort binary scan otherwise); no 3D preview.
- See Quick_Model_Editor_API_Reference.md and Quick_Model_Editor_Agent_Handover.md for current FBX scope and tests run/not run.

## QME Pro compulsory requirement

QME Pro is not complete unless users can inspect and preview the textures embedded in a model, replace a built-in/generated texture, see that replacement on the model, and preserve it in the exported/reopened GLB. The unique procedural PBR generation algorithm must remain available: a swapped image is detached from automatic regeneration, while its generator recipe/settings remain available for an explicit Generate action. Generator controls must be material-specific and focused on the selected PBR preview mode. The 2026-12-29 source-level implementation is committed; runtime acceptance testing is still outstanding.

## Boundaries
- MotionBridge and PLY remain independent applications.
- Quick Model Editor is independent and must not modify Seamless-Cam's standalone source or the PLY Converter.
- Universal Media Player Pro remains exclusively assigned to Claude and is out of scope.
- Work directly on `main`; no persistent feature branches.
