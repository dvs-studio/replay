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

Replay model extensions: GLB, glTF, OBJ, MTL, STL, PLY, FBX, BVH, 3DS, LWO, LWS, USDZ, USD, DAE, X, AMF and 3DM.

> **Scope note:** `.dae`, `.fbx`, `.x`, `.3ds`, and `.lwo` native parsers belong to Universal Media Player Pro's native C++20 / OpenGL ES 3.0 engine (separate from Replay HTML/WebView).

| Format | Native importer status | Dependencies and gaps |
|---|---|---|
| GLB/glTF | **Partial / experimental** (`MeshParsers.cpp` host-tested incl. `Trees.glb`) | Embedded BIN chunk, PBR factors, normals, UVs, indices. External `.bin`, embedded image textures, animations, Draco/KTX2/meshopt NDK decoders remain planned. |
| OBJ + MTL | **Partial / experimental** (`MeshParsers.cpp` host-tested) | Geometry opens first with neutral fallback; independent MTL and texture pickers wired. |
| STL | **Partial / experimental** (`MeshParsers.cpp` host-tested) | Binary and ASCII supported with auto-normal fallback. |
| PLY | **Partial / experimental** (`MeshParsers.cpp` host-tested) | ASCII vertices, normals and vertex colors; binary PLY pending. |
| BVH | **Partial / experimental** (`MeshParsers.cpp` host-tested) | Hierarchy skeleton rendered as colored bone segments; motion clip playback pending. |
| DAE/Collada | **Partial / experimental** (`LegacyMeshParsers.cpp` host-tested) | Zero-dependency XML 1.4/1.5 parser (`triangles`, `polylist`, `polygons`), node transforms, materials, external texture refs, `JOINT` bone lines & animation track metadata. Full skin-weight deformation pending. |
| FBX | **Partial / experimental** (`LegacyMeshParsers.cpp` + `TinyInflate.cpp` host-tested) | Auto-sniffs Binary v7100–v7700+ (incl. zlib-compressed arrays) and ASCII. Geometry, normals, UVs, materials, external texture refs, `LimbNode` hints & curve metadata. Complex skin deformers / legacy FBX 6.x binary remain future Assimp candidate. |
| X (DirectX) | **Partial / experimental** (`LegacyMeshParsers.cpp` host-tested) | Auto-sniffs `xof ` header for Text (`txt`) and Binary (`bin`, 32/64-bit floats). Parses `Mesh`, normals, UVs, colors, materials, texture refs, `Frame` & `AnimationSet`. Honest error on MSZip (`tzip`/`bzip`). |
| 3DS | **Partial / experimental** (`LegacyMeshParsers.cpp` host-tested) | Binary chunk-tree parser (Z-up → Y-up), vertices, faces, UVs, material groups, external texture refs & keyframer pivots. |
| LWO | **Partial / experimental** (`LegacyMeshParsers.cpp` host-tested) | Big-endian IFF `FORM` parser auto-sniffing `LWO2` and legacy `LWOB`: `PNTS`, `POLS`/`FACE`, `TAGS`, `PTAG`, `VMAP` (`TXUV`/`RGB`), `CLIP`/`STIL` & `SURF`. `.lws` scene files remain external fallback. |
| LWS | Planned / not implemented (external fallback) | LightWave scene graph pending. |
| AMF | Planned / not implemented (external fallback) | Optional dedicated parser. |
| USD/USDZ | Planned / not implemented (external fallback) | Optional dedicated OpenUSD adapter. |
| 3DM | Planned / not implemented (external fallback) | Optional dedicated OpenNURBS dependency. |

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
