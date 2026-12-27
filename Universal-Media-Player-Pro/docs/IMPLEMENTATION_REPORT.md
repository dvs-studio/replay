# Implementation report — previewer and thumbnail upgrade (0.2.0)

Developer: Victory Ukpong. Date: 27 December 2026.

**Read this first.** Nothing here has been compiled by Gradle or run on a device. What was checked: C++ host tests (11/11), the renderer against GLES headers, JVM tests for the pure Kotlin logic, and Kotlin syntax. Compose/Android API type errors can still appear in the first CI build.

## Faults found and repaired

| Fault | Effect | Repair |
| --- | --- | --- |
| Opaque View background on the `GLSurfaceView` | 3D view likely black | Removed |
| Panorama used OpenGL ES 2.0 with repeat wrapping | Non-power-of-two 360° photos black on many GPUs | ES 3.0 context |
| Panorama pitch unclamped | View could flip over the poles | Clamped yaw/pitch quaternion |
| Pan ignored camera rotation; no fit | Wrong pan direction after orbit | Quaternion orbit camera (`cpp/OrbitCamera.h`) |
| One manual texture only | Models showed untextured | Per-material, sidecar and embedded textures |
| glTF node transforms ignored | Parts in wrong places | Node hierarchy applied |
| Points and skeleton lines drawn with wrong size/colour | Point clouds near invisible | Point size in shader; correct colour attribute |
| "Animation" was a wobble | No real playback | Real BVH motion; wobble removed |
| Model lost when app was paused | Default shape reappeared | Re-uploaded on new GL context |

**Gimbal lock** is prevented in the 3D viewer (`OrbitCamera.h`) and the 360° viewer (`media/PanoramaOrientation.kt`): yaw about world up, pitch about the camera's right axis, pitch clamped short of the poles.

## Format status

| Format | Automated | Notes |
| --- | --- | --- |
| PLY ASCII / binary LE / BE | Tested | Point clouds; Gaussian splats shown as coloured points (not true splatting) |
| BVH | Tested | Skeleton and motion playback |
| GLB / glTF | Transform + data-URI test | External `.bin` and textures from the same folder. First buffer only. No Draco, meshopt, KTX2, skinning or keyframe animation |
| STL, OBJ+MTL, X, DAE, FBX, 3DS, LWO | One-triangle smoke test | Real files with materials and rigs need device checking; no skeletal or keyframe playback |
| USD, USDZ, 3DM, AMF, LWS | None | External app |

## Features

| Area | State |
| --- | --- |
| Device file browser | All-files access requested in the app; volumes, copy, move, rename, delete, new folder, share, multi-select, progress line and stop. Never overwrites; links not followed |
| Storage Access Framework browser | Kept, under "Shared folders" |
| 360° / 180° photo and video | On request only; mono, top/bottom and side-by-side (first eye); fullscreen; video seek |
| HTML / MHTML previewer | Folder-limited local origin, offline by default, address bar, device templates, custom sizes, rotate, multi-view, saved addresses with `{q}` templates |
| Thumbnails | Shared decode per key, newest first, real cancellation, 96 MB disk cache, transparency kept, software-rendered 3D thumbnails (files up to 24 MB) |

## Known limitations

- System partitions and other apps' private folders stay closed without root; `Android/data` is blocked by Android itself.
- "Multi-view" panes navigate independently after you tap a link inside one of them.
- Cleartext `http` sites are blocked except localhost.
- MHTML rendering depends on the device's System WebView.
- A copy or move continues while you use the app, but not if Android closes the app (no foreground service).
- Selection, search text and scroll position are not kept after opening a file.
- Compressed 360° sources larger than the GPU supports are downscaled to 4096 px (photos).

## Device checks still needed

1. Each 3D format with a real textured file; orbit, pan, pinch, Fit, Reset; pause and resume.
2. A 4000×2000 photo and a 4K video in the 360° viewer, including 180° and stereo.
3. All-files permission on Android 11+, and on Android 10 or older; copy and delete on an SD card.
4. A local HTML project with scripts and sub-pages, one `.mhtml` file, and multi-view.
5. A folder of several hundred mixed files while scrolling quickly.
