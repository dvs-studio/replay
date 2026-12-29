> 2026-12-28: PBR Studio is now native; see ../Quick_Model_Editor_API_Reference.md. Text below that mentions an embedded PBR document is out of date.

# Quick Model Editor — source project

This project builds the offline standalone application at ../Quick_Model_Editor.html.

## Repository ownership and source locations

The user states that they own both repositories:
https://github.com/dvs-studio/replay
https://github.com/dvs-studio/seamless-cam

QME canonical source:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor_Source/src/index.html

QME standalone release:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor.html

PBR Studio source-of-truth standalone:
https://github.com/dvs-studio/seamless-cam/blob/main/PBR-HTML/index.html

The PBR standalone is the source reference for QME's embedded PBR Studio. The Seamless-Cam repository was not edited in this QME task; QME embeds its own bridged copy. QME is independent of UMP Pro and must not be merged into the root media application.

## Source and release ownership

- src/index.html is the canonical self-contained QME source.
- build.py copies src/index.html to ../Quick_Model_Editor.html.
- The source and release must be byte-for-byte identical after every source change.
- Runtime is a single HTML file and works from file:// without a CDN, remote script, server, npm install or network connection.
- Embedded third-party notices must remain intact.

Build from this directory:

    python3 build.py

## Current capabilities

- GLB 2.0 material texture discovery, local PNG/JPEG swap, live preview, sampler/UV-transform preservation, Keep/Restore, undo/redo and new-file export.
- GLB export uses copy-on-write image replacements in new bufferViews, four-byte alignment, retention of untouched BIN/accessor data and unknown chunks, then reparses the result and verifies changed image bytes.
- PBR Studio embeds the current Seamless-Cam PBR standalone, including its Edit/PBR workspaces, layer editing, five generated channels, MatCap/HDRI and POM preview.
- QME model bridge sends a transient mesh snapshot from the active GLB into the embedded PBR renderer. The PBR preview uses this imported model instead of its Sphere/Cube/Plane primitives. This snapshot is preview-only; QME export continues to patch the original GLB container.
- PBR texture bridge sends the selected embedded material texture into PBR Studio. Processing is capped at a 4096-pixel longest edge; generated channel output is resampled to the target image's original dimensions.
- Generated Base Color and Normal maps route to matching same-material slots. Metallic and Roughness route to the same material's Metallic/Roughness slot. Only the relevant packed channel is merged; the remaining RGB channels and alpha are preserved.
- Packed RGB support: ORM is R=Occlusion, G=Roughness, B=Metallic. MRS is R=Metallic, G=Roughness, B=Specular. Influence settings are applied to preview factors and baked into image channels on export.
- Packing/influence settings are recorded in material extras as qmePackedPbr and restored when QME opens that edited GLB.
- PBR source import invalidates stale generated maps; the bridge rejects stale or generating channels. Embedded PBR suppresses its independent localStorage/IndexedDB recovery so QME remains the sole memory-session owner.
- AI-assisted replacement remains a manual local export/edit/import loop; no AI service is called.
- FBX is preview-only. Safe binary FBX material patching/export remains deliberately disabled.

## Important boundaries

- GLB image editing accepts embedded PNG/JPEG replacements. External URI images and external buffers are rejected rather than silently producing incomplete exports.
- PBR generation requires an existing matching material slot: Base Color, Normal or Metallic/Roughness. QME does not yet append a missing standard glTF map slot automatically.
- Height is not a core glTF material texture slot. The current QME bridge does not attach generated Height maps to GLB materials. Export Height separately from PBR Studio; the PBR generator's 8-bit output is not a replacement for the planned 16-bit displacement workflow.
- MRS Specular is retained in the packed blue channel and QME metadata, but the standard Three.js glTF preview does not shade that custom channel. External glTF viewers that do not understand qmePackedPbr may interpret MRS differently from QME.
- The PBR generator processes images at up to 4096 px on the longest edge and QME resamples results to original target dimensions. This preserves dimensions, not necessarily original high-frequency detail above the processing cap.
- Geometry, accessors, skinning, animation and untouched model data are never exported from the Three.js preview. They are retained from the original GLB container.
- FBX binary patch/export, ASCII FBX conversion, GLB/FBX conversion and GLB extension-specific material slots are not implemented.

## Validation record — 2026-12-27

- JavaScript syntax parsing passed for the outer QME application scripts, embedded PBR Studio scripts and current standalone PBR source.
- QME source and standalone were synchronized on main after the latest code changes.
- Static marker audit confirmed the external-model API, 32-bit index support, QME model message, PBR channel routing, packed channel merge, export bake and metadata restore code paths.
- Browser interaction, file:// offline operation in desktop/mobile browsers, WebGL2 rendering on representative GLBs, repeated picker tests, actual GLB byte comparisons on a multi-material fixture, Khronos glTF Validator and Blender reopen tests have not been performed in this run. Do not claim those gates have passed.

No model or edit is persisted by QME to browser storage. The original opened model is never overwritten.


## Seamless-Cam PBR source and plug-in relationship

The original `dvs-studio/seamless-cam` repository is linked as a Git submodule in this source project:

`Seamless-Cam-Source/`

Submodule URL: `https://github.com/dvs-studio/seamless-cam.git`  
Pinned upstream commit: `ebedb82624253acaebe335b155cb7d73509dabb2`.

The authoritative editable PBR implementation is `Seamless-Cam-Source/PBR-WEB/src/`; `Seamless-Cam-Source/PBR-HTML/index.html` is its generated offline distribution. QME does not load that folder at runtime. It embeds an adapted copy in `PBR_STUDIO_B64` and loads it through the `QME_EMBEDDED` iframe's `srcdoc`, preserving the single-file/offline release. QME-specific bridge code is part of the embedded copy; the upstream source remains unchanged.

See [SEAMLESS_CAM_PLUGIN_API.md](SEAMLESS_CAM_PLUGIN_API.md) for the frozen runtime descriptor, protocol v1 message schema, ownership boundaries, and source synchronization procedure.
