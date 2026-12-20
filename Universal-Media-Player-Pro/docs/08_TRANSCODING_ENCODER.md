# Native encoder and transcode pipeline

## What the app owns

UMP Pro owns the transcode job model, capability probe, input/output orchestration, progress, cancellation, metadata preservation and result validation. It does not claim to invent a new codec. Use Android MediaCodec hardware/software implementations and MediaExtractor/MediaMuxer. Add a bundled software encoder only after explicit codec selection and license review.

## Pipeline

- Source resolver opens ContentResolver descriptors/streams.
- MediaExtractor identifies source tracks.
- Capability probe inspects available decoder/encoder types and profiles.
- Planner selects a valid decode/encode/remux route.
- MediaCodec processes asynchronous buffers with bounded queue/backpressure.
- MediaMuxer writes a supported output container.
- Job coordinator persists state/progress/cancel/retry in Room.
- Output goes to MediaStore or ACTION_CREATE_DOCUMENT.
- Close output and validate tracks/duration before success status.

## Required jobs

- Video transcode/compress.
- Audio transcode with bitrate/sample-rate targets.
- Extract audio from video.
- Remux streams when compatible without re-encode.
- Batch queue with cancel/retry/progress.
- Preserve supported metadata, orientation, duration and timestamps.
- Clean intermediate files after output verification.

## Correctness

Query codec capabilities. Decoder support does not imply encoder support. Honor color formats, sizes, frame rates, bitrate mode, keyframe interval and audio channel constraints. Never decode whole source to RAM. Handle EOS and muxer start/stop ordering. Cancellation must close codecs/descriptors and clean intermediates. Report unsupported codec combinations and allow external converter handoff.

## Acceptance

Only mark a job successful when output is closed/readable, expected tracks and duration exist and a playback smoke test succeeds. A button or progress animation without a real output is not implementation.
