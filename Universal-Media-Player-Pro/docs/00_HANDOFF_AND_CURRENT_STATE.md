# Handoff and current state

**Updated:** 20 December 2026  
**Product:** Universal Media Player Pro  
**Developer:** Victory Ukpong  
**Gradle root:** Universal-Media-Player-Pro/

## 29 December 2026 preview engine redevelopment update

- **GLB / glTF 2.0 PBR Engine (`preview/engine/`):** Added **Google Filament `1.82.0`** (Apache 2.0; `filament-android`, `gltfio-android`, `filament-utils-android`) behind `ModelPreviewEngine` with rollback switches to **Fast (GLES)** and **Web Preview** (`FullModelPreview`). Keeps opaque black backdrop (`#000000`), full animation playback (clip selector, play/pause, seek, speed), shadows off by default with toggle, dynamic resolution, unsupported extension reporting, and two bone styles: **Thin Line** hairline borderline and **Bendy** smooth rounded-square curved sections along joint hints (supported in both Filament overlay and native C++ GLES).
- **Native GLES & JNI (`NativeGlRenderer.cpp`, `NativeRenderer.kt`, `SceneTypes.h`, `Native3DPreview.kt`):** Restored missing `nativeRenderThumbnail` JNI export and missing `SceneTypes.h` fields (`alphaMode`, `alphaCutoff`, `embeddedImage`, `isPointCloud`, `lineFrames`, `frameTime`); added PLY point-cloud `GL_POINTS` rendering + `Point size` slider, `nativeSetBoneStyle` with procedural Catmull-Rom bendy bones, and `ReplayGlSurfaceView` lifecycle pause/resume. Fixed `FullModelPreview.kt` MIME mapping for glTF sidecar assets.
- **PLY Parser (`MeshParsers.cpp`):** Rebuilt `parsePly` for zero-copy streaming (`std::string_view`, `std::from_chars`), precompiled `PlyScalarType`/`PlyPropRole` enums, custom zero-alloc ASCII scanner, direct binary scalar reads, reusable flat face buffer (no `vector<vector<uint32_t>>`), inline Gaussian splat filtering, and optional fast-preview LOD decimation above 500k triangles. Host `g++ -O2` benchmark (100k verts + 100k tris): **ASCII `209.6 ms → 25.0 ms` (8.4× faster)**, **Binary `335.2 ms → 16.8 ms` (20.0× faster)**.
- **Image, Video & Panorama Previews (`media/`):** Added `DecoderRegistry.sniffIsAnimatedWebp` so static WebP renders full-res up to `4096px` instead of `720px`; added lifecycle pause/resume and IO-thread fallback decode to `AnimatedImagePreview`; switched to platform `android.media.ExifInterface`; fixed `Media3PlayerScreen` (`androidx.lifecycle.compose.LocalLifecycleOwner`, pause on `ON_PAUSE`, `clearVideoSurface`, URI-keyed speed/repeat, `keepScreenOn`); added EXIF rotation and detached upload guard to `NativePanoramaViewer`.
- **Live Video Tile Animation (`ThumbnailScheduler.kt`, `MediaTile.kt`):** Checked `clipCache` and disk cache **before** opening `MediaMetadataRetriever`, raised `clipQueue` workers from 1 to `1..3`, switched to `OPTION_CLOSEST_SYNC` with 4-frame progressive emission, made disk writes atomic, fixed EXIF `TRANSPOSE`/`TRANSVERSE` recycling, moved `WaveformExtractor.readCached` off the main thread, capped grid `AnimatedImagePreview` to `256px`, and capped concurrent animated video tiles at 6 with lifecycle pause.
- **Verification note:** `g++ -std=c++20 -O2 -Wall -Wextra` passed **11/11** native parser tests and **25/25** JNI parity checks locally. No local JDK/Gradle/Android SDK is present in this container; full APK compilation/lint/unit tests run in `.github/workflows/build-ump-pro-android.yml` (API 36, AGP `9.5.0`, Kotlin `2.2.10`, Gradle `9.6.0`).

## 27 December 2026 update (supersedes conflicting text below)

See `IMPLEMENTATION_REPORT.md`. Added: device-wide file browser, built-in HTML/MHTML previewer (the only WebView), 360° photo and video, 3D engine repairs, thumbnail queue. Not yet compiled by CI or device-tested.

## Product boundary

A native Android application (Kotlin + Jetpack Compose / Material 3 + C++20/NDK OpenGL ES 3.0), separate from Replay HTML and the existing Replay WebView package. No WebView, Three.js, or HTML UI is bundled inside the app. The only browser feature is the optional user-started Apache HTTP Server (still gated in M6).

## Implemented in this pass (status strictly separated)

- **M0 Native shell & theme** (`Partial / experimental` — awaiting emulator/device test):
  - `ui/theme/UmpTheme.kt`: Dark, Light, System and API 31+ dynamic Material 3 schemes, adaptive `rememberIsExpandedWidth()` helper.
  - `MainActivity.kt`: Adaptive phone `NavigationBar` / tablet `NavigationRail` (≥600dp), `onTrimMemory` forwarding, unified viewer overlay routing.
  - `app/UmpPreferences.kt`: Persisted theme, dynamic color, animated thumbnails toggle, view mode, sort field/order, favorites.
- **M1 SAF + MediaStore browser** (`Partial / experimental` — pure-JVM helpers have unit tests):
  - `storage/DocumentTreeRepository.kt`: Multi-grant SAF persistence, revoked-grant detection, cursor-based `DocumentsContract` child paging, provider capability flags, `createFolder`, `renameDocument`, `deleteDocument`, streaming 64 KB `copyDocumentStreaming`, and verified `moveDocument`.
  - `storage/MediaStoreRepository.kt`: Contextual `IMAGES`/`VIDEO`/`AUDIO` queries obeying API 33+ granular permissions and API 34+ `READ_MEDIA_VISUAL_USER_SELECTED` partial grants.
  - `storage/FileManagerHelpers.kt`: Pure-JVM filtering, sorting, filename validation, exact/basename sidecar matching with ambiguity detection, byte/duration formatting (`FileManagerHelpersTest.kt`).
  - `ui/screens/FilesScreen.kt` & `ui/screens/MediaLibraryScreens.kt`: Full native browsing UI.
- **M2 Images & animated previews** (`Partial / experimental`):
  - `media/DecoderRegistry.kt`: Single registry covering Replay's full format inventory; `.mtl` excluded from gallery; PNG `acTL` APNG magic-byte sniffer (`DecoderRegistryTest.kt`).
  - `media/ThumbnailScheduler.kt`: Shared bounded worker pool, adaptive heap-sized LRU memory cache, disk JPEG cache, thermal-pressure fallback, `onTrimMemory` eviction, and shared `MediaMetadataRetriever` low-res video keyframe sequence generator (no per-tile ExoPlayer).
  - `media/AnimatedImagePreview.kt`: Lifecycle-aware `AnimatedImageDrawable` preview (GIF/WebP API 28+), centered pan/pinch-zoom/rotate `NativeImageViewerScreen`, and bounded `NativeTextViewerScreen`.
- **M3 Video / Audio & streaming waveforms** (`Partial / experimental`):
  - `media/WaveformExtractor.kt` & `AudioMetadataExtractor.kt`: Windowed `MediaExtractor` + `MediaCodec` streaming PCM peak/RMS extractor with disk cache and cancellation.
  - `media/WaveformPreview.kt`: Seekable waveform scrubber + `AudioArtworkTile` (cover art with clipped bottom waveform, waveform-only fallback, generic icon fallback).
  - `media/Media3PlayerScreen.kt`: Native Media3 ExoPlayer video and audio screens with speed controls, repeat toggle, lifecycle pause/release, and `ExternalOpenRouter` fallback on codec errors.
- **M4 Native C++20 OpenGL ES 3.0 3D engine**:
  - Added `media/NativePanoramaViewer.kt`: a separate native GLES2 equirectangular 360° photo viewer with sampled image decode, drag rotation, pinch/toolbar zoom, reset and quaternion camera orientation (no Euler polar-axis gimbal lock). Manual device/image fixture testing remains outstanding.
  - `app/src/main/cpp/MeshParsers.h/.cpp` + `LegacyMeshParsers.h/.cpp` + `TinyInflate.h/.cpp` (`Implemented + automated tested` on host via `g++ -std=c++20 -Wall -Wextra`, incl. `Trees.glb` regression): Zero-dependency content-sniffed parsers for **STL (bin/ASCII)**, **OBJ+MTL**, **PLY (ASCII)**, **GLB/glTF 2.0 (embedded BIN)**, **BVH**, **DAE (Collada XML)**, **FBX (Binary v7100+ w/ zlib inflate + ASCII)**, **DirectX `.x` (Text & Binary; honest MSZip `tzip`/`bzip` rejection)**, **3DS (chunk tree)**, **LWO (`LWO2` + legacy `LWOB`)**, and **Radiance `.hdr` RGBE**. All support two-stage **Fast Geometry → Full Load** parsing.
  - `app/src/main/cpp/NativeGlRenderer.cpp` (`Partial / experimental` — 22/22 JNI name & arity parity verified; awaiting Android NDK/device test): Solid opaque pure black backdrop (`#000000`, alpha `1.0`), double-sided rendering, Cook-Torrance PBR with 4 procedural **Studio HDRI** presets + custom `.hdr`/panoramic image upload, ACES filmic tone mapping, toggleable offscreen Color+Depth **DOF** post-process pass (for all 3D models), animation playback clock, skeleton bone lines, Wireframe/Clay/Normals modes, and full GL resource cleanup.
  - `graphics/Native3DPreview.kt` & `ReplayGlSurfaceView.kt`: `PixelFormat.OPAQUE` + opaque `RGB_888` EGL config, mesh-first **Fast Geometry** open + dedicated **Full Load / Reload** button, non-blocking missing external texture hints + independent Texture picker, **DOF** toggle, **Studio HDRI** preset cycle + **Load HDRI** picker, and animation play/pause chip.
- **M5 Native codec probe & transcoder** (`Partial / experimental`):
  - `media/CodecCapabilityProbe.kt`: Scans encoders & decoders with hardware-acceleration flags.
  - `media/TranscodePipeline.kt`: Real `MediaExtractor` + `MediaCodec` + `MediaMuxer` lossless MP4 remux, audio-to-M4A extract, and streaming AAC transcode with cancel cleanup, progress callbacks marshaled to main thread, and post-write `MediaExtractor` track validation.
  - `ui/screens/ToolsAndSettingsScreens.kt`: Live codec inspector, Transcoder UI using `ACTION_CREATE_DOCUMENT`, Settings/About screen.
- **M6 Apache HTTP Server** (`Planned / not implemented`):
  - Remains intentionally fail-closed in `ApacheHttpdController.kt` and `ApacheServerService.kt` until httpd + APR + APR-util are cross-compiled for Android NDK. `network_security_config.xml` now permits `127.0.0.1` alongside `localhost`.

## Verification boundary (honest report)

- **Host-verified here**: C++20 `MeshParsers.cpp` + `LegacyMeshParsers.cpp` + `TinyInflate.cpp` unit tests (zero warnings under `-Wall -Wextra`, including `Trees.glb` regression, DAE/FBX bin+ASCII/X txt+bin/3DS/LWO2+LWOB/HDR, magic-byte sniffing, and truncated input safety), XML validation, manifest permission audit, 22/22 JNI symbol & arity alignment, zero WebView/Three.js code boundary check, Kotlin/C++ brace balance.
- **Not run locally (no Android SDK / JDK / Gradle in container)**: `gradle testDebugUnitTest lintDebug assembleDebug assembleRelease` and NDK `CMake` compilation run in `.github/workflows/build-ump-pro-android.yml`.
- **Not yet run**: Emulator visual preview check and physical-device runtime tests.

## Still planned / not implemented

- Dedicated multi-frame APNG compositor, native SVG vector renderer, ICO parser, multipage TIFF decoder.
- Optional pinned Assimp adapter (for proprietary compressed FBX 6.x deformers / MSZip `.x`), LWS, AMF, USD/USDZ, 3DM; glTF Draco/KTX2/meshopt NDK decoders; embedded glTF/FBX texture decode & full skin-weight bone deformation.
- Video re-encode transcoding (remux/audio-extract/AAC-transcode are implemented; full H.264/HEVC video re-encode job remains future work).
- Real Apache httpd + APR + APR-util Android NDK build and staging service.


## CI repair verification — 22 December 2026

- **AndroidX / API compatibility:** CI is pinned to the stable API 36 SDK. The UMP Pro Compose BOM is pinned to `2026.04.01`, Core KTX to `1.17.0`, and Lifecycle runtime / ViewModel Compose to `2.10.0` to avoid pulling platform requirements newer than the installed API 36 SDK.
- **Animated image threading:** `AnimatedImagePreview.kt` now decodes `ImageDecoder` drawables on `Dispatchers.IO` within a source-keyed `LaunchedEffect`. `ImageView` mutation occurs in the `AndroidView` update callback, animation drawables are stopped when released, and the static URI fallback is attempted once per source rather than on each recomposition.
- **CI result:** GitHub Actions run [#15](https://github.com/dvs-studio/replay/actions/runs/50956029949), run ID `50956029949`, completed successfully on `fa20466adb54546a24a722749cf9945f43a2f742`. Native validation, tests and lint passed; the Release APK was zip-aligned, signed, verified with apksigner and uploaded as `Universal-Media-Player-Pro-random-signed`.
- The signing material was temporary to that workflow run and was removed by the cleanup step. The APK artifact expires **5 January 2027**. Each run receives a fresh random signing identity, so a later build will not be update-compatible with this build; uninstall the previous random-signed build before installing a different run if Android reports a signature conflict.
- Emulator and physical-device UI / decoder / OpenGL runtime acceptance remains outstanding. A successful CI build is not a substitute for device testing.
