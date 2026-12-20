# Format support matrix — parity target for Replay

This is a requested support target, not a claim that the starter already decodes every format. Mark each format native-verified, native-partial, external-fallback or not-implemented, and attach a test fixture before claiming support.

## Images

Replay image extensions: JPG/JPEG, PNG, GIF, WebP, AVIF, BMP, SVG, ICO, TIFF/TIF, APNG and JFIF.

| Format | Native implementation path | Important notes |
|---|---|---|
| JPEG/JFIF, PNG, BMP, WebP | ImageDecoder / BitmapFactory | EXIF, sample size, color space, region decode. |
| GIF | ImageDecoder / AnimatedImageDrawable on supported API | Pause off-screen; alternate decoder below supported platform level. |
| APNG | Dedicated APNG frame decoder | Verify frame delay, blend and disposal. Do not equate APNG with ordinary PNG. |
| AVIF | Platform decoder where available; optional licensed software path | Device/API support varies. |
| SVG | Native vector renderer such as reviewed Android SVG library | Never render through WebView. |
| TIFF/TIF | Dedicated decoder | Multi-page navigation where parser supports it. |
| ICO | Native icon-container parser or validated library | Choose appropriate size/depth; preserve alpha. |

## Video

Replay video extensions: MP4, M4V, WebM, OGG/OGV, MOV, AVI, MKV, WMV, MPG/MPEG, 3GP and WEBA.

Use Media3 ExoPlayer and device MediaCodec by default. Probe codec tracks and profiles at runtime. Container name is not proof of codec support. Add an FFmpeg software decoder only after selecting the desired codecs, checking licenses and build size, and testing power/performance. Respect DRM.

For animated video thumbnails use a shared low-resolution frame/sequence scheduler, not one full player per visible tile. Unsupported container/codec combinations must use external ACTION_VIEW where possible.

## Audio

Replay audio extensions: MP3, WAV, OGG/OGA, AAC, M4A, FLAC, Opus, MIDI and WEBA.

Use Media3/device codecs. Add a MIDI synth adapter if platform playback is absent. Extract embedded cover art and metadata. Waveform generation uses streaming decoded PCM peaks, not a whole-track PCM array.

## 3D and animation

Replay model extensions: GLB, glTF, OBJ, MTL, STL, PLY, FBX, BVH, 3DS, LWO, LWS, USDZ, USD, DAE, AMF and 3DM.

| Format | Native importer plan | Dependencies and gaps |
|---|---|---|
| GLB/glTF | Assimp and/or tinygltf adapter | PBR, embedded buffers/images, animation/skin; Draco, KTX2 and meshopt are optional decoder tasks. |
| OBJ + MTL | Assimp or fast_obj + custom MTL sidecar resolver | Geometry first, independent MTL and texture pickers. |
| STL | Assimp or compact parser | Geometry-only; assign material/texture only as explicit user action. |
| PLY | Assimp or native parser | Preserve normals, vertex colors and UV where present. |
| FBX | Assimp adapter | Test binary/ASCII variants, materials, bones and animation separately. |
| BVH | Dedicated hierarchy + motion parser | Skeleton display and clip playback. |
| 3DS | Assimp/lib3ds | External bitmap sidecars. |
| LWO/LWS | Assimp adapter or specific LightWave parser | Layer/material references must be tested. |
| DAE/Collada | Assimp | Coordinate conversion, materials and animation. |
| AMF | Assimp or dedicated parser | Preserve material/color properties where available. |
| USD/USDZ | OpenUSD or validated importer | Separate optional milestone; package format and shading graphs need tests. |
| 3DM | OpenNURBS | Optional dedicated native dependency; do not claim until built and tested. |

### External material/texture policy

- MTL is a dependency, not a media image. Never index it as a previewable gallery item.
- Open OBJ geometry first with a neutral fallback material. Expose a separate MTL picker and independent texture-file/folder picker.
- Resolve explicitly referenced texture URI/path first, then normalized relative path, then basename. Warn on ambiguity.
- For other formats with missing unembedded maps, show an external texture file/folder action in the model info.
- Preserve embedded images/material slots. Do not overwrite existing embedded material maps with auto-paired images.
- Name-based pairing is only a fallback when a material/object/model name matches with high confidence. Never attach one arbitrary image to every mesh.
- If a material file fails, keep geometry visible and let the user reselect dependencies.

## Documents/web projects

HTML/HTM/XHTML opens through the optional Apache server and external browser. Text formats may get a native text view; otherwise use external app. No arbitrary HTML execution inside the app process.

## Support-state rule

A file extension being recognized does not imply support. Record the actual parser, decoder, required API, codec profile, tested fixtures and external fallback state.
