# Others/ — Project Inventory and Development Status

Last updated: 2026-12-26.

## Active independent projects

| Project | Entry point | Source | Status |
|---|---|---|---|
| MotionBridge Studio | `MotionBridge_Studio.html` | Standalone active file; original source modules are not recovered | Existing animation suite; unchanged in this task |
| PLY to GLB Converter | `PLY_to_GLB_Converter.html` | `PLY_Converter_Source/` | Existing converter; user confirms real PLY testing complete; UI refresh and source recovery committed |
| Quick Model Editor | `Quick_Model_Editor.html` | `Quick_Model_Editor_Source/src/index.html` | GLB texture swap plus embedded Seamless-Cam PBR Studio integration; FBX editing remains preview-only. Browser and round-trip validation pending |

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
- Browser smoke test of the refreshed UI is still outstanding.

## Quick Model Editor
- Standalone includes embedded Three.js r128, FreeOrbit, fflate, NURBS helpers, TGALoader, GLTFLoader and FBXLoader.
- Implemented: local preview, GLB 2.0 parsing, core PBR texture-slot discovery, Keep / Swap / manual AI export-import loop, shared-image awareness, in-memory undo/redo, changed texture export and GLB container patch export.
- External GLB buffers/images are rejected to maintain offline behaviour.
- Unknown GLB chunks are preserved. Export is blocked if a texture bufferView is also referenced by accessor geometry data.
- FBX is preview-only. Binary FBX material patching/export is not implemented.
- ORM/MRS channel controls, PBR generation, displacement editing and format conversion remain outstanding.
- JavaScript syntax checks passed; no browser, Blender or Khronos Validator run is claimed.

## Boundaries
- MotionBridge and PLY remain independent applications.
- Quick Model Editor is independent and must not modify Seamless-Cam or the PLY Converter.
- Universal Media Player Pro remains exclusively assigned to Claude and is out of scope.
- Work directly on `main`; no persistent feature branches.
