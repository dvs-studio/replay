# Quick Model Editor: Development Plan and Agent Handover

**Status: not built. This is the brief for building it.**
Line numbers refer to `dvs-studio/seamless-cam` at commit `ebedb82` (2026-12-22). Search by symbol name if they have moved.

## 1. Goal
A **standalone project**: a single-file, offline HTML app called **Quick Model Editor**. It opens a GLB or FBX and edits **materials and textures only**. Geometry, skinning and animation are never touched.

The default job is **swapping textures**. The user keeps every map they like, and replaces any map with an image. Generation from the diffuse, and the PBR editor from seamless-cam, are optional extras for later.

## 2. Hard rules
- **Mesh geometry is never changed:** no edits to vertices, normals, UVs, skin weights, shape keys, skeleton or animation. These stay byte-for-byte where possible.
- **Default is swap only.** Generation, packing and the PBR editor are opt-in and come after the swap workflow is working.
- **Untouched materials stay as they were.** Only what the user changes is written.
- **The model stays in memory** for the whole session. It is cleared only when the session ends or the user starts a new session. The app never stores the model or edits in browser storage, IndexedDB or the network.
- **The user exports manually** and keeps their own backup. The app warns before the tab closes if there are unsaved changes.
- **No network.** AI-assisted replacement happens outside the app: the user sends an image to an AI tool, brings the returned image back, and imports it. The app does not call any AI service.
- Only reusable parts of seamless-cam are copied into this project. Do not change the seamless-cam repository itself.
- Do **not** modify the PLY to GLB Converter.
- One HTML file, all libraries inlined, offline, no server.
- Never overwrite the opened file. Export under a new name, in the same format by default.
- Complete replacement files, not patches. Give a heads-up before extra scope or files.

## 3. Workflow and scope
### 3.1 Default: swap
1. Open a GLB or FBX. The list of materials and their maps appears.
2. For each map slot, choose **Keep**, **Swap image** (local file), or **Replace with AI** (see below). Packed slots are described in 3.3.
3. Preview on the model using a neutral light, or a built-in or imported matcap.
4. Export the model and/or the changed textures as PNG.

**Replace with AI** is a manual loop: the app exports the current map as a PNG for the user to send to an external AI tool, and the user imports the returned image into the same slot. The app shows the slot's size and colour space so the returned image can be checked.

Per slot the app shows the image size, colour space, whether it is shared, and the changed state.

### 3.2 Later: generation and the PBR editor (optional)
Only after 3.1 works:
- Generate height, normal, roughness and metallic from the diffuse using the seamless-cam PBR editor's controls, then bake and apply.
- Every generated map is also swappable, and never replaces an existing map silently.
- **Displacement depth slider:** percentage of current range, 0 to 300%, default 100%. It previews live on a temporary preview copy; Apply changes only the map pixels.
- Other: undo and redo, changed-map list, size warnings, material presets as JSON, matcaps.

Left out on purpose, because they would break alignment with the UVs: crop, rotate, perspective pins, seam blending, mirrored edges and repeat tiling.

### 3.3 Packed material types (optional)
Some sources store several maps in one image. The user chooses a packing type per material, so the editor can skip generating separate maps.

| Type | Red | Green | Blue | Notes |
|---|---|---|---|---|
| **Separate** (default) | — | — | — | One image per map |
| **ORM** | Occlusion | Roughness | Metallic | Common glTF packing |
| **Metallic-Roughness-Specular** | Metallic | Roughness | Specular | Confirmed by the owner |

For packed types, the app shows one **influence slider per named plug** (for example Occlusion 0 to 100%, Roughness 0 to 100%, Metallic 0 to 100%). Each slider sets how strongly that channel is applied to its plug (`0` ignores it, `100%` applies it fully). Changing a slider changes only the preview, not the file, until export.

## 4. Reuse from seamless-cam (PBR-WEB)
Reuse these as modules. Read `PBR-WEB/AGENTS.md`, `ARCHITECTURE.md`, `CODE_BOOKMARKS.md` and `SINGLE_FILE_BUILD.md` first.

| Need | Symbol | Location |
|---|---|---|
| Default channel settings | `defaultPbrSettings` | `src/pbr-core.js:294` |
| Diffuse levels and HSL | `makeBaseColor` | `src/pbr-core.js:346` |
| Displacement adjustments | `makeHeight` | `src/pbr-core.js:382` |
| Normal / roughness / metallic | `makeNormal`, `makeRoughness`, `makeMetallic` | `src/pbr-core.js:425`, `src/pbr-core.js:528`, `src/pbr-core.js:577` |
| Paint layers | `createLayerStack`, `applyEraserStroke`, `applyCloneStampStroke` | `src/pbr-core.js:1256`, `src/pbr-core.js:1500`, `src/pbr-core.js:1524` |
| Material packages (.ssmat) | `buildStoredZip`, `readZipEntries` | `src/pbr-core.js:1063`, `src/pbr-core.js:1138` |
| Image import | `detectImageFileSignature`, `imageToBuffer` | `src/app.js:345`, `src/app.js:298` |
| Undo / redo | `commitHistory`, `undo`, `redo` | `src/app.js:226`, `src/app.js:270`, `src/app.js:279` |
| Paint viewport | `bindEditWorkspaceEvents`, `renderEditViewport` | `src/app.js:1736`, `src/app.js:945` |
| Preview renderer | `PreviewRenderer`, `setMaps`, `setMatcap` | `src/gl-preview.js:414`, `src/gl-preview.js:670`, `src/gl-preview.js:723` |
| Single-file build | build script | `tools/build-single-file.mjs` |
| Image swap helpers | `imageToBuffer` (do not use for 16-bit originals), `canvasToPngBytes` | `src/app.js` |

**Gaps in seamless-cam you must fill**
- It has **no GLB or FBX code**. Model loading, preview of the loaded mesh, and export are new work.
- Its preview shows Sphere, Cube and Plane only, and fakes height with parallax. It must show the loaded mesh. To preview depth, displace a **temporary preview copy** (subdivided). It is never saved.
- `imageToBuffer` shrinks images to 2048 by default and the pipeline is 8-bit. Never pass untouched textures through it. The converter writes **16-bit** displacement PNGs, so decode, edit and encode those in 16-bit.
- To run `makeHeight` with no change to an existing map use: `smoothing 0, fineDetail 0, heightScale 0.5, contrast 1, brightness 0, blackLevel 0, whiteLevel 1, midpoint 0.5, invertHeight false`. Its defaults alter the image.
- Its generators were made for **tiling photos**: blurs wrap around the image edges and ignore UV islands. On a model's texture atlas this can bleed between parts and create seams. See "Generating from a UV atlas" below.

## 5. Programming instructions

### 5.1 Reading and writing material data
**Patch the original file. Never re-export through three.js**, which can change geometry data.

**GLB** ([glTF 2.0 spec](https://registry.khronos.org/glTF/specs/2.0/glTF-2.0.html)):
- Swap: replace the bytes of the existing image's `bufferView`, then rebuild `bufferView.byteOffset` (4-byte alignment), `buffers[0].byteLength` and chunk lengths. Keep the image's MIME type and file name.
- Add: append a new `bufferView`, `images`, `textures` and `samplers` entry, then link it in the material (`baseColorTexture`, `metallicRoughnessTexture` with G = roughness and B = metallic, `normalTexture`, `occlusionTexture` with R, same `texCoord` as the diffuse).
- When a metallic-roughness map is linked, set the factors to `1`.
- Keep alpha mode, double-sided, emissive and unrelated extensions. If a material uses `KHR_materials_unlit` or specular-glossiness, ask before converting, then remove that extension.
- Do not touch `meshes`, `accessors`, `skins` or `animations`. Do not add tangents. Normal maps are +Y.
- Base colour is sRGB; all other maps are linear.

**Binary FBX** ([Blender's format notes](https://code.blender.org/2013/08/fbx-binary-file-format-specification/)):
- Swap: replace `Video > Content` for the existing image node. Keep the file name.
- Add: add `Video` and `Texture` nodes under `Objects`, update `Definitions` counts, and add `OP` connections to the `Material`. Recompute end offsets.
- Do not touch `Geometry`, `Deformer` or animation nodes.
- FBX has no true PBR slots. Check roughness and metallic in Blender, and always export the PNG files too.
- ASCII FBX: make intelligent decision for its inclusion and design any specialised algorithm that can match with opening it, of course you will save as the upgraded binary format on export, so ASCII takes a pre conversion process to binary before proceeding.

**Displacement:** core glTF has no displacement slot. Keep it as a 16-bit PNG and note this in material `extras`.

**Shared images:** several materials may use one image. Show this before replacing.

### 5.2 Packed maps
- ORM and MRS packing: unpack the channels into their separate maps at load time, but keep the original image bytes unchanged until export.
- The influence slider scales the channel toward its neutral value in the preview (for example, metallic toward 0, occlusion toward 1), and is baked only when the user exports a packed map.
- If the user chooses a packed type but has not changed any slider, export the original bytes.

### 5.3 Export and conversion plan
**Default:** export in the same format, with the same structure and names.

Export options:
1. **Same format** (default): GLB to GLB, FBX to FBX.
2. **Textures only:** a folder of PNG files for the changed maps.
3. **Convert GLB to FBX** (later phase): written from the patched data. Warn before export that materials, animation or skinning may be lost or changed. Show a report of anything dropped.
4. **Convert FBX to GLB** (later phase): same warning and report.

Rules for conversion:
- Conversion is a separate action. It never happens automatically.
- The report lists dropped features, changed units or axes, and any unsupported data, and the user can cancel.
- Geometry in a converted file must match the source vertex count, UVs and skin weights. If it does not, cancel the export and show the mismatch.
- Verify converted files in Blender before shipping.

### 5.4 Memory and session
- The loaded model and edits live in memory only.
- Nothing is written to storage, IndexedDB or the network.
- A new session (or a manual "New session" or "Clear memory" action) clears everything. Warn first if there are unsaved changes.
- Before the tab closes, show a browser warning if there are unexported changes.
- The app never auto-saves. The user exports and keeps their own backup.

### 5.5 Generation (later phase)
- Rasterise the mesh UVs into a coverage mask. Read the mesh only.
- Filter inside each island only, then pad borders outward by 8 to 16 px.
- Replace `periodicBoxBlur` wrapping with mask-aware, clamped sampling for this use.
- Default noise in roughness and metallic to **0**; image-space noise shows seams at island edges.
- Metallic cannot be measured from colour. Default amount 0.
- Painted shadows read as false depth. Offer smoothing and invert, and show a preview before applying.
- Its height preview is only a simulation, so depth shows on a temporary, subdivided preview copy that is never saved.
- Its image pipeline is 8-bit and shrinks images to 2048 by default. Never pass original textures through it; the converter writes 16-bit displacement PNGs, so decode, edit and encode those in 16-bit.

## 6. Acceptance tests
1. Open and save without edits: the file's content is unchanged.
2. Swapping one diffuse changes only that image's bytes and offsets; geometry, skin and animation bytes match the original.
3. Swap via "Replace with AI" (export PNG, external edit, import) keeps size and colour space checks working.
4. A packed ORM or MRS image unpacks correctly, and each influence slider changes only its plug.
5. Exported GLB passes the Khronos glTF Validator. Blender shows the swapped textures.
6. Skinned, animated models still play.
7. Undo and redo restore exact pixels and settings.
8. No network requests. Works from `file://`.
9. Memory: after a new session, nothing from the previous model remains. Closing with unsaved changes shows the warning.
10. Conversion (later): report lists dropped data; geometry check blocks a mismatched export.

## 7. Documents the building agent must produce
- `Quick_Model_Editor_API_Reference.md`: architecture, data model, function index with `file:line` bookmarks, extension points, known limits.
- `Quick_Model_Editor_Agent_Handover.md`: history, current state, to-do, decisions to keep, test steps, and a changelog at the top.
Update both after every block of work.

## 8. Order of work
1. GLB parse, patch, save and round-trip tests.
2. Swap-only workflow: slots, Keep / Swap / Replace with AI, texture-only PNG export.
3. Preview of the loaded mesh with neutral light and matcaps.
4. Packed ORM and MRS types with influence sliders.
5. FBX patching for swap.
6. Optional: seamless-cam PBR generation, bake, displacement depth slider.
7. Optional: GLB and FBX conversion with reports.
Then manual testing and debugging, and ship back for master finishing.
