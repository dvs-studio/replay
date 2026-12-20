# Implementation roadmap

Work in this order. Each milestone updates handoff, format matrix, test plan and this roadmap.

## M0 — Native shell / AI Studio preview
- Import/sync nested Gradle project using Android mode.
- Set UMP Pro as active right-hand preview.
- Fix base Gradle, Kotlin, NDK, CMake and CI issues.
- Finish adaptive dashboard, settings and app information.

Exit: debug APK builds/runs, native Compose dashboard previews, SAF folder picker works. No HTML/WebView app shell.

## M1 — Native browser
- SAF tree grants, cursor-based enumeration, paging, breadcrumbs, search and favorites.
- MediaStore image/video/audio collections with contextual permission prompts.
- Multi-select, copy/move/rename/delete capability checks, share, open-with and metadata.
- Room index, URI identity, provider errors.

Exit: large directory/provider tests; no broad all-files permission.

## M2 — Images and animated images
- Still decode, sampling, EXIF, pan/zoom/rotation.
- GIF and WebP animations.
- APNG dedicated decoder; SVG, TIFF, ICO adapters.
- Animated tile scheduler, visibility lifecycle, cancellation.

Exit: fixtures + memory stress + scroll/lifecycle tests.

## M3 — Video/audio
- Media3 playback and media session.
- Shared low-resolution video thumbnail scheduler.
- Audio tag and cover-art extraction.
- Streaming waveform extraction, progressive peaks, cache, seek and album-art/waveform tiles.

Exit: container/codec matrix across Android API 26, 33 and 36 and physical device. Unsupported codecs have external fallback.

## M4 — Native OpenGL ES scene viewer
- EGL/GLES runtime probe and fallbacks.
- Normalized scene graph and parser adapters.
- GLB/glTF, OBJ/MTL, STL, PLY, FBX, BVH, 3DS, LWO/LWS, DAE and AMF.
- PBR materials, external texture picker, animation/skeleton, camera, wireframe and normal modes.
- USD/USDZ and 3DM separate optional milestones.

Exit: asset fixture pack, material/animation tests, repeated open/close GPU leak test and physical device tests.

## M5 — Transcode engine
- Codec capabilities, native MediaCodec pipeline, MediaExtractor input, MediaMuxer output.
- Progress/cancel, error detail, output permissions and validation.

Exit: real input/output sample tests, not UI-only.

## M6 — Apache HTTP Server Android port
- Build verified httpd + APR + APR-util + needed dependencies for ABI.
- Prove it launches as app UID in foreground and binds only loopback.
- Implement secure web-root staging, token routing, browser launch and Stop lifecycle.
- Validate nested CSS/JS/image/font/WASM assets from external browser.

Exit: CI packages actual Apache native runtime; physical device test proves Apache, not a substitute, serves the site.

## M7 — Optimization and release
- Instrument CPU, GPU, heap/native heap and battery.
- Profile very large files/folders, animations and model geometry.
- Adaptive cache, progressive loading, cancellation, thermal/memory events.
- Accessibility, TalkBack, large screen, landscape and dark/light themes.

Exit: no blocking UI operations, no unbounded per-file decoder, native leaks or false support labels.
