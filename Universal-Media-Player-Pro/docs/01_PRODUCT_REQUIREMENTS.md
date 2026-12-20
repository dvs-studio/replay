# Product requirements

## Identity

- Product: Universal Media Player Pro.
- Developer: Victory Ukpong.
- Package: com.victoryukpong.universalmediaplayerpro.
- Native Android file browser, image viewer, video/audio player, 3D viewer and transcode utility.
- The player is the product. HTML is only opened through the optional external-browser localhost server.

## Main navigation

Files; Images; Video; Audio; 3D; Tools; Settings.

## File browser

The app owns its browsing UI: folder list, breadcrumbs, quick access/favorites, optional recent locations, search, type filter, grid/list, sort, multi-select, copy/move/rename/delete where provider supports, share, details and open-with.

Use MediaStore for indexed shared image/video/audio after contextual permission grant. Use SAF for arbitrary folders and documents. Do not scan outside grants. Paginate/virtualize large directories. For read-only/cloud providers, expose only valid operations. The browser remains useful without MediaStore permission because the user can add a SAF folder.

## Animated thumbnails

- APNG, GIF and every video that a real decoder supports get animated file-grid previews.
- Video previews are muted, low-resolution, cropped to tile, and drawn from a shared scheduler; do not instantiate one player/codec per tile.
- Animate only visible and near-visible tiles. Pause on scroll pressure, off-screen, background and thermal pressure.
- Reuse small frame buffers and cancel obsolete work.
- If a file's codec or animation format cannot be decoded, show a static preview and accurate fallback state. Never claim universal decode without proof.

## Audio tiles

Extract embedded album art and audio tags. With album art: center-cropped image plus a clipped waveform strip over the bottom edge. With no art: waveform preview is the main thumbnail. If neither art nor waveform is available, show a distinct generic audio tile.

Waveform data is a compact min/max/peak/RMS envelope computed from streaming decoded PCM, not a giant PCM array. Cache it by source URI identity, size, modified time and decoder version. Main player has a full seekable waveform.

## Native 3D viewer

Direct OpenGL ES/EGL via C++/NDK. No Three.js, WebView, WebGL canvas or browser viewer. Model import and normalization happen off the GL thread; GPU upload and object destruction happen on the renderer thread.

Controls: orbit/pan/pinch zoom, fit/reset, turntable speed/direction, grid/axes, wireframe, original/smooth/flat/crease normals, material information, PBR preview and animation/skeleton view when supported.

Preserve embedded maps/materials. OBJ geometry appears first with neutral fallback; MTL file picker and texture file/folder picker are independent actions. Other model formats with external missing texture maps expose a separate texture picker. Pair explicit paths first, basename next, and only use high-confidence object/material/model matching as fallback. Show ambiguity rather than guessing.

## Encoder/transcoder

Own a job queue, capability probe, progress, cancellation, stream/descriptor handling and output validation using MediaExtractor, MediaCodec and MediaMuxer. Output to MediaStore or ACTION_CREATE_DOCUMENT. Do not advertise a format that the selected encoder cannot produce. This is native Android codec orchestration, not a claim that Replay invents a codec.

## HTML handoff

A user-toggleable real Apache HTTP Server serves a selected HTML project from an app-private staged root on 127.0.0.1 and opens it in the external browser. It must not be a fake Apache label on Ktor/NanoHTTPD. Security and Android port work are covered in docs/09_APACHE_HTTPD_SERVER.md.

## Unsupported files

Use ACTION_VIEW with the content URI and FLAG_GRANT_READ_URI_PERMISSION. If there is no installed handler, show an accurate unsupported message. Respect DRM and platform codec restrictions.

## Memory

No arbitrary small file-size, duration, resolution or model-vertex limit. However, Android process, native heap and GPU memory limits are real. Use streaming I/O, progressive/tiled decode, chunked mesh upload, bounded workers and adaptive LRU cache. Handle onTrimMemory and device pressure without trying to allocate unlimited RAM.
