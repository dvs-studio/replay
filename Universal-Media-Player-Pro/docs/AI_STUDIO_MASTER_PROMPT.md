# Master build prompt — Universal Media Player Pro

You are building a complete native Android application named **Universal Media Player Pro**.

**Developer:** Victory Ukpong  
**Repository:** dvs-studio/replay  
**Project directory:** Universal-Media-Player-Pro/  
**Package:** com.victoryukpong.universalmediaplayerpro

This project must be the active Android app in Google AI Studio Build and remain visible in the right-hand visual preview. Do not switch to a web project.

## 1. Product boundary

Build a real Android application, not an HTML clone, website, WebView wrapper, React page, PWA or shell around the existing Replay HTML. Do not copy Universal-Media-Player.html or Universal-Media-Player-Standalone.html into the app. Do not use Three.js or WebGL for its 3D viewer.

Use Kotlin, Jetpack Compose and Material3 for the complete UI and app behavior. Use C++20, Android NDK, CMake, EGL and OpenGL ES for the 3D viewer. Use Android APIs for file access, codecs, thumbnails, file operations, notifications and transcoding. The one deliberate browser feature is user-toggleable Apache HTTP Server that serves a selected HTML project on localhost and launches the external browser.

## 2. Read first

Read these files fully:
1. AGENTS.md
2. docs/00_HANDOFF_AND_CURRENT_STATE.md
3. docs/01_PRODUCT_REQUIREMENTS.md
4. docs/02_NATIVE_ARCHITECTURE.md
5. docs/03_FORMAT_SUPPORT_MATRIX.md
6. docs/04_STORAGE_AND_PERMISSIONS.md
7. docs/05_OPENGL_ES_3D_ENGINE.md
8. docs/06_MEDIA_DECODING_AND_THUMBNAILS.md
9. docs/07_AUDIO_ARTWORK_WAVEFORM.md
10. docs/08_TRANSCODING_ENCODER.md
11. docs/09_APACHE_HTTPD_SERVER.md
12. docs/10_GITHUB_ACTIONS_RANDOM_SIGNING.md
13. docs/11_AI_STUDIO_VISUAL_PANEL.md
14. docs/12_IMPLEMENTATION_ROADMAP.md
15. docs/13_TEST_PLAN.md
16. docs/14_RESEARCH_SOURCES.md

Then inspect the source tree. Do not overwrite or delete the documentation. Update the roadmap, handoff and tests as features are implemented.

## 3. Set active project and visual preview

Import this nested Gradle project from GitHub in AI Studio Build with native Android selected. Project root is Universal-Media-Player-Pro/ (the folder containing settings.gradle.kts). Set this application as the active project and run it so the right-side visual panel shows the UMP Pro native Compose app. Keep this preview selected while implementing.

First preview must show a native Material3 dashboard with Files, Images, Video, Audio, 3D and Tools destinations, working SAF folder selection, Victory Ukpong as developer and honest status labels. It must not show a webpage or Replay HTML. If emulator lacks preferred GLES support, show actual GL capability/fallback and never a blank screen. If importer cannot address nested Gradle projects, export/import this directory independently; do not import desktop HTML.

## 4. Technology policy

Use the starter's pinned Gradle/NDK versions initially. AGP9 has built-in Kotlin; do not apply duplicate kotlin-android plugin. Align Compose compiler plugin with selected Kotlin toolchain. Use Media3 for playback; MediaCodec/MediaExtractor/MediaMuxer for transcoding; direct NDK GLES/EGL for 3D.

Update dependencies only after reading official release notes. Pin everything. Verify checksums/licenses/ABI for native dependencies. No remote script/CDN runtime.

## 5. Native file browser

Implement responsive phone/tablet UI with dark/light theme, grid/list, top bar, bottom navigation/rail, side panel, breadcrumbs, favorites/quick access, search, type filters, sort, multi-select and context actions. File operations include copy, move, rename, delete/trash only when provider supports, share, details and Open with.

Use SAF for user-selected folders/documents. Use MediaStore for shared media after contextual permissions. Page directory queries, virtualize Compose and don't eagerly decode all thumbnails. Handle permission denied/partial grant, revoked URI, cloud provider offline and read-only documents.

For unsupported formats use ACTION_VIEW with original content URI and FLAG_GRANT_READ_URI_PERMISSION. Catch no-handler state and offer clear feedback. Do not request MANAGE_EXTERNAL_STORAGE to simplify implementation.

## 6. Images and animated thumbnails

Support Replay image inventory: JPG/JPEG/JFIF, PNG, GIF, WebP, AVIF, BMP, SVG, ICO, TIFF/TIF and APNG. Use ImageDecoder/BitmapFactory where supported; real APNG decoder where needed; native SVG path renderer (no WebView), TIFF multipage adapter and ICO parser as needed. EXIF, orientation, sampling, pan/zoom/fit/rotate and tiled/progressive large image decode.

GIF/APNG and every video format the app can truly decode must get animated thumbnails. Each preview is muted, cropped to tile, low resolution and limited to visible/near-visible items. Use shared schedulers; never instantiate a whole playback engine per tile. Pause off-screen/background and when thermal/memory pressure rises. Decode/reuse small buffers. A format unsupported by the device gets a static poster/fallback, never a false animation claim.

## 7. Video/audio

Target Replay video inventory: MP4, M4V, WebM, OGG/OGV, MOV, AVI, MKV, WMV, MPG/MPEG, 3GP and WEBA. Use Media3 ExoPlayer and device MediaCodec by default. Probe tracks and codecs. For unsupported combinations select a licensed software path only after review or external fallback. Respect DRM.

Target audio inventory: MP3, WAV, OGG/OGA, AAC, M4A, FLAC, Opus, MIDI and WEBA. Use Media3/platform codecs; MIDI synth adapter if required. Extract tags and embedded cover art.

Audio tile is mandatory:
- With album art: center-cropped cover image + cropped waveform strip over lower edge.
- Without art: waveform preview becomes the primary tile background.
- With neither: distinct fallback tile.

Generate waveform from streaming decoded PCM with compact min/max/peak/RMS envelopes, not full-track RAM arrays. Cache compact multiresolution peaks, render a full seekable waveform and connect scrubbing to playback. Build coarse peaks first for fast preview.

## 8. Native direct OpenGL ES viewer

C++20 + NDK + CMake. Kotlin/Compose owns controls and passes camera/input over JNI. Direct EGL/GLES calls. No Three.js, web canvas, WebGL, JavaScript renderer or HTML page.

Query GL_VERSION, renderer/vendor, extensions and limits. Prefer GLES 3.2, gracefully use 3.1/3.0 and simpler 2.0 path where feasible. Handle context loss, rotation and lifecycle. Do not require 3.2 for all devices.

Create an importer adapter layer producing normalized scene graph data: positions, normals, tangents, UVs, colors, index buffers, groups, material slots, transforms, joints, skin weights and animation clips. Parsing stays off GL thread; GL upload/delete stays on renderer thread. Use Assimp candidate for breadth and dedicated parsers for gaps. Verify license and format coverage. Keep native asset import modular.

Target formats: GLB/glTF, OBJ/MTL, STL, PLY, FBX, BVH, 3DS, LWO/LWS, USDZ/USD, DAE/Collada, AMF and 3DM. Prioritize GLB/glTF, OBJ, STL/PLY, FBX, BVH, 3DS, DAE, LWO/LWS, AMF. USD/USDZ and 3DM can be separately tracked optional adapters. Don't claim a parser works from extension recognition alone.

Controls: orbit/pan/pinch zoom, fit/reset, turntable speed/direction, grid/axes, wireframe, original/smooth/flat/crease-normal modes, PBR/material inspection and animation/skeleton presentation.

Embedded materials/textures always take precedence and must be preserved. OBJ opens geometry first with fallback neutral material. In model info provide two independent actions: choose MTL file; choose one or more textures or a folder. MTL selection must not force a texture-picker dialog. If referenced MTL maps are absent, let user pick textures separately. For any other model with unembedded external textures, provide a texture file/folder action too. Resolve explicit relative reference/path first, then filename; name-pair only at high confidence and show ambiguity. Do not assign arbitrary images to all meshes.

## 9. Own encoder/transcoder

Implement real native job coordinator:
- MediaExtractor identifies tracks.
- Capability probe enumerates decoder/encoder types and profiles.
- MediaCodec consumes/produces bounded asynchronous buffers.
- MediaMuxer creates only supported target containers.
- Job model tracks progress, cancel, retry and cleanup.
- Output through MediaStore or ACTION_CREATE_DOCUMENT.
- Verify output tracks/duration/timestamps, then playback smoke-test.
- Preserve supported metadata and orientation.
- Do not infer encoder support from decoder support. Do not decode full source into RAM. Cancellation closes codecs/descriptors and removes intermediate files.

The app owns orchestration/job UI, not a mythical brand-new codec. Software encoder may be bundled only after license/performance review.

## 10. Toggleable Apache HTTP Server

Include real Apache httpd, not another server under Apache name. Research baseline in docs is httpd2.4.72 + APR1.7.6 + APR-util1.6.6; re-check current security page and signatures before building.

This is a non-standard Android NDK port risk: upstream docs describe Unix-like build. Prove Bionic/APR runtime/MPM and packaged ABI in CI/device testing. If it cannot be ported safely, record blocker; do not fake completion or substitute silently.

Flow:
1. User switches Local Apache Server on.
2. User selects an HTML entry file and the site folder.
3. Copy only that selected tree to app-private staging using streaming writes, preserving relative files.
4. Start Apache under app UID on 127.0.0.1 only with available port and 128-bit+ random token in path.
5. Launch external browser with ACTION_VIEW loopback URL.
6. Keep active with persistent notification and Stop action.
7. User toggles off or taps Stop; stop httpd, close socket, remove staging root and clear token.

Only serve selected staged root. GET/HEAD only. Disable indexes, CGI, proxy, WebDAV, SSI, uploads, executable handlers and remote modules. No wildcard CORS. Reject path traversal and hidden/config files. Never bind LAN/0.0.0.0. Use a valid Android foreground service declaration and permission on API34+; specialUse needs subtype property and Play policy review. Stage with fixed-size streaming buffers; never read whole site into RAM.

## 11. RAM and file limits

Interpret “no upper RAM limit” as **no arbitrary product-level file-size, duration or model-vertex cap**. Android process, native heap and GPU have real limits and cannot be disabled. Use descriptor streams, region/tiled decode, chunked mesh/GPU upload, adaptive LRU, bounded worker pools, cancellation, reuse and onTrimMemory/thermal response. Do not refuse valid supported media just because it exceeds arbitrary small cap. Report real resource/device/codec failures.

## 12. Permissions

SAF is main general file-browser permission. Request READ_MEDIA_IMAGES/VIDEO/AUDIO only for activated MediaStore library features. Handle READ_MEDIA_VISUAL_USER_SELECTED API34+ partial grant. READ_EXTERNAL_STORAGE only up to API32 if needed. INTERNET for loopback socket. FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE and POST_NOTIFICATIONS only for active server lifecycle. No MANAGE_EXTERNAL_STORAGE by default. No camera, microphone, contacts or location permission needed.

## 13. CI and random signing

Use only .github/workflows/build-ump-pro-android.yml. Trigger path filters for this directory and workflow plus workflow_dispatch. Build debug/release, unit tests/lint, compile native ABI, generate a one-run random keystore in the runner, zipalign/sign/verify, output SHA256 and certificate fingerprint, upload artifact. Never commit keystore or persist password. Every random-signed APK has a new identity and cannot update previous random-signed build.

## 14. Procedure

Follow docs/12_IMPLEMENTATION_ROADMAP.md in order:
M0 native shell/preview; M1 browser; M2 image/animation; M3 video/audio and waveform; M4 OpenGL/importers; M5 encoder; M6 Apache; M7 optimization/testing.

At every milestone: implement real behavior, build, run tests, update docs, record limits. Do not make a placeholder look complete. Never silently change product from native Android into web app. Never promise unlimited RAM or all-codec support without device/API evidence.
