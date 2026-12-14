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

## 1.0.1 — Qwen reconstruction
- Assembled the split Qwen source into a single first-party HTML app.
- Repaired logo injection, model error syntax and stereo selection.
- Added 3DS/LWO parsers, the Three.js vendor workflow and agentic documentation.


## 1.2.0-android — 2026-12-14

- Added an Android-specific copy of the media player with local Three.js runtime dependencies.
- Added sandboxed offline HTML preview with relative file resolution and local navigation.
- Added WebToApp folder-bridge support and a native SAF-backed folder bridge for the included Kotlin WebView shell.
- Added native WebView file selection, Android Gradle project, random/stored signing workflow and GitHub Pages publishing workflow.
- Fixed image viewer error handling: .catch(rej) referenced a Promise executor variable outside its scope; it now uses the in-scope reject callback.

- Automated Android CI passed on 2026-12-14: Android HTML JavaScript syntax validation and native debug APK compilation. The signed release workflow and physical-device tests remain pending.
