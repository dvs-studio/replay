# Universal Media Player Pro

**Developer:** Victory Ukpong  
**Type:** Native Android application (Kotlin + Jetpack Compose + C++/NDK)  
**Gradle root:** Universal-Media-Player-Pro/

This is a new native Android product separate from the existing Replay HTML player and WebView-based Android project. The app UI, file browser, media playback, image decoding, thumbnail scheduler, audio waveform pipeline, file operations, transcoding orchestration and 3D viewer are Android-native. The 3D renderer uses OpenGL ES from C++ through the Android NDK. Do not embed the old HTML player, Three.js, a WebView UI or a JavaScript application as the product.

## Start here

1. Read AGENTS.md.
2. Read docs/00_HANDOFF_AND_CURRENT_STATE.md.
3. Read docs/AI_STUDIO_MASTER_PROMPT.md in full.
4. Read the subsystem documents in docs/.
5. Open Google AI Studio Build, choose Android, import the nested Gradle project and make it the active visual-preview project. See docs/11_AI_STUDIO_VISUAL_PANEL.md.

## Technology

- Kotlin and Jetpack Compose / Material 3 for app UI and orchestration.
- C++20, Android NDK and CMake for the direct EGL/OpenGL ES renderer.
- Media3 ExoPlayer for normal playback.
- MediaCodec, MediaExtractor and MediaMuxer for capability probing and native transcode jobs.
- Storage Access Framework for user-selected folders/documents; MediaStore for shared media after contextual permission grants.
- Apache HTTP Server (httpd) as an optional user-started localhost server for serving a selected HTML project to an external browser. A real Apache runtime is required; do not relabel another HTTP server as Apache.

## Isolation

The dedicated workflow is .github/workflows/build-ump-pro-android.yml. It should trigger only when this project folder or its workflow changes. Do not fold this project into Android/site, the existing desktop HTML files, or the Replay WebView package.

## Memory policy

No arbitrary small file-size or model-vertex cap. Use streaming I/O, SAF descriptors, progressive decoding, paging, tiled images, chunked GPU uploads, adaptive caches and bounded concurrent thumbnails. Android, GPU drivers and devices have real memory limits; “unlimited RAM” cannot be promised or forced. Handle memory pressure gracefully instead of imposing an arbitrary product limit.

## Current status

**Incoming source refresh (28 December 2026):** The Quick Model Editor bundle was applied first, followed by the UMP Pro bundle. The UMP Pro archive's `path.json` specified repository-root target and overwrite enabled; 54 mapped files under `Universal-Media-Player-Pro/` were added or updated. A new Android CI run is required to verify this refreshed source; the earlier passing run does not verify this revision.

**CI verification (22 December 2026):** UMP Pro Android workflow run [#15](https://github.com/dvs-studio/replay/actions/runs/50956029949) passed validation, tests, lint, Release signing and signature verification; its random-signed APK artifact is available from the run page until 5 January 2027. This verifies the current Android source builds, but does not make the product feature-complete or replace emulator/device acceptance.


This is a native starter and specification kit, not a feature-complete universal player. It includes a Compose preview shell, SAF folder grant starter, external-open router, native animated-image preview starter, waveform drawing component, codec capability probe, GLSurfaceView/JNI/OpenGL ES bootstrap, and a fail-closed Apache integration placeholder. Full media importers, PBR rendering, APNG, complete waveform extraction, full transcode, and Apache's Android port remain roadmap work. Do not mark planned features complete without implementation and test evidence.

## Viewers

- **3D:** models open in the native C++ fast preview. **Full preview** runs the bundled offline
  Three.js engine (`tools/model-viewer`) for animation clips (skinned and morph-target), textures
  including specular-glossiness materials, and FBX. Draco and KTX2 compressed glTF are not decoded.
- **HTML / MHTML:** opens as a plain full-screen web view. **Tools** shows the address bar, saved
  pages and the optional device templates. Local pages stay offline until you allow the internet.
  **Browser** serves the open page to another browser on the same device at
  `http://localhost:8080/...` (Android does not allow port 80) until you close the page or tap Stop.
  That browser uses its own internet access.

## File tools
- Sort, grid/list and tile size are remembered per folder.
- Batch rename (prefix, midfix, suffix, eraser, numbering) with preview and undo; trial extensions with Keep/Undo.
- Move selected items into a new folder; compress to ZIP with presets and progress; look inside ZIPs.
- No delete and no unzip, by design.
- Other apps can "Open with" or Share media, 3D, HTML/MHTML and ZIP files into the app.
- Video tiles play a short clip; length and frame rate are in Settings.

