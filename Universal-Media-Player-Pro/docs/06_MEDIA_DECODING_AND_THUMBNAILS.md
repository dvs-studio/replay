# Media decoding and animated thumbnails

## Decoder registry

Create one decoder registry keyed by content URI, MIME and extension. It selects a native still-image adapter, native animation adapter, Media3 audio/video engine, native 3D importer, text/document view or external ACTION_VIEW fallback. Extension alone is not proof of support.

## Images

- Use ImageDecoder on API28+ and BitmapFactory fallback where needed.
- GIF and animated WebP may use AnimatedImageDrawable; start when visible and stop off-screen.
- APNG needs a verified decoder. Do not show first frame and claim it is animated.
- SVG uses native vector library/path rendering, never WebView.
- TIFF may be multipage; add page navigation when decoder supports it.
- EXIF orientation, sampled decode, color spaces and progressive/tiled region decoding for large files.
- Do not allocate a huge full-resolution ARGB bitmap when current memory budget cannot hold it.

## Video playback

Use Media3 ExoPlayer and Android platform decoders by default. Probe sample codec and tracks. A software decoder is a separate dependency decision with license/performance/build-size review.

## Video thumbnails

- Generate low-resolution representative keyframes or short muted sequences.
- MediaMetadataRetriever can produce basic samples where supported; Media3/MediaCodec allows more control.
- Do not create one ExoPlayer or MediaCodec decoder per grid tile.
- Previews cropped to tile bounds and silent.
- Animate only visible and limited near-visible entries. Stop on off-screen, recycle, background or thermal/memory pressure.
- A video codec unsupported by the device might not produce animated preview. Show static poster/metadata and external handler option.

## Scheduler and cache

- Visible items first, near-visible second, off-screen only when idle.
- Cancel work when tiles leave viewport.
- De-duplicate by URI identity + modification time + size.
- Room stores metadata; app cache stores compact preview images/frame sequences.
- Adaptive LRU eviction and onTrimMemory cleanup.
- No arbitrary fixed scan count or file-size restriction.

## Memory

Decode thumbnails small, reuse buffers, sample long video at representative times, respect animation timing but throttle frame rate. Never decode an entire video/animation into an array of all frames.
