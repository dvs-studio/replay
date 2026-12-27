# Quick Model Editor — source project

This project builds the offline standalone application at `../Quick_Model_Editor.html`.

## Source of truth
- `src/index.html` — complete source and distributable HTML. It embeds the Three.js runtime, loaders, PBR Studio and first-party application code.
- `build.py` — copies the source file to the standalone release location.

The source and standalone are kept byte-for-byte synchronized. The application can run from `file://` without a CDN, server, npm install or network connection. Embedded third-party notices are retained.

## Current capabilities
- GLB 2.0: discover embedded glTF material maps, replace PNG/JPEG images, update live material previews, preserve per-slot texture transforms/sampler settings, undo/redo, keep a replacement, restore the original, and export a new GLB.
- Export: changed images are written as new bufferViews (copy-on-write), then the generated GLB is reparsed and replacement image bytes are checked before download.
- PBR Studio: embedded Seamless-Cam image editor with local image import, editable raster layers, generated material maps and a bridge that applies the selected generated channel to the selected GLB texture slot.
- PBR bridge: importing a new source clears prior generated maps; a selected channel cannot be sent while it is stale or still generating.
- AI-assisted replacement is a manual export/edit/import workflow; no AI service is called.
- FBX: local preview only. Safe binary FBX material patching/export is not implemented and is deliberately disabled.

## Known boundaries and validation
- GLB image replacement currently accepts PNG and JPEG. External URI images/buffers and unsupported external assets are rejected rather than silently producing incomplete exports.
- FBX material replacement/export, format conversion, and baking the packed-map influence controls into exported material values are not implemented.
- Validation performed on 2026-12-27: outer application JavaScript and the embedded PBR Studio JavaScript both pass syntax parsing. An isolated GLB builder harness passed copy-on-write preservation of accessor-shared geometry bytes, byte-for-byte replacement embedding, and replacement of a data-URI image when the original JSON has no bufferViews. These checks do not replace browser interaction tests. Full desktop/mobile picker tests, visual viewport confirmation, reopening the exported GLB in an independent viewer, and Blender/Khronos validation remain outstanding; do not claim these have passed until run.

No model or edit is persisted to browser storage. The original model is never overwritten.
