# Changelog

## 2026-12-27 — Web viewer and Android repairs

- Root player: opening a file no longer raises "this.hide is not a function"; BVH motion now plays; Gaussian splat PLY files render as splats instead of a white square. Standalone rebuilt.
- Android app: the main script failed to parse, so the interface never started. Restored the glTF loading, sidecar resolution and texture-limit code removed by the PLY preview change, restored `debounce`, and fixed two `$$` selectors. Applied the BVH and splat fixes.
- Android host: folder and media work runs off the UI thread, the loopback preview server checks the Host header, and suffix byte ranges are honoured.
- Checked in headless Chromium and with stubbed Kotlin compilation; no Gradle or device run.

## 1.2.7-surface-normal-display — 2026-12-16
- Added a separate Surface normals selector to the desktop/root 3D viewer: Mesh normals (default/imported), Smooth and Flat. This is independent of the existing Textured/Base solid/Wireframe material display.
- Smooth mode generates cached crease-aware vertex normals from triangle adjacency. Optional angle-based creases use a numeric 0.5°–180° threshold; optional preservation of authored normal seams keeps imported split/hard normals. The default Mesh normals mode restores the original geometry and material flat-shading state without rewriting imported normals.
- Flat mode uses flat-shaded materials and the original geometry. Derived smooth geometries are cached per angle/options and disposed when the model is replaced or the viewer closes.
- Android status review: the repository contains a separate Kotlin/WebView application (`Android/native/`), a separate Android web client (`Android/site/index.html`), SAF/MediaStore/ReplayBridge integration, and an APK build workflow. This is implemented source code, not only an AI Studio prompt; CI success still does not replace physical-device acceptance testing. New surface-normal controls have not been ported to Android.
- Mixamo/Rigify/Auto-Rig Pro/Maya/3ds Max/game-rig semantic bone mapping remains staged for the user's sample model. Do not invent a definitive alias map before inspecting the supplied skeleton, namespaces, controller/deform bones, rest hierarchy and animation tracks.


## 1.2.6-root-script-parse-fix — 2026-12-16
- Removed a duplicated `const tag` declaration in the global keydown handler. The duplicate caused a JavaScript parse error that stopped the inline application script from loading; the vendor workflow now checks this alongside the standalone build.

## 1.2.5-standalone-loader-and-media-turntable — 2026-12-16
- Fixed the offline standalone dependency manifest: it now embeds the missing `three.umd.DRACOLoader.js` adapter as well as the Draco decoder assets. GLTFLoader always configures DRACO, so omitting the adapter caused standalone GLB/glTF loading to fail before parsing even when the asset was not Draco-compressed.
- Added a workflow assertion for the embedded DRACOLoader adapter and updated the standalone vendor-block count from 13 to 14.
- Added a media turntable toggle and speed control to image and video player options. Rotation is independent of playback, retains zoom, and resets when media is changed; the 3D model viewer's existing turntable remains in place.

## 1.2.4-root-control-audit — 2026-12-16
- Completed full static and runtime control/button outcome audit across `Universal-Media-Player.html` and rebuilt `Universal-Media-Player-Standalone.html` via `tools/build_standalone.py`.
- Added missing `debounce(fn, ms)` utility in the root app so `wireGlobalEvents()` and `boot()` register all home, browser, topbar, keyboard, and drag-and-drop listeners without crashing.
- Fixed `Fullscreen.toggle` and `Dialogs.stereo` callback `this`-binding on `#btnFullscreen` / `#btnStereo`, `Viewers.pano` `zoomBy`/`resetCamera` (`this.setFov`), `Dialogs.stereo()` multi-pill toggling, `Dialogs.newPlaylist()` `_afterPlaylist` callback completion, `Dialogs.diagnostics()` `maxTex` readout and async Clipboard copy fallback, and `el()`/`updateCardDom()` thumbnail DOM attribute updates.
- Improved viewer controls and cleanup: added `Viewers.model.ctx.togglePlay()` for Spacebar animation play/pause, preserved all PBR maps and alpha-mode state across `setShading` transitions, reset `#modelCameraSelect` on camera reset, toggled `#sidePanel` on repeated `#btnInfo`/model-info presses, reset reused `<video>` muted state across files, and ensured timeout/listener cleanup when switching or cancelling loads.
- Added `syncCapabilityControls()` and explicit `:disabled` explanations for unsupported browser capabilities (Fullscreen API, folder picker / iframe DirectoryPicker, WebGL 360° mode, gyroscope, single-item prev/next, empty library/recents, active playlist save, and missing skeletons).
- Added missing `ZOOMOUT`, `VIDEO`, `MODEL3D`, and `REVROTATE` glyph mappings to `tools/embed_icons.py` and re-embedded icons into `Universal-Media-Player.html`.

## 1.2.3-root-viewer-followup — 2026-12-16
- Added root model bone presentation options for model-only, octahedral skeleton overlay and skeleton-only views; selector is disabled for models without detected bones.
- Expanded model info with per-material type, alpha mode/opacity, texture-map slots and glTF extension diagnostics.
- Added warnings when required KTX2/Basis or Meshopt decoders are missing from the current pinned Three.js r149 viewer.
- Recorded two additional user-requested skeleton presentation styles as a TODO; their design remains intentionally unspecified.
- Expanded the AI Studio handoff to preserve these root changes and require a complete runtime button audit before porting them to Android.


## 1.2.2-media-viewer — 2026-12-15
- Repaired incremental multi-pointer pinch handling and pointer-release tracking in root and Android viewers; 3D camera input now uses its native OrbitControls path without duplicate wheel/pinch zoom.
- Added Three.js r149 DRACOLoader and matching decoder assets to the source vendor build, standalone embedding, and Android runtime sync.
- Improved model material normalization to retain supported PBR texture slots and multi-material slot order, with documented fallbacks for unsupported material models.
- Added animated octahedral bone links and leaf markers for detected skeletons. This is a visual skeleton overlay, not cross-rig retargeting.
- Corrected the native Android mixed-file chooser so model and HTML extensions are not narrowed to an image-only MIME selection.
- Made eligible selected files await bounded temporary cache storage before preview; native URI and large direct-preview entries bypass duplicate web caching.
- Android debug build and vendor/standalone generation workflows passed for commit 113d20ec8db678fc2a95e02692cc9c37c7875c68; physical-device tests remain pending.


## 1.1.0 — 2026-12-14
- Fixed browser/library scroll containers with constrained flex sizing and touch-safe vertical scrolling.
- Added FBX and BVH loaders and integrated FBX/glTF animation clips plus BVH skeleton/motion preview.
- Added animation clip selection, playback, timeline seek and speed control.
- Added turntable rotation speed, direction and reset controls.
- Added presentation from cameras embedded in imported model scenes.
- Improved GLB/glTF/3D material fallback to preserve base colour and available textures for unsupported shader materials.
- Improved model auto-centering, bounding-sphere camera framing and geometry-less skeleton framing.
- Replaced placeholder icon glyphs with the MIT Bootstrap Icons font embedded in CSS.
- Added a Base64-inert vendor-block standalone HTML build and CI validation.
- Added session-scoped temporary IndexedDB gallery caching (`TempGalleryStore`) to the root builds (`Universal-Media-Player.html` and rebuilt `Universal-Media-Player-Standalone.html`), prompting before restore on load, replacing old cached files when Open triggers a new batch, and directly previewing files larger than 64 MB without caching.

## 1.0.1 — Qwen reconstruction
- Assembled the split Qwen source into a single first-party HTML app.
- Repaired logo injection, model error syntax and stereo selection.
- Added 3DS/LWO parsers, the Three.js vendor workflow and agentic documentation.


## 1.2.0-android — 2026-12-14

- Added an Android-specific copy of the media player with local Three.js runtime dependencies.
- Added sandboxed offline HTML preview with relative file resolution (`src`, `href`, `srcset`, CSS `url()`) and local navigation, plus lower-third HTML viewer controls.
- Added WebToApp folder-bridge support and a native SAF-backed read-only folder bridge for the included Kotlin WebView shell, with improved directory picker cancellation and bridge fallback handling.
- Added touch safe-area inset padding, 40px+ mobile touch targets, and a double-boot guard in `Android/site/index.html`.
- Added Replay adaptive, monochrome themed, and 24dp notification vector drawables, 512px preview PNG, mipmap PNG densities, master SVGs, and icon mapping documentation (`Android/icons/`).
- Added `Android/LOCAL_HTTP_ORIGIN_DESIGN.md` detailing a loopback HTTP origin option for dynamic fetch/XHR, ES modules, WASM, and service workers without relaxing the default HTML sandbox.
- Added native WebView file selection, Android Gradle project, random/stored signing workflow and GitHub Pages publishing workflow.
- Fixed image viewer error handling: .catch(rej) referenced a Promise executor variable outside its scope; it now uses the in-scope reject callback.

- Local HTML/JS syntax validation (`Android/site/index.html` via Node.js) and static asset generation passed on 2026-12-14. Native Gradle APK compilation (requires GitHub Actions / Android SDK), signed release dispatch, WebToApp/web2apk tests, and physical-device tests remain pending.

## 1.2.1-android — 2026-12-14

- Synced the latest desktop gallery session cache, replace/append picker behavior, centered image fit, video sizing and 360° opt-in controls into the Android web app.
- Preserved the Android-specific folder bridge and the newly generated Replay icon assets.
- Added a native isolated virtual HTTPS origin for SAF-backed HTML preview using WebViewAssetLoader interception; local page links, module assets and same-origin fetches resolve without starting an HTTP server.
- Tightened SAF to persisted read-only grants and disabled WebView direct content/file access; no broad storage-management or write permission is requested.
