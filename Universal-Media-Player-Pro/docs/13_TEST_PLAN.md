# Test plan and acceptance

## Build and static checks

- Clean Gradle sync and debug/release build.
- Kotlin unit tests, Android lint, manifest permission review.
- CMake builds each configured ABI.
- APK alignment/signature and native ABI inspection.
- Apache native build checks remain separate.

## AI Studio preview

- Android platform selected.
- Right-side visual panel displays native UMP Pro Compose dashboard.
- No HTML/React/Three.js player.
- Phone/tablet navigation and touch targets work.
- If emulator GLES is below desired feature level, renderer capability fallback is clear.

## Storage

- No media permission: user can add SAF folder and browse.
- Persisted SAF read grant survives restart.
- Revoked grant prompts reselect.
- Read-only/cloud provider displays allowed actions only.
- Multi-select, copy, move, rename, delete/trash and cross-provider copy tested.
- Many thousands of directory entries do not block UI.
- Unsupported media uses ACTION_VIEW read grant; no-handler state is clear.

## Images

JPEG/EXIF, large PNG, WebP, GIF, APNG, AVIF, BMP, SVG, ICO and multipage TIFF fixtures. Verify frame timing/disposal, pause offscreen, memory during scroll, rotation and backgrounding.

## Video/audio

MP4/H.264/AAC, MP4/H.265, WebM/VP9/Opus, MKV, AVI, MOV, OGG/OGV, 3GP and representative unsupported codec. Record actual codec names from MediaCodec. Distinguish unsupported container from codec.

Test simultaneous animated video tiles with shared scheduler; no player per tile. Audio covers art present/absent, waveform-with-art, waveform-only tile, full seekable waveform, long track streaming extraction and cancellation.

## 3D

Fixtures: GLB, glTF with relative PNG/JPEG, OBJ+MTL, OBJ with missing MTL, MTL maps, alternate texture folders, STL, PLY colors/normals, FBX binary/ASCII, BVH, 3DS, LWO/LWS, DAE, AMF, USD, USDZ, 3DM.

Test geometry-first OBJ; independent MTL/texture picker; path/basename matching; ambiguous filename prompt; embedded textures preserved; skeleton/animation; camera framing; normals/wireframe; progressive large model; context loss/restore; repeated open/close GPU release.

## Encoder

Probe actual encoder profiles. Encode a supported sample, verify tracks/duration/timestamps, play output. Cancel midway and verify descriptors/codecs/muxer and temporary files are released. Test storage-full and permission-revocation cases.

## Apache

Verify Apache httpd version, APR versions, source checksums and enabled modules. Confirm app UID/foreground mode, socket only 127.0.0.1. Invalid token and traversal rejected. Only GET/HEAD; no indexing, CGI, proxy or writes. Serve nested HTML/CSS/JS/images/fonts/WASM and relative navigation in external browser. Toggle Stop closes process/socket, notification and staged web root. Test Android 14+ service behavior.

## Performance

Test low/mid/high memory devices, very large media, high-res image, dense mesh, huge folders, backgrounding, thermal throttling and onTrimMemory. Record heap/native heap, GPU resources, time-to-first-preview and cancel latency. No arbitrary small cap may reject a supported file; handle OS/device resource failures gracefully.
