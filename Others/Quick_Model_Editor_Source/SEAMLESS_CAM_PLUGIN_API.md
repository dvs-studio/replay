# QME ↔ Seamless-Cam PBR Plug-in API

Updated: 2026-12-27

## Purpose

This document defines the QME integration contract for the PBR editor from the user's upstream Seamless-Cam project. QME is the host and source-of-truth for the opened GLB. Seamless-Cam PBR is an embedded processing/preview plug-in. It receives a temporary model snapshot plus one selected material image, and can return a generated texture channel to QME.

## Source and clone relationship

- Upstream repository: https://github.com/dvs-studio/seamless-cam
- Local submodule: `Others/Quick_Model_Editor_Source/Seamless-Cam-Source/`
- Pinned revision: `ebedb82624253acaebe335b155cb7d73509dabb2`
- Editable PBR sources: `Seamless-Cam-Source/PBR-WEB/src/`
- Generated standalone bundle: `Seamless-Cam-Source/PBR-HTML/index.html`
- Build command (run from the submodule root): `node PBR-WEB/tools/build-single-file.mjs`

The local folder is a Git submodule, so it tracks the original repository and exact commit rather than becoming an independently copied fork. The upstream repository is not modified by QME. Initialise the source after cloning replay with `git submodule update --init --recursive`, or clone replay using `git clone --recurse-submodules https://github.com/dvs-studio/replay.git`.

## Runtime packaging

QME's actual runtime does not load files from the submodule or request code over the network. The canonical QME HTML contains `PBR_STUDIO_B64`, an adapted Seamless-Cam PBR standalone payload with the QME bridge receiver appended. QME decodes this payload and assigns it to the `QME_EMBEDDED` iframe's `srcdoc`. This is required to preserve the standalone offline HTML contract.

The embedded copy intentionally differs from upstream. Its QME-specific additions include the message receiver, external-model renderer handoff, selected-image import, generated-map return action, embedded-mode persistence suppression, and the Apply selected PBR map action. Keep the upstream clone pristine; merge upstream changes deliberately into the embedded payload and reapply/verify the QME bridge.

## Public runtime descriptor

Both `Others/Quick_Model_Editor_Source/src/index.html` and `Others/Quick_Model_Editor.html` expose:

```js
window.QME_SEAMLESS_PBR_PLUGIN_API
```

Descriptor version: `1.0.0`  
Bridge protocol version: `1`.

The frozen descriptor contains:

- `id`: `qme.seamless-cam-pbr`
- `upstream`: repository, ref, pinned commit, source file, editable source directory and submodule path
- `runtime`: iframe/srcdoc mode, embedded payload variable, offline and network-required flags
- `protocol`: message names in each direction
- `getStatus()`: returns a frozen snapshot containing `modelLoaded`, `iframeLoaded` and `activeSlot`

The descriptor is metadata/introspection; it does not allow an external script to take ownership of QME's GLB session.

## Protocol v1

### QME host → PBR plug-in

| Type | Payload | Meaning |
|---|---|---|
| `qme-set-model` | `name`, `positions`, `normals`, `tangents`, `uvs`, `indices`, `indexType` | Send a temporary transformed mesh snapshot for PBR display. Attribute arrays are Float32Array; indices are Uint16Array or Uint32Array. |
| `qme-clear-model` | none | Release the external model preview and restore the PBR primitive preview. |
| `qme-import-image` | `bytes` ArrayBuffer, `name`, `mime`, `targetWidth`, `targetHeight` | Import the currently selected embedded GLB image into the PBR editor. |
| `qme-request-map` | none | Optional request for the active channel when its generation state is current. |

### PBR plug-in → QME host

| Type | Payload | Meaning |
|---|---|---|
| `qme-model-ready` | `name`, `vertices`, `triangles` | External preview mesh accepted. |
| `qme-imported` | `name`, `targetWidth`, `targetHeight` | Source image imported. |
| `qme-map-ready` | `channel`, `name`, `bytes` ArrayBuffer | Generated PNG channel is ready for QME to validate and stage. |
| `qme-error` | `message` | Bridge or processing error. |

The frame receiver checks `event.source === parent` and requires `window.name === "QME_EMBEDDED"`. The host checks that incoming events originate from the configured PBR iframe's `contentWindow`. Messages are structured-clone payloads; typed-array/image buffers are transferred where possible. Message target origin is currently `*` for the embedded `srcdoc`/local-file compatibility path, so source-window checks are part of the bridge contract.

## Ownership and data flow

1. QME opens the GLB and retains the original bytes, parsed container, material/image indices, staging maps, undo/redo history and export state.
2. QME builds a temporary preview mesh from the active model's world-transformed vertex attributes and sends it to PBR.
3. QME sends the selected embedded image and original image dimensions.
4. PBR processes the selected texture locally and emits the chosen generated channel as PNG bytes.
5. QME routes the channel to the matching supported slot on the same material, merges only the selected packed RGB channel when appropriate, preserves other channels/alpha, resamples to target dimensions, and stages the replacement.
6. QME exports by patching the original GLB JSON/BIN container. The PBR preview mesh is never exported as geometry.

The temporary model transfer does not alter source geometry, accessors, UVs, skins, skeleton, or animations. Height remains a standalone image export because core glTF has no standard height/displacement texture slot. If a matching material slot is absent, QME does not overwrite an unrelated slot.

## Offline and persistence boundaries

- No runtime network call to Seamless-Cam, no remote iframe URL, and no server dependency.
- The PBR frame is loaded from embedded HTML and must not create independent localStorage/IndexedDB recovery drafts while embedded.
- QME owns the in-memory GLB session and all staged edits.
- The original opened model is never overwritten; export is a new download.
- Do not use the PBR preview scene as a GLB serialization source.

## Upstream synchronization checklist

1. Fetch/update the submodule pointer from Seamless-Cam `main`; record the exact commit SHA.
2. Read the upstream PBR-WEB source and its tests/build instructions. Rebuild the generated single-file bundle from `PBR-WEB/src/` when needed.
3. Review the upstream HTML/source diff and merge desired changes into QME's embedded PBR payload.
4. Reapply and verify the QME-specific bridge receiver and embedded persistence guards.
5. Update `QME_SEAMLESS_PBR_PLUGIN_API.upstream.commit`, `API_REFERENCE.md`, the handover and this document.
6. Run `python3 build.py` from the QME source project and confirm source/release byte identity.
7. Validate protocol payloads and GLB patch/export invariants. Record browser/GPU/validator results separately from static checks.

Do not commit changes to the upstream Seamless-Cam repository for a QME-only integration task.
