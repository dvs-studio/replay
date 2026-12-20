# Research sources and technical decisions

Research date: 20 December 2026. Prefer official Android, Google and Apache documentation. Re-check current versions and policy before release.

## Google AI Studio
- Build mode, native Android/Kotlin Compose, GitHub import and live preview: https://ai.google.dev/gemini-api/docs/aistudio-build-mode
- Google Developer Blog, full-stack native Android support in AI Studio (17 November 2026): https://developers.googleblog.com/en/build-full-stack-android-apps-with-gemini-in-google-ai-studio/

## Android graphics / NDK
- OpenGL ES on Android: https://developer.android.com/develop/ui/views/graphics/opengl/about-opengl
- NDK stable APIs / GLES and EGL: https://developer.android.com/ndk/guides/stable_apis
- GLSurfaceView renderer thread and EGL lifecycle: https://developer.android.com/reference/android/opengl/GLSurfaceView
- NDK CMake: https://developer.android.com/ndk/guides/cmake

## File storage and permissions
- ACTION_OPEN_DOCUMENT / ACTION_OPEN_DOCUMENT_TREE and persistable grants: https://developer.android.com/reference/android/content/Intent
- Manifest permission reference incl. READ_MEDIA_VISUAL_USER_SELECTED: https://developer.android.com/reference/android/Manifest.permission
- Shared media storage guide: https://developer.android.com/training/data-storage/shared/media

## Media
- Media3 supported formats: https://developer.android.com/media/media3/exoplayer/supported-formats
- MediaCodec: https://developer.android.com/reference/android/media/MediaCodec
- MediaMuxer: https://developer.android.com/reference/android/media/MediaMuxer
- ImageDecoder: https://developer.android.com/reference/android/graphics/ImageDecoder
- AnimatedImageDrawable: https://developer.android.com/reference/android/graphics/drawable/AnimatedImageDrawable

## Foreground service
- Foreground service types and specialUse requirements: https://developer.android.com/develop/background-work/services/fgs/service-types
- ServiceInfo constants: https://developer.android.com/reference/android/content/pm/ServiceInfo

## Android build baseline
- AGP 9.5.0 compatibility/release notes: https://developer.android.com/build/releases/agp-9-5-0-release-notes
- Built-in Kotlin migration: https://developer.android.com/build/migrate-to-built-in-kotlin
- Compose compiler plugin: https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler
- Compose BOM: https://developer.android.com/develop/ui/compose/bom
- Kotlin release notes: https://kotlinlang.org/docs/releases.html
- Media3 release notes: https://developer.android.com/jetpack/androidx/releases/media3

## Apache HTTP Server
- Apache httpd download and security page: https://httpd.apache.org/download.cgi
- Apache httpd build requirements, APR and APR-util: https://httpd.apache.org/docs/2.4/install.html
- httpd command-line/foreground options: https://httpd.apache.org/docs/2.4/programs/httpd.html
- Listen directive: https://httpd.apache.org/docs/2.4/mod/mpm_common.html
- APR releases: https://apr.apache.org/
- APR source download/signatures: https://apr.apache.org/download.html

## Decisions and caveats

1. GLES 3.2 is not guaranteed by Android OS alone; query the actual GPU and negotiate fallback.
2. Media3 support depends on container and codec/decoder availability; extension is not enough.
3. ImageDecoder documents GIF/WebP animation; APNG requires dedicated decoder verification.
4. SAF provides user-granted document URIs, not plain filesystem paths.
5. Android 14+ foreground services need a type and matching permission. specialUse needs a subtype property and policy review.
6. Apache httpd is documented for Unix-like systems and depends on APR/APR-util; it is not an officially documented Android app target. Android port is a gated engineering milestone.
7. No Android app can allocate unlimited RAM. Product goal is no arbitrary low file/model cap, with streaming/adaptive memory use.

## Version pins used in starter

AGP 9.5.0 / Gradle 9.6.0 / JDK17 / compileSdk36 / targetSdk36 / NDK30.0.16248370 / CMake3.22.1 / Compose BOM2026.12.00 / Media3 1.11.1. These are starting pins. API 37 was not available as a stable SDK platform package in the first CI runner check, so the reproducible baseline uses API 36. Validate compatibility in CI and current official release notes before upgrading.
