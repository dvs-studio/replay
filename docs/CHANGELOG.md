# Changelog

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


## 1.3.0-android — 2026-12-15

- Replaced the native Android read-only folder grant with persisted SAF read/write grants when the system provider offers them; existing read-only grants are migrated safely.
- Added a native file-manager dialog with folder navigation, preview of supported items, rename, recursive copy and move actions, plus Android Open with and Share chooser handoff for unsupported formats. No standalone Delete command is exposed.
- Added capability-aware DocumentsContract rename/copy/move and bounded stream-copy fallback with recursive destination guards and cleanup of partial copies.
- Added scoped MediaStore discovery for shared images, video and audio (Android 12-and-earlier legacy read permission, Android 13 granular media permissions, Android 14 selected-visual-media support) and an isolated virtual /media/ resource route.
- Changed native SAF folder scanning to create virtual-path gallery entries instead of materializing all selected file contents into memory; the 6,000-item safety cap remains.
- Added configurable unsupported-file handling: ask each time, automatically open externally, or keep in Replay; manual Open with and Share remain available.
- Added a Three.js LoadingManager resolver for SAF-backed models, using relative sidecar URLs and same-folder basename fallback for stale texture paths.
- Updated Android README, native virtual-origin design, agent handoff and device acceptance plan.
- Added the Three.js r149 MTLLoader UMD add-on and OBJ `mtllib` parsing so OBJ material libraries and external texture maps use the same-folder SAF URL resolver.
- CI compilation and physical-device provider tests remain required; MediaStore video seeking/range support and provider-specific operations remain device follow-ups.
