# Implementation roadmap

Work in this order. Each milestone updates handoff, format matrix, test plan and this roadmap.

## M0 — Native shell / AI Studio preview — `Partial / experimental`
- Adaptive Material 3 dark/light/system/dynamic theme (`UmpTheme.kt`).
- Phone `NavigationBar` and tablet `NavigationRail` (`MainActivity.kt`).
- Settings, preferences, honest milestone status badges, and `onTrimMemory` wiring.
- Remaining: run in Android emulator / AI Studio Android Build preview and physical device.

## M1 — Native browser — `Partial / experimental`
- Directory UI now reads SAF children in 200-entry pages and exposes an explicit Load more action; it no longer eagerly materializes the complete selected folder in one query. Search/sort currently apply to loaded pages; a persistent Room index and whole-tree search remain open.
- Multi-grant SAF persistence, revoked-grant detection, cursor-based `DocumentsContract` paging (`DocumentTreeRepository.kt`).
- Contextual MediaStore queries with API 33+ granular permissions and API 34+ partial visual access (`MediaStoreRepository.kt`).
- Breadcrumbs, search, filter chips, sort, grid/list toggle, multi-select, mkdir, rename, delete (provider-checked), streaming copy and verified move (`FilesScreen.kt`).
- Pure-JVM unit tests (`FileManagerHelpersTest.kt`, `DecoderRegistryTest.kt`).
- Remaining: Room index for very large libraries and emulator/device large-directory stress tests.

## M2 — Images and animated images — `Partial / experimental`
- Sampled decode, EXIF orientation, pan/pinch-zoom/double-tap reset/90° rotation (`AnimatedImagePreview.kt`).
- Lifecycle-aware GIF/WebP `AnimatedImageDrawable` previews (API 28+).
- Bounded `ThumbnailScheduler` with adaptive LRU cache, disk cache, thermal/trim-memory response, and shared video keyframe preview extraction.
- PNG `acTL` APNG chunk detection (`DecoderRegistry.sniffIsApng`).
- Remaining: dedicated APNG multi-frame compositor, native SVG renderer, ICO parser, multipage TIFF adapter, and scroll/memory stress testing.

## M3 — Video/audio — `Partial / experimental`
- Media3 ExoPlayer video and audio screens with speed controls, repeat toggle, lifecycle safety and `ExternalOpenRouter` fallback (`Media3PlayerScreen.kt`).
- Shared low-resolution muted video keyframe previews (no per-tile player).
- Streaming `MediaExtractor` + `MediaCodec` PCM waveform peak/RMS extractor with disk cache and seek scrubbing (`WaveformExtractor.kt`).
- Mandatory `AudioArtworkTile` (cover art + clipped bottom waveform, waveform-only, fallback icon).
- Remaining: media session notification controls and cross-API/physical-device codec matrix verification.

## M4 — Native OpenGL ES scene viewer — `Partial / experimental` (`MeshParsers.cpp` + `LegacyMeshParsers.cpp` host-tested)
- Added a separate native equirectangular panorama screen for manually opening a still image as 360°; the ray-mapped GLES2 viewer uses a unit-quaternion orientation, drag look, pinch/buttons zoom, reset, sampled 4096px decode and lifecycle-bound GL surface. Device/GPU and panorama fixture acceptance remains pending.
- Direct C++20 OpenGL ES 3.0 renderer (`NativeGlRenderer.cpp`): solid opaque black backdrop (`#000000`), double-sided Cook-Torrance PBR with 4 procedural **Studio HDRI** presets + custom Radiance `.hdr`/panoramic upload, ACES filmic tone mapping, toggleable offscreen Color+Depth **DOF** post-process pass (for all 3D models), Clay/Normals/Wireframe modes, grid/axes, orbit/pan/pinch-zoom/turntable, animation play/pause hook, and full GL resource cleanup.
- Zero-dependency C++20 parsers (`MeshParsers.cpp`, `LegacyMeshParsers.cpp`, `TinyInflate.cpp`) with content sniffing & two-stage **Fast Geometry → Full Load** support: STL (bin/ASCII), OBJ+MTL, PLY (ASCII), GLB/glTF 2.0 (embedded BIN), BVH, **DAE**, **FBX (bin w/ zlib inflate + ASCII)**, **DirectX `.x` (txt/bin)**, **3DS**, and **LWO (`LWO2`/`LWOB`)** — verified with `g++ -std=c++20 -Wall -Wextra` including `Trees.glb`.
- `Native3DPreview.kt`: mesh-first Fast Geometry open + dedicated **Full Load / Reload** action, independent MTL and Texture pickers, missing texture hint, DOF toggle, Studio HDRI cycle + Load HDRI picker.
- Remaining: Android NDK/device runtime tests, optional pinned Assimp adapter for complex skinned/compressed variants, LWS/AMF/USD/USDZ/3DM importers, glTF Draco/KTX2/meshopt decoders, and full skin-weight deformation.

## M5 — Transcode engine — `Partial / experimental`
- Live `CodecCapabilityProbe` scanning encoders & decoders with hardware flags.
- Real `MediaExtractor` + `MediaCodec` + `MediaMuxer` pipeline (`TranscodePipeline.kt`) supporting lossless MP4 remux, audio extraction to M4A, and streaming AAC transcode with cancel cleanup and `MediaExtractor` output validation.
- Tools UI (`ToolsAndSettingsScreens.kt`) using `ACTION_CREATE_DOCUMENT`.
- Remaining: video re-encode transcoding, Room persistent job queue, and physical-device sample output verification.

## M6 — Apache HTTP Server Android port — `Planned / not implemented`
- Fail-closed placeholder retained (`ApacheHttpdController.kt`, `ApacheServerService.kt`); `127.0.0.1` loopback added to `network_security_config.xml`.
- Remaining: cross-compile pinned Apache httpd + APR + APR-util for Android NDK, prove app-UID foreground execution, implement streaming SAF web-root staging and token routing.

## M7 — Optimization and release — `Planned / not implemented`
- Profile CPU/GPU/heap/native heap/battery, TalkBack accessibility pass, large-screen & thermal testing on physical devices.
