# Audio artwork and waveform previews

## Tile design

With embedded artwork: center-crop cover art and overlay a cropped waveform strip along the lower edge. Keep artwork visible and text legible. With no art: waveform preview becomes the primary tile background. If both absent, use a distinct audio placeholder.

## Metadata and cover art

Extract title, artist, album, duration, track/disc numbers and embedded images. Prefer platform/Media3 metadata APIs; add format-specific parser only if necessary. Do not export embedded cover images into the user's gallery by default.

## Streaming waveform algorithm

1. Open content URI descriptor/stream.
2. Use MediaExtractor/Media3 to identify audio track.
3. Decode a sliding/windowed stream through MediaCodec where possible.
4. For each time bucket, calculate min/max or peak/RMS.
5. Build a compact multiresolution peak pyramid.
6. Persist peaks with URI identity, size, modified time and decoder version.
7. Draw visible buckets with Compose Canvas or GPU canvas.
8. Map pointer x-coordinate to track duration for scrubbing.
9. Cancel and release codecs/extractor/descriptors on cancellation or file replacement.

Never decode the complete song into one large PCM array. Build coarse peaks first to show early waveform and refine progressively.

## Cropped waveform

The tile waveform is clipped to the album-art tile. Main player shows a full seekable waveform. Use a Canvas clip or shader, not a separate giant bitmap per item.

## Playback

Media3 handles audio focus, noisy-route events and playback session. Add notification/headset controls where permitted. Do not request microphone access to play/analyze existing files.

## Missing metadata

If no cover art, waveform takes over. If tags missing, derive title from filename. If no audio decode path, offer external playback.
