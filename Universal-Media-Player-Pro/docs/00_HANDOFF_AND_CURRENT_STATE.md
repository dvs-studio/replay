# Handoff and current state

**Research date:** 20 December 2026  
**Product:** Universal Media Player Pro  
**Developer:** Victory Ukpong  
**Gradle root:** Universal-Media-Player-Pro/

## Product boundary

A new native Android application, not an HTML clone and not a WebView player. The UI, browser, media controls, image decoding, file operations, transcoding workflow and 3D viewer are native. The 3D renderer uses direct NDK EGL/OpenGL ES calls. The only browser feature is an optional local Apache HTTP Server that serves a selected HTML project to the external browser.

Existing Replay remains unchanged. This new directory is the source of truth for UMP Pro.

## Starter contents

- Native Gradle Android project skeleton.
- Compose / Material 3 dashboard for AI Studio visual preview.
- SAF tree picker and persisted URI grant starter.
- External ACTION_VIEW fallback router.
- ImageDecoder animation starter for platform-supported GIF/WebP.
- Compose waveform drawing component.
- MediaCodec encoder/decoder capability probe.
- GLSurfaceView → JNI → C++ OpenGL ES clear-screen bootstrap.
- Apache controller/service placeholder that fails closed because Apache has not yet been ported.
- Dedicated build/sign workflow to be added.
- Comprehensive master prompt, architecture, permission, format, rendering, media, encoder and Apache plans.

## Research-derived decisions

- AI Studio Build supports Android-native Kotlin/Compose projects, GitHub import and a live Android preview.
- OpenGL ES 2.0, 3.0, 3.1 and 3.2 availability varies by device; query actual GL_VERSION/renderer and negotiate a supported path.
- GLSurfaceView owns an EGL context and renderer thread; C++ owns GPU objects and draw calls.
- SAF provides user-granted document/tree URIs and persistable permissions. A content URI is not an ordinary filesystem path.
- Media3 support depends on both container and sample codec/device decoder. File extension does not guarantee playback.
- MediaCodec, MediaExtractor and MediaMuxer provide native decode/encode/mux primitives.
- ImageDecoder supports animated GIF and WebP through AnimatedImageDrawable on supported Android versions; APNG requires dedicated verification/decoder.
- Android 14+ foreground services require a declared type and matching permission. specialUse also requires a service-level subtype explanation and may be subject to Play review.
- Apache httpd upstream build documentation describes Unix-like systems and depends on APR/APR-util; an Android NDK port is a separate engineering risk and is not included in this starter.

## Build baseline in this kit

- compileSdk 37, targetSdk 36, minSdk 26.
- AGP 9.5.0, Gradle 9.6.0, JDK 17.
- AGP 9 built-in Kotlin model; Compose compiler plugin version must align with the built-in Kotlin version.
- NDK 30.0.16248370, CMake 3.22.1.
- Media3 1.11.1; Compose BOM 2026.12.00.

Re-check official release notes and CI compatibility before changing pinned versions. These are a baseline rather than a claim of device/API compatibility.

## Not complete

The starter does not yet include every decoder, full scene importers, PBR textures and animation, real APNG decode, production animated video thumbnails, full waveform extraction, a production transcode pipeline or Android Apache httpd binaries. These are explicit milestones. Never mark them complete merely because UI placeholders exist.

## Immediate Google AI Studio task

Import this nested Gradle project in Android Build mode and make UMP Pro the active app in the right-side visual panel. Start with the native Compose dashboard; do not preview Replay HTML.
