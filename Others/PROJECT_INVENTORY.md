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

- Canonical source: Quick_Model_Editor_Source/src/index.html.
- Standalone release: Quick_Model_Editor.html.
- Source and standalone were synchronized on main after the 2026-12-27 PBR/packed-map updates.
- Implemented: GLB core material-slot discovery; PNG/JPEG replacement; live preview; Keep/Restore; undo/redo; verified image-byte export; PBR Studio source texture transfer; transient imported-model preview in PBR Studio; matching-slot Base Color/Normal/Metallic/Roughness routing; packed ORM/MRS channel merge; export-time channel influence baking and qmePackedPbr metadata restore.
- FBX is preview-only. External URI images/buffers are blocked. Height/displacement attachment, automatic missing-slot creation, MRS specular shading, binary FBX patching/export, ASCII FBX conversion and GLB/FBX conversion remain unimplemented.
- Validation on 2026-12-27: QME and embedded PBR JavaScript syntax parsing and static bridge-marker audit passed. Browser/GPU interaction, representative GLB byte-preservation fixtures, Khronos Validator and Blender reopen acceptance remain outstanding.

## Boundaries
- MotionBridge and PLY remain independent applications.
- Quick Model Editor is independent and must not modify Seamless-Cam's standalone source or the PLY Converter, except for its deliberately embedded PBR Studio bridge payload.
- Universal Media Player Pro remains exclusively assigned to Claude and is out of scope.
- Work directly on `main`; no persistent feature branches.
