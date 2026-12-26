# Quick Model Editor — Agent Handover

Last updated: 2026-12-26.

## Implementation update — 2026-12-26
- Repaired the live texture replacement path: selected PNG/JPEG files are validated and decoded before staging; the preview updates all matching material instances, and metallic/roughness replacements update both glTF material map properties. File inputs reset after each selection and errors are reported in the visible status area.
- Embedded the complete offline Seamless-Cam PBR-WEB application inside the standalone editor. Each GLB texture slot now has a PBR Studio action. The selected embedded map is passed locally into PBR-WEB; its five generated channels, Edit workspace, paint layers, alpha-aware image operations, Perspective Pins, MatCap/HDRI and WebGL2 POM preview are available. The user can apply the selected generated channel back to the selected GLB image slot; it is staged in memory and follows the existing GLB patch export path.
- The embedded PBR instance suppresses automatic localStorage/IndexedDB recovery writes. Model and edits remain in the parent editor's in-memory session. The standalone release is 2.83 MB because the PBR application is fully embedded; it remains a single offline HTML file.
- Validation completed: QME application JavaScript parses successfully and source/release HTML were synchronized. Browser interaction, file:// offline, GLB byte-preservation, visual PBR preview, Khronos Validator and Blender round-trip tests are still outstanding. Do not claim production validation until those tests pass.

## Changelog
- 2026-12-26: First standalone implementation added. GLB 2.0 parsing, embedded PBR slot discovery, local preview, per-image swap staging, manual AI export/import loop, undo/redo, texture export and GLB container patching are implemented.
- 2026-12-26: Added a self-contained source project and copy build script. No external runtime dependencies.
- 2026-12-26: Fixed the visible status footer binding, no-edit export path, original MIME restoration on Keep/Undo, shared-image preview updates, packed metallic/roughness preview binding, missing UI selector references, and a safety check that blocks replacing an image bufferView also referenced by geometry accessors. Preserves unknown GLB chunks and blocks external GLB assets.

## Current status
The standalone is implemented for a first GLB-focused release. FBX files can be previewed, but safe binary FBX texture patching/export is not implemented and is explicitly disabled. Do not describe FBX editing as complete.

## Files
- `Quick_Model_Editor.html` — release standalone.
- `Quick_Model_Editor_Source/src/index.html` — canonical source.
- `Quick_Model_Editor_Source/build.py` — build script.
- `Quick_Model_Editor_API_Reference.md` — architecture and function index.

## Constraints to preserve
- Never overwrite the opened model.
- Never alter geometry, normals, UVs, skin weights, skeletons or animations.
- Never persist models or edits to browser storage or network.
- Untouched model data must remain unchanged.
- AI replacement is a manual local image exchange; no AI API.
- Do not modify the PLY Converter or Seamless-Cam to develop this editor.
- Do not use Three.js re-export for GLB export; patch the original GLB container.

## Testing evidence
- JavaScript syntax compilation passed for both embedded library and application script blocks.
- Static code inspection only. Browser interaction, texture visual correctness, GLB round-trip byte comparisons, Khronos Validator and Blender import tests remain outstanding.
- The current export path rebuilds bufferViews with four-byte alignment. Test models with shared bufferViews, sparse/accessor data, multiple embedded images, alpha maps, and extensions before calling this production-validated.

## Next tasks
1. Run browser smoke tests with a small GLB containing several materials and embedded maps.
2. Compare all non-image GLB JSON structures and geometry/accessor bytes before and after a single texture swap.
3. Validate edited GLBs with Khronos glTF Validator and Blender.
4. Implement safe binary FBX material patching only after a dedicated parser/writer and round-trip tests are available.
5. Add packed ORM/MRS controls and preview-only influence sliders.
6. Add optional PBR generation only after swap/export preservation is verified.

## Developer note
The embedded source is intentionally self-contained. Run `python3 build.py` from `Quick_Model_Editor_Source/` to copy `src/index.html` to the release path.
