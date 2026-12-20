# Native architecture

## Platform and build baseline

- Kotlin for app, file browser, permissions, lifecycle and orchestration.
- Jetpack Compose / Material 3 for touch-first adaptive UI.
- C++20 / NDK / CMake for direct OpenGL ES rendering and measured native hotspots.
- compileSdk 36, targetSdk 36, minSdk 26.
- AGP 9.5.0, Gradle 9.6.0, JDK17, NDK30.0.16248370, CMake3.22.1.
- Compose BOM2026.12.00, Activity Compose1.13.0, Lifecycle2.11.1, Media3 1.11.1.
- AGP9 has built-in Kotlin support: do not also apply org.jetbrains.kotlin.android. Compose compiler plugin must align with the selected built-in Kotlin version.

## Layers

### UI
Native Compose dashboard, browser, selection toolbar, information panels, settings, playback controls, queue and dialogs. No media decode, filesystem recursion or GL calls in composable bodies.

### Storage
A repository layer stores content URI/tree URI, MIME, size, modified time and provider flags. SAF grants are persisted. MediaStore is queried only after contextual permissions. DocumentsProvider capabilities govern file operations.

### Media
Media3 playback, MediaCodec capability probe, video frame extraction, streaming waveform decode, image adapters, animation scheduling and decoder registry.

### Native renderer
C++ owns EGL/GLES renderer, mesh buffers, index buffers, shaders, textures, materials, lights, camera and draw calls. Kotlin owns UI/camera gestures and sends commands through JNI. Import adapters produce a normalized scene data model. GL resources are created/destroyed only with the correct GL context current.

### Encoder
MediaExtractor + MediaCodec + MediaMuxer pipeline with a Room job record, bounded buffers, progress/cancel and output validation.

### Apache server
User-started service that runs verified httpd only after its NDK binary is packaged. Stage selected SAF site into app-private cache, start Apache on loopback, use token routing and a visible Stop notification.

## Threading

- Compose/main thread: UI only.
- IO dispatcher: SAF queries, metadata, copies and staging.
- Bounded worker executor: image/video/audio thumbnail and import preprocessing.
- GL thread: GLES calls and GPU allocations/releases.
- MediaCodec callbacks: handle asynchronous input/output with timestamp and EOS discipline.

Never keep native references, ANativeWindow, codec, file descriptors or GL objects beyond a clearly owned lifecycle. Handle surface loss and context recreation.

## Persistent data

Room for browser index, thumbnail metadata, waveform envelopes and encoder jobs. DataStore for settings. Binary thumbnails are in app cache, not Room blobs or the user's source folders.

## “No upper RAM limit” interpretation

Do not impose artificial low fixed caps on file size, duration or mesh count. Use streaming and progressive data paths and adapt cache/concurrency to memory class, current memory pressure, GPU capabilities and thermal state. Android can still terminate a process; graceful failure/retry is mandatory.

## AI Studio

The Compose dashboard must start in Android Studio/AI Studio preview without needing physical hardware. A GLES capability screen must show actual device capabilities or a graceful fallback rather than a blank preview.
