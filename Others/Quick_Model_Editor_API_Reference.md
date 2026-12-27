# Quick Model Editor — API Reference

Last updated: 2026-12-27.

## Repository and build

The user owns both repositories:
https://github.com/dvs-studio/replay
https://github.com/dvs-studio/seamless-cam

QME canonical source:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor_Source/src/index.html

QME standalone:
https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor.html

PBR source-of-truth standalone:
https://github.com/dvs-studio/seamless-cam/blob/main/PBR-HTML/index.html

- The canonical QME source is Others/Quick_Model_Editor_Source/src/index.html.
- Others/Quick_Model_Editor_Source/build.py copies the source to Others/Quick_Model_Editor.html.
- Source and release must be byte-identical.
- QME is a single offline HTML file. The embedded PBR document is loaded through iframe srcdoc, not a network request.

## Runtime architecture

QME's parent document owns the GLB file, original bytes, staged image changes, history and export. The Three.js scene is a preview only. GLB export patches the original parsed JSON/BIN container and does not export the Three.js scene.

PBR Studio is embedded from the current Seamless-Cam PBR standalone. QME intentionally extends the embedded copy with a model/texture bridge. The standalone in Seamless-Cam remains the upstream source reference and was not changed during QME work.

## QME ↔ PBR message protocol

| Direction | Message | Purpose |
|---|---|---|
| QME → PBR | qme-set-model | Transfers name plus positions, normals, tangents, UVs and Uint16/Uint32 triangle indices for the active model's transient preview mesh |
| QME → PBR | qme-import-image | Transfers the selected embedded texture bytes, MIME type and original dimensions |
| PBR → QME | qme-model-ready | Confirms the external model mesh was accepted by the PBR renderer |
| PBR → QME | qme-imported | Confirms the PBR source texture imported |
| PBR → QME | qme-map-ready | Returns the selected generated PBR channel as PNG bytes |
| PBR → QME | qme-error | Returns bridge/import/export status |
| PBR UI → QME | qme-request-map | Requests the active channel when generation is current |

The iframe is named QME_EMBEDDED. In embedded mode, PBR autosave and IndexedDB/localStorage recovery are suppressed so QME remains the sole memory-session owner.

## Model transfer and preview

| Function/API | Responsibility |
|---|---|
| buildPbrModelData() | Walks the loaded Three.js GLB scene, applies object world transforms to temporary preview arrays, supplies missing normals, copies UVs, generates tangent vectors, merges mesh indices and normalizes bounds for PBR camera framing |
| PreviewRenderer.setExternalModel(data, name) | Uploads external vertex streams/indices to the embedded WebGL2 renderer and replaces primitive geometry |
| PreviewRenderer.setGeometry(geo) | Keeps the imported QME model selected while QME model data is active; otherwise retains normal Sphere/Cube/Plane behavior |
| PreviewRenderer.uploadMesh(data) | Uploads position/normal/tangent/UV attributes and chooses Uint16 or Uint32 index type |
| sendPbrModel(frame) | Transfers the temporary mesh snapshot to the iframe with transferable ArrayBuffers |
| sendPbrSource(frame, slot) | Transfers the selected texture's staged/original bytes plus original dimensions |

The model snapshot is preview-only. It does not update the parent scene, source GLB JSON, bufferViews, accessors, skinning, animations, or export geometry. Current safety bounds are four million mesh vertices and 24 million triangle indices for the PBR preview snapshot.

## Texture channel routing and replacement

| Function | Responsibility |
|---|---|
| findPbrTargetSlot(sourceSlot, channel) | Routes Base Color to the same material's baseColorTexture, Normal to normalTexture, and Metallic/Roughness to metallicRoughnessTexture |
| imageDimensions(bytes, mime) | Decodes and validates embedded source dimensions before transferring the image |
| createPbrReplacement(slot, channel, outputBytes) | Resamples generated channel output to the destination's original dimensions; merges only G/R/B for roughness/metallic where required; preserves remaining channels and alpha |
| applyPreview(slot, blob) | Updates every matching live Three.js material instance while retaining sampler and UV transform settings |
| refreshImagePreview(index) | Reapplies changed/original bytes to all slot references sharing an image |
| renderSlots() | Builds the Keep/Restore/Swap/PBR/AI/Export controls |

Supported channel routing:
- Base Color → Base Colour texture slot.
- Normal → Normal texture slot.
- Roughness → green channel of glTF Metallic/Roughness image.
- Metallic → blue channel for glTF ORM/glTF Metallic-Roughness packing, or red channel for QME MRS packing.
- Height → not attached by QME because core glTF has no standard height/displacement texture slot. Export it separately from PBR Studio.

QME processes the embedded PBR source image at a maximum longest edge of 4096 px; returned channel pixels are resampled to the destination's original dimensions. This preserves output dimensions, not all original detail above the processing cap.

## Packed RGB material data

- ORM: R=occlusion, G=roughness, B=metallic.
- MRS: R=metallic, G=roughness, B=specular. MRS is a QME packed convention, not a standard core glTF metallic/roughness layout.
- packSetting(mi) stores per-material mode and channel influence percentages.
- applyPackPreview(mi) applies preview material factors and disables AO interpretation in MRS mode.
- remapMRSPreviewBlob(blob) converts the custom MRS red-metallic channel into the standard blue-metallic channel for the current Three.js preview only.
- packedSettingsChanged() compares in-memory packing values with source GLB metadata.
- bakePackedInfluenceImages() applies each channel's influence toward its neutral value at export, using neutral values ORM: AO=255, roughness=255, metallic=0; MRS: metallic=0, roughness=255, specular=0.
- buildGLB(packedOverrides) writes baked image bytes via copy-on-write bufferViews and stores the packing/influence record in material.extras.qmePackedPbr.
- Packed image sharing with conflicting material settings is rejected before export rather than silently baking an ambiguous result.

The standard Three.js glTF preview does not shade the MRS specular channel. QME retains the channel and custom metadata; other GLB viewers may not interpret this custom convention.

## Original model and GLB export

- parseGLB(buf) validates and parses GLB 2.0 JSON/BIN chunks.
- slotRecords(glb) discovers supported core glTF material slots.
- imageBytes(slot) reads embedded bufferView/data-URI images.
- pushHistory(index), undo(), redo() manage staged per-image changes.
- buildGLB(packedOverrides) patches changed embedded image bytes, retains unknown chunks and does not serialize the Three.js scene.
- The export handler reparses the generated GLB and verifies every staged/baked replacement byte before download.

## Current limitations and validation

- FBX is preview-only. Binary FBX patch/export and ASCII-to-binary conversion are not implemented.
- QME does not yet add a missing Base Color/Normal/Metallic-Roughness texture slot; a matching same-material slot must exist before applying a generated map.
- Height is a separate image export; 16-bit displacement support is not implemented.
- Non-core glTF material extension slots are not exposed.
- External image/buffer URI GLBs are blocked; images must be embedded.
- JavaScript syntax parsing and static integration markers passed. Browser/GPU rendering, file:// desktop/mobile tests, real GLB byte-preservation fixtures, Khronos validation and Blender reopen tests remain unverified.


## Seamless-Cam PBR plug-in API and source clone

The original upstream repository is tracked inside the QME source project as a Git submodule:

- Local clone path: `Others/Quick_Model_Editor_Source/Seamless-Cam-Source/`
- Submodule declaration: repository-root `.gitmodules`
- Upstream repository: https://github.com/dvs-studio/seamless-cam
- Pinned upstream commit: `ebedb82624253acaebe335b155cb7d73509dabb2`
- Upstream standalone PBR distribution: `PBR-HTML/index.html`
- Upstream editable PBR implementation: `PBR-WEB/src/`

The submodule is a source/provenance dependency. It is not loaded by the browser at runtime. QME remains a single-file, offline application and loads the adapted PBR payload from `PBR_STUDIO_B64` into the `QME_EMBEDDED` iframe using `srcdoc`. The embedded copy contains QME-specific bridge code; it is deliberately not represented as byte-identical to the untouched upstream source. The upstream `seamless-cam` repository is not changed by QME integration work.

### Runtime descriptor

The canonical QME HTML source and standalone release expose:

```js
window.QME_SEAMLESS_PBR_PLUGIN_API
```

The frozen descriptor currently reports:

- `id`: `qme.seamless-cam-pbr`
- `version`: `1.0.0`
- `upstream.repository`, `upstream.ref`, `upstream.commit`
- `upstream.sourceFile`, `upstream.editableSource`, `upstream.submodulePath`
- `runtime.mode`: `iframe-srcdoc`
- `runtime.offline`: `true`
- `protocol.version`: `1`
- `protocol.parentToPlugin` and `protocol.pluginToParent`
- `getStatus()`: read-only session status for model, iframe and active material slot

This descriptor is an introspection/version contract. Actual model, texture and generated-map exchange continues through the message protocol below.

### Message protocol v1

| Direction | Message | Payload / effect |
|---|---|---|
| QME → PBR | `qme-set-model` | `name`, Float32Array positions/normals/tangents/UVs, Uint16Array or Uint32Array indices, and `indexType`; preview-only mesh snapshot |
| QME → PBR | `qme-clear-model` | Removes the external preview mesh and restores PBR primitive geometry |
| QME → PBR | `qme-import-image` | Transferable `bytes` ArrayBuffer, `name`, `mime`, `targetWidth`, `targetHeight` |
| QME → PBR | `qme-request-map` | Optional request for the active, current PBR channel |
| PBR → QME | `qme-model-ready` | Accepted model name, vertex count and triangle count |
| PBR → QME | `qme-imported` | Imported image name and target dimensions |
| PBR → QME | `qme-map-ready` | Generated channel, name and transferable PNG `bytes` ArrayBuffer |
| PBR → QME | `qme-error` | Human-readable bridge/import/generation error |

The embedded receiver accepts messages only from its parent window while named `QME_EMBEDDED`. The QME parent accepts replies only from the configured PBR iframe window. The protocol uses transferable buffers for mesh and image data; it does not send the original GLB container to the PBR frame.

### Data ownership and export boundary

QME owns the opened GLB bytes, original JSON/BIN chunks, image slot table, staged replacements, undo/redo history and export. PBR Studio receives only a temporary mesh snapshot for display and the selected embedded image for channel processing. When a channel is returned, QME routes it to the matching supported texture slot on the same material, stages the replacement, and performs final export by patching the original GLB container. The PBR preview mesh is never used as export geometry.

Height remains a separate image export because core glTF has no standard height/displacement material slot. Missing target slots are not silently created or replaced with unrelated textures.

### Source synchronization

1. Update the submodule pointer from the upstream `main` branch and record the new commit SHA.
2. Review upstream changes from `PBR-WEB/src/`; regenerate its standalone distribution with `node PBR-WEB/tools/build-single-file.mjs` inside the submodule when required.
3. Merge the required PBR changes into QME's embedded `PBR_STUDIO_B64` payload while retaining the QME bridge receiver and embedded-mode safeguards.
4. Update the upstream commit in the QME runtime descriptor and this API document.
5. Run `python3 build.py` from `Others/Quick_Model_Editor_Source/` and verify the source and `Others/Quick_Model_Editor.html` are byte-identical.
6. Re-check the protocol and GLB export boundary. Do not modify the upstream repository as part of a QME sync.

For a fresh checkout including the linked source, use `git clone --recurse-submodules https://github.com/dvs-studio/replay.git`, or run `git submodule update --init --recursive` after cloning.
