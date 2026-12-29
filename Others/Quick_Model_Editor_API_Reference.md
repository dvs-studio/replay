# Quick Model Editor — API Reference

Last updated: 2026-12-28.

## Build

Source: `Others/Quick_Model_Editor_Source/src/index.html`. Release: `Others/Quick_Model_Editor.html` (copied by `build.py`, byte-identical). One offline HTML file; no iframe, no network.

## Architecture

PBR Studio is a panel of the editor itself and works on the loaded model. There is no model hand-over.

- `state.glb`: parsed original JSON/BIN. Never mutated.
- `state.over`: `"material:slot"` to image record, or `null` for removed. Slots: base, normal, mr, occlusion, emissive, spec.
- `state.height`: per-material height map (preview bump and PNG export only; not in the GLB).
- `buildGLB()`: writes the edits into a copy of the container. With no edits it returns the original bytes.
- Specular-glossiness materials: base and spec resolve to the extension textures; metal-rough rows are hidden.
- Roughness is channel G and metallic channel B of the packed image (R when the material is marked MRS). Occlusion writes only R when it shares that image.
- Generator: UV-island mask, mask-weighted blurs, broad brightness discarded as lighting, glTF (+Y) normals, 12 px edge padding, working size up to 2048.

## Mandatory QME Pro requirement

QME Pro must provide direct visibility of the model's embedded material textures and the ability to replace any supported embedded texture without losing QME's procedural generator. This is a release-blocking requirement, not an optional enhancement:

- Users must be able to inspect each material's embedded texture slots and preview the selected map on the model.
- Users must be able to replace a generated or original embedded map from an image file or another compatible slot, then see the replacement on the model and in the exported GLB.
- Replacing a generated map must detach that map from automatic regeneration while preserving the generator algorithm and the material's generator settings. The replacement remains intact when other generator sliders move; pressing Generate explicitly runs the original algorithm again.
- Generator values (including invert-height) are stored per material. Switching material restores that material's values.
- Selecting Normal, Roughness, Metallic, Occlusion or Height preview focuses the relevant generator sliders; returning to Material view restores the complete generator control set. The visible controls must follow the currently selected material and map preview.
- Acceptance test: generate a map, replace it with a different image, change an unrelated generator slider, switch materials and preview modes, export and reopen the GLB. The replacement must remain embedded and unchanged; explicitly selecting Generate must then recreate it with the preserved algorithm/settings.

## Generator and replacement behavior (2026-12-29)

The standalone and canonical source now implement per-material generator profiles and preview-mode-focused controls. A generated map replacement clears the generated-state marker through `setRow()` while leaving the procedural functions and per-material parameter profile intact. Only maps still marked as generated are regenerated when their controlling slider changes. Slider-to-map dependencies are scoped: detail/shape affect height, normal and occlusion; normal strength affects normal; AO strength affects occlusion; roughness controls affect roughness; metallic controls affect metallic. The selected preview mode scrolls the corresponding map card into view.

This is source-level implementation. Browser/WebGL interaction, actual texture-picker replacement, GLB export/reopen and visual mobile testing still need independent runtime acceptance testing.

## Plug-in descriptor

`window.QME_SEAMLESS_PBR_PLUGIN_API` (version 2.0.0, runtime mode `native`) exposes `getStatus()`: model, format, material, changedSlots, busy. Seamless-Cam is reference only; no code is loaded from it.

## Removed with the embedded studio

Edit Tile workspace, `.ssmat` projects, perspective pins, layer painting and clone stamp, sphere/cube/plane preview, MatCap and HDRI loading. They remain in git history and in Seamless-Cam.

## Verification (2026-12-28)

Headless Chromium with software WebGL and the Khronos glTF Validator, on generated test GLBs and Trees.glb: unchanged export identical, accessors and meshes unchanged after edits, generate, swap, slot exchange, undo/redo, reopen, ORM merge, shared atlas, phone width. Not tested: FBX, Blender re-import, real phone or GPU.


## FBX workflows and metadata-only mesh gallery (2026-12-30)

- FBX is loaded for direct in-app preview and material texture replacement. QME does not offer FBX export/save.
- Missing/unresolved FBX texture references receive material-slot-specific grayscale checkerboards so adjacent slots remain visually distinguishable. Texture names found in the FBX byte stream are listed as hints; they are not guaranteed to be a complete dependency inventory.
- Each FBX material has a replacement slot selector for Albedo/Base colour, Normal, Bump, Displacement, Roughness and Metallic. Bump and displacement are applied to the live Three.js FBX material preview; displacement depends on the mesh's tessellation and may not resemble a final offline render.
- The FBX UV rebuild guide is a 2048×2048 UV-island atlas with material-slot brightness separation. It is a reconstruction template for an external AI texture-generation workflow, not an automatic AI generation or texture rebake.
- FBX → GLB creates a separate GLB file. The current converter writes static mesh geometry, normals, UV0, material groups, base colour factors and available base-colour images. It does not claim to preserve animation, skinning, morph targets or FBX-specific bump/displacement semantics. Those require downstream validation; bump/displacement are retained as QME metadata hints, not standard glTF channels.
- Other mesh formats are inspected only. The gallery reports file names, relative paths when a folder is selected, and texture-reference names extracted from readable OBJ/MTL, DAE, glTF JSON and PLY metadata; binary formats use best-effort filename scanning. It does not render those formats or preview their textures.
- Verification in this update: JavaScript syntax parsing passed using new Function on the final inline application script. No browser/WebGL FBX fixture, external texture resolution, UV-guide visual acceptance, or converted-GLB validator round trip was run.
