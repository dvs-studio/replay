# Quick Model Editor — Agent Handover

Last updated: 2026-12-29.

## Repository ownership, authority and direct locations

The user explicitly states that they own both GitHub repositories:
https://github.com/dvs-studio/replay
https://github.com/dvs-studio/seamless-cam

QME is the independent product in dvs-studio/replay, limited to Others/:
Canonical source:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor_Source/src/index.html

Standalone release:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor.html

PBR Studio source-of-truth standalone:
https://github.com/dvs-studio/seamless-cam/blob/main/PBR-HTML/index.html

Use the full github.com links above when referring to these files. Do not substitute raw.githubusercontent.com links in user-facing preview instructions.

The current task explicitly authorizes QME work in the two QME HTML files and their directly related QME documentation under Others/, plus the root agentic handover's generic HTML preview convention. This is not blanket authorization to edit MotionBridge, the PLY Converter, UMP Pro, or unrelated files under Others/.

## Rebuild — 2026-12-28 (current; supersedes the sections below about the embedded PBR iframe and its bridge)

The embedded Seamless Studio never received the model or texture: it checked `window.name`, which setting `iframe.name` after creation does not change. It was removed and replaced by a native PBR Studio panel. Details and test evidence: `Quick_Model_Editor_API_Reference.md`.

## Implementation update — 2026-12-27

- Replaced the stale embedded PBR payload with a copy sourced from the current Seamless-Cam PBR standalone HTML. The Seamless-Cam repository itself was not modified; QME maintains its own embedded bridged copy.
- Added a parent-to-iframe model bridge. QME extracts a temporary mesh snapshot from the loaded GLB scene (world transforms, positions, normals, UVs, generated tangents and triangle indices), then transfers it to PBR Studio. The embedded PBR renderer uploads this external mesh and uses it instead of Sphere/Cube/Plane. 32-bit element indices are supported through WebGL2.
- The model snapshot is preview-only. It does not replace the original scene, alter QME geometry/accessors/UVs/skin data/animations, or enter GLB export. Export still patches the original GLB JSON/BIN container.
- PBR Studio receives the selected embedded texture and its original dimensions. It processes the image at a maximum 4096-pixel longest edge; generated channel output is resampled to the destination texture's original dimensions before staging.
- Generated PBR channels route to matching texture slots on the same material: Base Color to baseColorTexture; Normal to normalTexture; Metallic and Roughness to metallicRoughnessTexture. If the matching slot is absent, QME reports that no slot was changed instead of overwriting an unrelated map. Height has no core glTF material slot and is not attached to the GLB by this bridge.
- Metallic/Roughness generation merges only the selected channel into the existing packed image and preserves the remaining RGB channels and alpha. ORM uses R=occlusion/G=roughness/B=metallic. MRS uses R=metallic/G=roughness/B=specular.
- Packed influence sliders affect live preview material factors and are baked into the packed image during GLB or texture export. Neutral values are ORM AO=255, roughness=255, metallic=0; MRS metallic=0, roughness=255, specular=0. Settings are written into material extras as qmePackedPbr and restored when the edited GLB is reopened. If one packed image is shared by materials with conflicting influence settings, export is blocked with an explanatory error rather than baking ambiguous values.
- The PBR frame remains memory-only in embedded mode; it does not read or write its independent localStorage/IndexedDB recovery drafts.
- The original QME UI layout was retained; no redesign pass was included.

## Mandatory QME Pro product requirement — embedded texture visibility and replacement

This is compulsory for QME Pro and must remain in the acceptance criteria. QME Pro must expose the textures embedded in the loaded model, let users preview and replace them, and preserve the original procedural PBR generator. Replacing a generated texture must detach the replacement from automatic regeneration without deleting or changing the generator algorithm; the user can explicitly run Generate again to recreate the procedural map. Generator settings must be material-specific, and the visible slider group must follow the active material and selected PBR preview map. The exported/reopened GLB must contain the replacement. Do not mark QME Pro complete if any of these behaviors are missing.

## Implementation update — 2026-12-29: generated texture replacement and focused PBR controls

- Kept the native UV-aware generation algorithms intact.
- Added material-specific generator profiles, including invert-height state.
- Selecting a PBR preview map (Normal, Roughness, Metallic, Occlusion, Height) focuses its relevant sliders; Material view shows the complete generator controls. The relevant map card is brought into view.
- Generator slider changes now regenerate only the still-generated maps that depend on that slider, not every generated map.
- The existing Swap operation replaces the actual embedded GLB material map. `setRow()` removes the generated-state marker, so the imported replacement is no longer overwritten by subsequent slider changes. The generator recipe and that material's settings remain available; Generate explicitly reruns the algorithm.
- Source and standalone were synchronized and verified byte-identical after the change.
Latest main commits for this change:
- Standalone: `66e613ad4613eb9d6ebf45553d525ad6b7de46f1`
- Canonical source sync: `80f1ebe1b0bfa21f53a56b4d46d4d03998ad32be`
- Both files have identical Git blob SHA: `a3a0ca24da4337e676813037b926e69bdf1788cf`.

- Runtime browser, picker, visual preview, GLB export/reopen and mobile acceptance tests remain outstanding; do not describe them as passed.

## Main-branch commits

All changes were committed directly to main; no persistent feature branch was created.

- PBR payload refreshed and external model renderer bridge added: b83d61c72d8c45c972241ccce81357d702520b1a
- QME transient model extraction and channel-to-slot texture bridge added: 845a0bfc429dbf47547f8ad42692fd9e2fff1b49
- ORM/MRS influence baking and verified export implemented: fcddb7ffb717d7030f7c04ef7a99d35c66e4feaf
- Packed metadata restore and selector-preview behavior corrected: ced446a55346d80770a6eaf1ecb89bee10ba8b18
- Standalone release synchronized to the canonical source: f2a84dc8fb75c020c98f425f2821ef8be2d1faf8

The source and standalone must remain byte-identical. Run python3 build.py from Others/Quick_Model_Editor_Source/ after any source edit, then verify both files are identical.

## Current status

Implemented at source level:
- GLB embedded material-map discovery, local PNG/JPEG swap, Keep/Restore, undo/redo, live texture preview and copy-on-write GLB export.
- PBR Studio model/texture transfer, actual imported mesh preview, matching-slot channel routing and target-size texture replacement.
- ORM/MRS preview controls, per-channel packed RGB merge and export-time influence bake.
- Packed-type metadata persistence in GLB material extras.

Not completed or not yet verified:
- Browser and hardware acceptance tests, including WebGL2 model rendering, real picker behavior and visual map confirmation.
- GLB byte-preservation comparison against representative skinned/multi-material/extension fixtures, Khronos glTF Validator and Blender reopen tests.
- Height/displacement attachment. Core glTF has no standard height/displacement slot; the current bridge leaves Height as a separate PBR Studio export. The PBR generator is 8-bit and does not implement the planned 16-bit displacement workflow.
- Automatic addition of missing Base Color/Normal/Metallic-Roughness texture slots.
- MRS Specular shading. QME keeps the MRS B channel and QME metadata, but standard glTF/Three.js preview does not shade this custom channel.
- Binary FBX material patching/export, ASCII FBX conversion, GLB↔FBX conversion and non-core extension-specific map slots.

## Current files

- Others/Quick_Model_Editor.html — standalone release.
- Others/Quick_Model_Editor_Source/src/index.html — canonical source.
- Others/Quick_Model_Editor_Source/build.py — source-to-release copy builder.
- Others/Quick_Model_Editor_Source/README.md — build and feature contract.
- Others/Quick_Model_Editor_Development_Plan.md — product plan and safety constraints.
- Others/Quick_Model_Editor_API_Reference.md — bridge protocol and function index.

## Constraints to preserve

- Never overwrite the opened model.
- Never alter or export Three.js preview geometry; patch the original GLB container only.
- Untouched GLB model, accessor, skin, animation and material data must remain unchanged, except for explicit packed metadata selected by the user.
- Never persist models or edits to browser storage, IndexedDB or network.
- The embedded PBR frame must not create independent recovery drafts.
- AI replacement is a manual local image exchange; no AI API.
- Do not change the PLY Converter or MotionBridge.
- Do not modify the Seamless-Cam repo merely to update QME. Use PBR-HTML/index.html there as the PBR source reference and update the bridged copy in QME.
- Do not use Three.js re-export for GLB export.
- Work directly on main; no persistent feature branches.

## Testing evidence

- JavaScript syntax parsing passed for the outer QME script blocks, embedded PBR script blocks and current PBR standalone inline script.
- Static integration checks found the model snapshot, qme-set-model bridge, imported model renderer, unsigned-int draw path, matching channel-slot routing, packed RGB merge, packed export bake and qmePackedPbr metadata restore code.
- Source/release byte identity was checked after the final code sync.
- No interactive browser session, WebGL2 GPU test, file:// browser test, representative GLB fixture round-trip, Khronos Validator or Blender test was run in this session. Keep these marked unverified.

## HTML preview link

For a live preview, prefix the regular GitHub blob URL with https://htmlpreview.github.io/? . Keep the complete URL plain/unformatted in handoffs so it can be copied directly. Do not use raw.githubusercontent.com as the preview target.

https://htmlpreview.github.io/?https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor.html


## Seamless-Cam source dependency and QME PBR plug-in (2026-12-27)

The upstream source is now linked as a Git submodule at:

`Others/Quick_Model_Editor_Source/Seamless-Cam-Source/`

The submodule URL is `https://github.com/dvs-studio/seamless-cam.git` and the checked-in pointer is pinned to `ebedb82624253acaebe335b155cb7d73509dabb2` (upstream `main` at the time of this update). Its editable PBR implementation is in `PBR-WEB/src/`; `PBR-HTML/index.html` is the generated single-file distribution. The original upstream repository is unchanged.

QME retains an adapted, bridged PBR bundle embedded in `PBR_STUDIO_B64` and opens it with iframe `srcdoc`. This preserves QME's one-file/offline contract; the submodule is for source traceability, inspection and future synchronization, not a runtime network dependency. The embedded bundle intentionally differs from upstream through the QME receiver and embedded-mode controls.

The canonical source and standalone release expose `window.QME_SEAMLESS_PBR_PLUGIN_API` (descriptor version `1.0.0`, protocol version `1`). It identifies the source repository, pinned commit, submodule/source paths, offline iframe runtime, supported message names, and a read-only `getStatus()` function. The message schemas and source-sync workflow are documented in `Quick_Model_Editor_API_Reference.md` and `Quick_Model_Editor_Source/SEAMLESS_CAM_PLUGIN_API.md`.

To fetch the source with a fresh QME checkout, use `git clone --recurse-submodules https://github.com/dvs-studio/replay.git`. The new submodule pointer does not automatically update the embedded PBR bundle; upstream changes must be reviewed, bridged and rebuilt explicitly. Do not modify `dvs-studio/seamless-cam` as part of a QME-only update.


## FBX direct editing, UV reconstruction and GLB conversion (2026-12-30)

Current source-level implementation in Others/Quick_Model_Editor_Source/src/index.html, mirrored byte-for-byte to Others/Quick_Model_Editor.html:

1. Direct FBX preview remains available. FBX editing is in-app only; there is deliberately no FBX save/export control.
2. Missing/unresolved FBX base-colour texture slots receive grayscale checkerboard fallbacks whose brightness varies by material slot. The FBX byte stream is scanned for common image filename extensions and discovered names are displayed as recovery hints.
3. Per-material texture replacement offers Base colour, Normal, Bump, Displacement, Roughness and Metallic destinations. Bump/displacement are attached to the live Three.js FBX material for preview.
4. The FBX UV rebuild guide exports a 2048px UV-island atlas, with material-slot brightness separation, for use as a base/reference in an external AI texture reconstruction workflow.
5. FBX → GLB creates a separate GLB. The present converter handles static geometry, normals, UV0, material groups, base-colour factors and available base-colour images. It does not yet guarantee preservation of animation, skinning, morph targets, FBX bump/displacement semantics or all FBX material properties. QME does not write back to FBX.
6. Other mesh formats are metadata-only: a folder/file gallery lists names, relative paths where available, and texture names extracted from readable OBJ/MTL, DAE, glTF JSON and PLY metadata, with best-effort binary filename scanning. No 3D preview is generated for these formats.

Validation: final inline application JavaScript passed syntax parsing. Runtime FBX fixture testing, external texture replacement, UV guide inspection, GLB conversion validation and browser/WebGL testing remain outstanding. Do not report those runtime checks as passed.
