# Quick Model Editor — API Reference

Last updated: 2026-12-26.

## Build layout
- `Quick_Model_Editor.html`: standalone distributable.
- `Quick_Model_Editor_Source/src/index.html`: canonical self-contained source.
- `Quick_Model_Editor_Source/build.py`: reproducible copy build.

## Runtime architecture

The standalone embeds the complete Seamless-Cam PBR-WEB application as an offline `srcdoc` frame. `openPbrStudio(slot)` transfers the selected embedded texture into the PBR workspace using the local `qme-import-image` message. The embedded editor sends the active generated channel back as `qme-map-ready`; the parent stages it against the selected GLB image and updates the model preview. `qme-request-map` is triggered by the embedded Apply selected PBR map to model button. The embedded frame is named `QME_EMBEDDED` and skips automatic localStorage/IndexedDB WIP recovery writes.


- Three.js r128 preview with embedded GLTFLoader and FBXLoader.
- FreeOrbit camera controls, local neutral studio lights.
- GLB 2.0 parser reads JSON and BIN chunks.
- Material slot discovery maps glTF material texture references through `textures[].source` to `images[]` and `bufferViews[]`.
- Texture edits are staged in memory by image index.
- Export reconstructs bufferViews with four-byte alignment, patches only referenced image bytes, and writes a new GLB.
- Untouched models export as the original bytes without reserialization.
- No localStorage, IndexedDB, network requests or auto-save.

## Main functions
| Function | Responsibility |
|---|---|
| `init3d()` | Creates the preview renderer, camera, lights and orbit controls |
| `frame(obj)` | Frames the loaded model |
| `parseGLB(buf)` | Validates and parses GLB 2.0 JSON/BIN chunks |
| `slotRecords(glb)` | Discovers supported PBR texture slots |
| `imageBytes(slot)` | Reads embedded bufferView or data-URI image bytes |
| `loadPreview(file)` | Loads GLB or FBX into the local preview |
| `getMaterial(mi)` | Resolves the Three.js material through GLTFLoader associations |
| `applyPreview(slot, blob)` | Applies a staged image to the preview material |
| `renderSlots()` | Builds the material map interface |
| `pushHistory(index)`, `undo()`, `redo()` | In-memory edit history |
| `buildGLB()` | Patches changed image data and rebuilds the GLB container, retaining unknown chunks and blocking image/geometry bufferView overlap |
| `refreshImagePreview(index)` | Updates every material slot sharing an edited image and restores original bytes on Keep/Undo |
| `openFile(file)` | Starts a new in-memory model session |
| `download(blob, name)` | User-triggered download |

## Supported slots
Base colour, metallic/roughness, normal, occlusion and emissive maps.

## Current limitations
- FBX is preview-only. Binary FBX patching is intentionally not attempted.
- External URI images are not resolved from adjacent files.
- Packed ORM/MRS channel controls and optional PBR map generation are not implemented yet.
- GLB extension-specific material slots outside core glTF 2.0 are not exposed.
- No automated browser or Khronos validator run is recorded yet.
