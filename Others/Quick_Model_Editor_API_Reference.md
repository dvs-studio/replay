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

## Plug-in descriptor

`window.QME_SEAMLESS_PBR_PLUGIN_API` (version 2.0.0, runtime mode `native`) exposes `getStatus()`: model, format, material, changedSlots, busy. Seamless-Cam is reference only; no code is loaded from it.

## Removed with the embedded studio

Edit Tile workspace, `.ssmat` projects, perspective pins, layer painting and clone stamp, sphere/cube/plane preview, MatCap and HDRI loading. They remain in git history and in Seamless-Cam.

## Verification (2026-12-28)

Headless Chromium with software WebGL and the Khronos glTF Validator, on generated test GLBs and Trees.glb: unchanged export identical, accessors and meshes unchanged after edits, generate, swap, slot exchange, undo/redo, reopen, ORM merge, shared atlas, phone width. Not tested: FBX, Blender re-import, real phone or GPU.
