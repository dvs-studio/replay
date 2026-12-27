# Agentic Handover — Replay

Repository: dvs-studio/replay  
Branch: main  
Main app: Universal-Media-Player.html  
Standalone app: Universal-Media-Player-Standalone.html

## Architecture contract
The main application is one production HTML file with first-party HTML, CSS and JavaScript embedded. Bootstrap Icons are MIT-licensed and the font/CSS are embedded into the app. The adjacent JS/ folder contains third-party runtime sources/builds only.

The standalone HTML embeds the Three.js runtime and all supported loader wrappers as Base64 text inside inert script blocks. The existing LibLoader injects each block only when needed, avoiding initial WebGL startup. The standalone must not require a sibling JS folder, remote script, remote stylesheet or remote font. The bundle includes `vendor-DRACOLoader` plus the Draco JS/WASM decoder payloads; GLTFLoader calls `setDRACOLoader` unconditionally. The expected vendor block count is 14.

## Viewer features
- Local file/folder selection, library, media browser, recent items and playlists.
- Image viewing: fit, actual-size, zoom, pan and rotate.
- Native browser audio/video, limited to codecs provided by the browser.
- Equirectangular 360/180 image/video viewer.
- Fullscreen review with context-aware lower-third controls.
- Single top-level menu icon, collapsible sections and UI Scale settings.
- Optional stereoscopic preview; it stays off by default.
- 3D model viewer for GLB/glTF, OBJ, STL, PLY, 3DS, LWO and FBX.
- BVH skeleton and motion preview with an animation play/pause control, clip selection, timeline seek and playback-speed selection.
- FBX/glTF animation clips are retained and exposed to the animation player.
- Auto-centering, camera framing, base-material fallback, turntable rotation and embedded-camera presentation.

## Recent repairs and additions
1. Repaired nested scrolling by giving the main home scroller and media grid explicit flex growth, min-height: 0, vertical overflow, touch scrolling and overscroll containment.
2. Added FBXLoader and BVHLoader with official Three.js r149 sources; FBX support bundles its fflate and NURBS helper dependencies.
3. Added a runtime-updated octahedral bone overlay for imported skeletons, with leaf-bone markers; animation clips remain connected to AnimationMixer.
4. Retained GLTF animation clips rather than dropping them when selecting gltf.scene.
5. Added model animation timeline, clip selector, play/pause and speed.
6. Added turntable speed/direction/reset controls.
7. Added a camera selector for cameras found in imported model scenes, with return to the orbit camera.
8. Added material conversion that preserves supported texture slots and multi-material slot order; unsupported legacy/custom materials receive a documented Standard/Physical fallback where possible.
9. Improved model bounds handling and camera-distance framing, including geometry-less BVH skeletons.
10. Replaced custom placeholder glyphs with Bootstrap Icons 1.11.3 MIT icon font; the font and CSS are embedded into the HTML.
11. Added a single-file standalone builder which Base64-embeds Three.js and all required UMD add-ons.

## PLY Gaussian-splat preview — 2026-12-26

The PLY viewer now recognizes 3D Gaussian Splat PLY vertex properties (f_dc_*, scale_*, rot_*, opacity) and renders oriented anisotropic Gaussians rather than approximating each splat as a circular point. The preview derives each splat's 3D covariance from its scale and quaternion, projects the covariance into screen space in the vertex shader, evaluates a Gaussian alpha falloff, and reorders splat instances back-to-front when the view direction changes. Standard PLY triangle meshes and coloured point clouds retain their existing fallback paths. The reusable preview helper is present in the root desktop app, standalone build, and Android web client.

Code commits:
- Desktop: d5046d7f2cdbc970a68a42162535c2342e4ff071
- Standalone: 03626f5f65603148e20fe39f3aac6f5c767bafbf
- Android web client: dba9621f51d97be29087bb211def9f80d292dcd3

Validation is source-level only. Desktop main script and standalone application script compile in the local syntax check; standalone vendor payload blocks are intentionally inert encoded assets and are not parsed as executable source. Android's single script has existing async parsing constraints in the simple syntax harness. Physical-device rendering and representative PLY sample testing remain outstanding. Do not claim device validation until tested.

## Surface normals
The desktop viewer's Surface normals control is independent from the Textured/Base solid/Wireframe display mode. It supports the original imported mesh normals, generated smooth normals, and flat-shaded rendering. Smooth mode optionally uses a numeric crease angle (0.5°–180°) and can preserve imported split-normal discontinuities as hard seams. The preservation option detects authored vertex-normal splits; explicit sharp-edge flags that a file format or importer does not expose as split normals require format-specific support. Generated smooth geometry drops stale tangents so the renderer can derive a tangent basis for the new normals. The original geometry is restored for non-smooth modes; derived smooth geometries are cached and released with their model.

## Future rig-name normalization / Mixamo association
Wait for the user's Mixamo sample before implementing or claiming compatibility. Design the mapping as a semantic skeleton normalizer, not a blind rename: normalize case, namespaces and common prefixes/suffixes; classify likely deform/controller/helper bones; map alias families (Mixamo, Rigify, Auto-Rig Pro, Maya, 3ds Max and game-export conventions) using hierarchy, parent/child topology, rest-pose directions, skinning influence and animation track names; preserve the original bone names and store canonical semantic roles separately. Ambiguous candidates must remain unresolved rather than being forced into the wrong role. Controller/DEF/ORG/MCH-style bones must be considered separately from deform bones. Validate against the supplied sample's skeleton and clips before committing a mapping table.

## Model and animation parser matrix
| Format | Loader | Capability |
|---|---|---|
| GLB / glTF | GLTFLoader | Scene, materials, embedded textures, cameras and animation clips |
| OBJ | OBJLoader | Mesh and basic material fallback |
| STL | STLLoader | Static geometry |
| PLY | PLYLoader | Static geometry and vertex colour |
| 3DS | TDSLoader | Static mesh/material data |
| LWO | LWOLoader + IFFParser | LightWave geometry/material data |
| FBX | FBXLoader | Scene, bones and animation clips |
| BVH | BVHLoader | Skeleton hierarchy and motion clip |

FBX and BVH add-on wrappers are generated from official Three.js r149 modules by JS/three/build-animation-loaders.py. The standalone build embeds the generated wrappers.

## Honest limitations
- Browser media decoder capabilities govern audio/video support.
- External model sidecars are resolved through folder-aware LoadingManagers when the model was opened from an indexed folder; isolated single-file picks may not include every dependency.
- Imported shader extensions that cannot compile are reduced to their base colour/available texture representation; this is a fallback, not full extension rendering.
- The camera selector can preview cameras carried in the parsed scene; it cannot reconstruct camera metadata omitted by a parser.
- Animation tracks play only when the imported file contains usable clip data. The octahedral overlay visualizes detected bones across supported model rigs; it is not yet a retargeting tool for an unrelated model.
- Folder selection, file handles, orientation and fullscreen vary by browser.
- WebXR headset presentation and casting are not claimed as complete.

## Build and maintenance
1. Keep first-party code in the single root application HTML.
2. Keep pinned vendor sources and generated wrappers under JS/.
3. Keep the main and standalone HTML in sync by running the workflow builders; never edit the standalone independently.
4. Update this file, IMPLEMENTATION.md, CODE_BOOKMARKS.md and CHANGELOG.md after material changes.
5. Run the vendor workflow; it downloads upstream sources, builds the classic-script loaders, embeds icon assets, assembles standalone and syntax-checks the HTML/vendor JS.
6. Do not advertise a parser or capability that is missing from both the main and standalone builds.

## Remaining manual tests
- Scroll through long media libraries and menu/dialog panels on touch and desktop.
- Open representative FBX animations and BVH skeleton/motion files.
- Test multiple FBX/glTF animation clips, pause, seek, loop and speed.
- Verify embedded perspective/orthographic cameras and switch back to orbit view.
- Test difficult material files with custom shaders, vertex colours, transparency and base-colour textures.
- Test 3DS, LWO and self-contained GLB sample files.
- Repeat model switches to check resource disposal and memory use.


## Android edition

The Android project is isolated under Android/. Its web client is Android/site/index.html with local runtime dependencies under Android/site/JS/. The root desktop app remains the source reference.

The Android edition adds:
- HTML/HTM/XHTML classification and a dedicated offline page viewer with lower-third controls.
- Relative asset resolution for HTML/CSS/JavaScript/image (`src` and `srcset`)/audio/video assets selected from the same directory.
- Sandboxed HTML preview with CSP that blocks external network access, embedded objects, forms and remote navigations.
- WebToApp folder access through WtaDirectory when its Folder capability is explicitly enabled on System WebView.
- ReplayBridge folder access in the included native Kotlin shell; the bridge is read-only and uses an origin-restricted WebMessageListener.
- Native Android file chooser support through WebChromeClient.onShowFileChooser.
- Adaptive, monochrome themed, and notification icon resources under `Android/native/app/src/main/res/` and `Android/icons/`.
- Image viewer remains the default for image files; 3D model formats route to the existing 3D viewer.

Do not merge the Android clone back into the desktop root. Keep Android/site assets local and in sync with JS/ when vendor dependencies change. The Android HTML viewer is a static offline interpreter, not a local web server: JS module imports, WASM, service workers, runtime fetch/XHR and applications requiring a real origin need WebToApp LOCAL_HTTP or the loopback server designed in `Android/LOCAL_HTTP_ORIGIN_DESIGN.md`.

## Android signing and publishing

- .github/workflows/build-android.yml validates the Android project on pushes/PRs. Its manual dispatch builds and signs a release APK with a fresh random key by default; stored mode requires the documented ANDROID_KEYSTORE_* secrets.
- .github/workflows/publish-android-site.yml publishes Android/site for the devilAPI web2apk URL workflow and browser testing. GitHub Pages must be enabled with GitHub Actions as the source.
- Random-key APKs are not update-compatible with a subsequent random run. Use the stored key for stable updates and back it up securely off-repository.

## Android validation status — 2026-12-15

The Android debug workflow and Three.js vendor/standalone workflow passed for code commit 113d20ec8db678fc2a95e02692cc9c37c7875c68. The vendor workflow regenerated the standalone HTML and copied the pinned Draco loader/decoder into Android/site. These are CI results; physical-device pinch/model/material tests, SAF provider operations, WebToApp, and web2apk are still required. See Android/DEVELOPMENT_PROCEDURE.md and Android/DEVICE_TEST_PLAN.md.


## User test feedback and follow-up — 2026-12-16

Root web app (`Universal-Media-Player.html` and rebuilt `Universal-Media-Player-Standalone.html`) control/button audit and fixes completed:
- Bone presentation selector (`off` / `overlay` / `skeleton`) disabled with explanation when the model has no detected bones.
- Model information includes per-material slot/type, alpha state (`OPAQUE`/`MASK`/`BLEND`), texture-map slot names, glTF generator, and used/required extension diagnostics (including missing `KHR_texture_basisu` / `EXT_meshopt_compression` warnings).
- Repaired boot crash caused by missing `debounce()` helper in `wireGlobalEvents()`, fixed `Fullscreen.toggle` / `Dialogs.stereo` callback bindings, `Viewers.pano` `zoomBy`/`resetCamera` (`this.setFov`), `Dialogs.stereo()` multi-pill toggling, `Dialogs.newPlaylist()` `_afterPlaylist` callback flow, `Dialogs.diagnostics()` `maxTex` and Clipboard fallback, `el()`/`updateCardDom()` thumbnail updates, `Viewers.model` `setShading`/camera reset/Space `togglePlay()`, `#btnInfo` toggle consistency, reused `<video>` muted reset, and viewer load cleanup.
- Added `syncCapabilityControls()` and `:disabled` styling with explanatory titles when Fullscreen API, folder picking, WebGL, DeviceOrientation, multi-item queue navigation, recents/library actions, or skeletons are unavailable.
- Added missing `ZOOMOUT`, `VIDEO`, `MODEL3D`, and `REVROTATE` mappings in `tools/embed_icons.py` and re-embedded icons; regenerated `Universal-Media-Player-Standalone.html` via `tools/build_standalone.py` and passed the `.github/workflows/vendor-three.yml` HTML/JS syntax validator plus DOM runtime audit harness.
- Two further special bone presentation styles remain a user TODO; do not invent designs.

Pending root phases:
1. Optional future root integration of `KTX2Loader`/`MeshoptDecoder`/`RoomEnvironment` into desktop `Universal-Media-Player.html` (already integrated and tested in `Android/site/index.html` for `2.0.0-android`).

## Android 2.0.0 rebuild — 2026-12-16
- Completed full native Kotlin + WebView Android rebuild (`Android/native/` + `Android/site/` + `Android/API_AND_BOOKMARKS.md` + `Android/ANDROID_CONVERSATION_LOG.md`):
  - Native file manager (`MainActivity`) with All Files Access + SAF + MediaStore, Rename/Copy/Move enabled, and `StorageBackend.DELETE_UI_ENABLED = false`.
  - Centered native viewers (`NativeImageActivity`, `NativeMediaActivity`) with opt-in 360° VR WebView handoff (`WebViewerActivity`).
  - Serverless offline HTML scanner (`HtmlAssetScanner`) and `ReplayOriginHandler` (`/root/`, `/files/`, `/media/`).
  - Full Three.js r149 model pipeline in `Android/site/index.html` (`DRACOLoader`, `KTX2Loader`, `MeshoptDecoder`, `RoomEnvironment`, octahedral bone overlay, `debounce()`, `syncCapabilityControls()`, `Dialogs.restoreSession()`).
- CI script checks and DOM harness checks run locally; Gradle APK build and hardware verification run via `.github/workflows/build-android.yml` and physical Android devices.



## Repository boundary — Others/ is a separate system (mandatory user approval)

**Hard exclusion rule for all agents and contributors:** The top-level `Others/` directory is a separate, independent system and is outside the Universal Media Player / Replay project work by default. It currently contains two standalone web applications. Do not treat those applications as UMP Pro modules, dependencies, examples to be merged, or source material for this task.

- Do not open, inspect, read, search within, execute, build, test, edit, rename, move, delete, copy, reorganize, or otherwise touch any file or subdirectory under `Others/` unless the user has first given explicit confirmation for that specific work.
- Do not modify the `Others/` directory itself, its contents, or its internal documentation as part of routine repository audits, PLY work, HTML viewer work, cleanup, refactoring, dependency updates, or agent handoff.
- If a task appears to require information or code from `Others/`, stop before accessing it and ask the user for permission. Do not infer permission from a general request to work on Replay or from permission to update files elsewhere in the repository.
- Work may continue in the rest of the repository, including the root UMP Pro applications, `Android/`, `JS/`, `tools/`, `docs/` and workflows, provided the specific task authorizes those areas.
- The two standalone applications under `Others/` remain independent products. Their status, architecture and implementation must not be changed or conflated with UMP Pro unless the user explicitly authorizes a separate task.
- Every future agent handoff and implementation prompt must repeat this boundary prominently and require a pause plus explicit user confirmation before any access to `Others/`.

This exclusion is persistent and overrides broad instructions such as “audit the whole repository”, “check all projects”, or “update everything”. When in doubt, exclude `Others/` and ask first.

## Current UMP Pro workstream — HTML preview and PLY parity (2026-12-25)

Scope is the UMP Pro project outside `Others/` only. The Android HTML opening path already has a random-port, loopback-only HTTP server serving a selected SAF tree, GET/HEAD, MIME types and single byte ranges; it currently hands the URL to an external browser and does not provide the requested integrated in-app browser toolbar/responsive preview UI. Do not describe the localhost server as wholly unimplemented. The next task is to audit and complete the lightweight integrated WebView experience, including MHTML handling, HTML/HTM-related server-origin interpretation, standard back/forward/reload controls, URL display/navigation, responsive mode, custom device templates, multi-view, and touch pan/zoom/handle controls. Keep this WebView lightweight and isolated from native image/audio/video/360/3D viewers.

PLY work is a separate but concurrent UMP Pro requirement: inspect the PLY-to-GLB converter's previewer algorithm outside `Others/`, identify the reusable PLY parsing/preview behavior, and port/adapt it into the three authorized UMP Pro project targets outside `Others/` (desktop/root app, standalone build, and Android app as applicable). Preserve each target's architecture and generated-build rules; do not copy converter UI wholesale or alter converter behavior unless separately authorized. Validate PLY geometry, vertex colours, normals, binary and ASCII variants, large-file handling, and resource cleanup. Keep the main and generated standalone builds synchronized through their builders.

For this workstream, first audit current source and docs, identify incomplete or contradictory operations, report verified status, then implement only in the authorized paths. Update the relevant handoff/implementation/bookmark/changelog documents after code work and report CI versus physical-device verification honestly.


### Integrated web-preview UI and icon-generation requirements

- The Android native shell must keep UMP Pro as the host application and render local HTML/MHTML previews inside its integrated WebView; do not automatically hand every selected HTML project to an external browser. External-browser opening remains an explicit optional action.
- Provide a compact browser toolbar with Back, Forward, Reload, editable/current URL display and Go/Enter navigation. Controls must reflect WebView navigation state and remain separate from the media viewer's existing lower-third controls.
- Add a Responsive mode toggle with built-in device templates, editable custom width/height templates, orientation switching, and a multi-view layout that can show more than one viewport of the same project. Add clear pan/zoom controls and touch/drag handles for resizing or positioning preview panes. Responsive viewport changes must alter the actual WebView layout/CSS viewport, not merely scale the rendered pixels.
- Support .mhtml and .mht as first-class previewable formats alongside .html, .htm, and .xhtml. Inspect the archive MIME structure and implement safe resource resolution for multipart/related content, preserving embedded images, stylesheets, scripts and CID references where present. Do not assume Android WebView can directly load every MHTML variant; choose and document a tested archive interpretation/serving strategy. Keep original files immutable and keep extracted/session resources scoped to the preview session.
- Google AI Studio implementation prompt must instruct the agent to create a cohesive set of its own generated icons for the new controls and replace temporary text/glyph placeholders with those icons. Icon generation/design and functional implementation should proceed together; do not deliver a static mockup in place of working controls. Keep accessible labels/tooltips and touch targets even when icons are used.
- Keep the implementation lightweight: reuse the existing Android System WebView and existing loopback server where suitable; do not embed a separate full Chromium build or import a complete browser application.

### PLY converter source-of-truth requirement

Before changing any PLY loader, the agent must locate and inspect the PLY-to-GLB converter's previewer implementation only in authorized paths outside Others/. Identify the exact source file and the reusable parsing, geometry, colour, normal, material and preview behavior. If the converter cannot be located without inspecting Others/, stop and ask the user; do not cross the repository boundary. Port the relevant previewer algorithm—not unrelated converter UI or export-only behavior—to the three UMP Pro targets: root desktop source, generated standalone output via the established builder, and Android/site. The standalone must be regenerated from its source and never hand-edited independently.


## Read-only filename discovery note — PLY converter location (2026-12-25)

The user explicitly authorized a limited read-only filename/path lookup in the otherwise excluded top-level Others/ directory. That lookup identified the converter filename as `Others/PLY_to_GLB_Converter.html` (GitHub path: `https://github.com/dvs-studio/replay/blob/main/Others/PLY_to_GLB_Converter.html`). The same top-level listing includes the separate MotionBridge standalone application files, including `Others/MotionBridge_Studio.html` and `Others/MotionBridge Studio - original.html`.

**Scope of authorization actually exercised:** listing the top-level Others/ directory and reading filenames/metadata only. No file contents from Others/ were opened or inspected, and nothing in Others/ was modified. The PLY converter's internal previewer algorithm is therefore not yet audited. Do not fetch, open, search within, copy from, or integrate `Others/PLY_to_GLB_Converter.html` until the user separately confirms that source inspection/integration is permitted. If access is not approved, do not attempt to infer or recreate its algorithm from the filename; ask the user how to proceed.

The two standalone applications under Others/ remain independent systems. The filename discovery does not make them UMP Pro modules or authorize further work on them.

## Handoff correction — audit the full UMP Pro feature set before implementation

The next ChatGPT development conversation is responsible for resuming the broader UMP Pro 3D-preview/system completion work, not merely implementing an HTML viewer. First recover and audit the previous conversation's actual work and current repository state. Do not assume the 3D model previewer, 360-degree panorama/photo player, native file browser, PLY handling, or HTML/MHTML preview are complete. For each feature, classify it as verified complete, partial, missing, broken, or unverified, cite source files and tests, and preserve working implementations. The user has not yet confirmed that the 3D viewer, 360 player, or file browser were fully developed in the prior conversation.

The requested PLY migration source has been located by filename at `Others/PLY_to_GLB_Converter.html`, but its contents remain uninspected pending separate explicit permission. Do not start that source-derived migration until permission is granted. In the meantime, the agent may audit existing PLY loaders in the three UMP Pro targets outside Others/ and report what can be improved independently, without claiming parity with the converter.

## Standalone HTML live-preview link convention

For any standalone HTML file being tested during development, construct its live-preview link by placing the prefix https://htmlpreview.github.io/? directly before the ordinary GitHub blob/main source link. Do not substitute raw.githubusercontent.com, a raw GitHub URL or a download URL as the preview target. Keep the complete link as plain, unformatted text—do not wrap it in Markdown link syntax or code formatting.

Example QME release preview:
https://htmlpreview.github.io/?https://github.com/dvs-studio/replay/blob/main/Others/Quick_Model_Editor.html

For another standalone HTML file, use that file's own exact GitHub repository path after the same prefix. Source and release file links should also be supplied as plain unformatted text when the user asks for direct copy/paste.

The user states that they own both repositories:
https://github.com/dvs-studio/replay
https://github.com/dvs-studio/seamless-cam

### Explicitly scoped QME authorization — 2026-12-27

The user expressly authorized development of Quick Model Editor in dvs-studio/replay/Others/, using dvs-studio/seamless-cam/PBR-HTML/index.html as the PBR source reference. This specific authorization covers the QME canonical source, QME standalone release and directly related QME documents. It does not authorize unrelated MotionBridge or PLY Converter edits and does not change the standing UMP Pro boundary: do not touch Others/ during ordinary UMP Pro work unless the user separately authorizes that task.

## UMP Pro previewer and thumbnail upgrade — 2026-12-27

Details: `Universal-Media-Player-Pro/docs/IMPLEMENTATION_REPORT.md`. Implemented in source; host tests pass; **not yet built with Gradle or run on a device**. First action for the next agent: run the `build-ump-pro-android` workflow and fix any compile or lint errors before adding features.

### Asset requests for Google AI Studio (generate the file, then edit at the marker)

Find each marker by searching the source for its ID. Paths are under `Universal-Media-Player-Pro/app/src/main/`. Keep touch targets of at least 48 dp and keep a text `contentDescription` on every icon.

| ID | Generate | Put the files in | Then edit |
| --- | --- | --- | --- |
| ASSET-UMP-01 | Adaptive launcher icon (foreground, background, monochrome) | `res/mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`, plus their drawables | `AndroidManifest.xml` at the marker: add `android:icon` and `android:roundIcon` |
| ASSET-UMP-02 | Small illustration, "browse your whole device", transparent background, up to 640×480 | `res/drawable-nodpi/ump_device_access.webp` | `java/com/victoryukpong/universalmediaplayerpro/ui/screens/DeviceFilesScreen.kt` at the marker |
| ASSET-UMP-03 | Vector icons: 180°, top/bottom 3D, side-by-side 3D | `res/drawable/ic_pano_180.xml`, `ic_stereo_tb.xml`, `ic_stereo_sbs.xml` | `.../media/NativePanoramaViewer.kt` at the marker (`leadingIcon` of the chips) |
| ASSET-UMP-04 | Vector icons: close, back, forward, reload, rotate device, multi-view, internet on/off | `res/drawable/ic_web_*.xml` | `.../media/WebViewerScreen.kt` at the marker |

Do not replace working controls with mock-ups, and do not add new WebViews outside `media/WebViewerScreen.kt`.
