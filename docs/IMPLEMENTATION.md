# Implementation Notes

## Runtime files
- Universal-Media-Player.html: main app; all first-party HTML, CSS and JavaScript are embedded.
- Universal-Media-Player-Standalone.html: generated one-file build. Third-party scripts are Base64-inert blocks injected on demand.
- JS/: pinned open-source dependencies, source modules, generated UMD wrappers and notices.
- tools/embed_icons.py: embeds Bootstrap Icons font/CSS into the app and updates the icon map.
- tools/build_standalone.py: embeds runtime/parser JS blocks into the standalone HTML.
- JS/three/build-animation-loaders.py: bundles official FBXLoader and BVHLoader ESM modules with esbuild and a global THREE shim.

## App subsystems
| Symbols | Responsibility |
|---|---|
| CFG, DEFAULTS | Extensions, local library paths and settings |
| State, loadSettings, saveSettings | Library/session/settings |
| LibLoader.ensureThree, ensureUMD, ensureDraco | Lazy load Three.js loaders and the pinned Draco decoder from JS/ or embedded standalone blocks |
| Gesture | Viewer-specific pointer/touch gestures |
| Viewers.image, Viewers.video, Viewers.pano | Image, native AV and 360 viewers |
| Viewers.model.mount | GLB, OBJ, STL, PLY, 3DS, LWO, FBX and BVH dispatch |
| Viewers.model.prepareMaterials | Preserve supported PBR texture slots and material arrays; convert unsupported legacy/shader materials to a labelled PBR fallback |
| Viewers.model.place, frameCamera | Auto-center, normalise scale and frame scene/skeleton |
| Viewers.model.installAnimations | Clip discovery and AnimationMixer setup |
| Viewers.model.setAnimationClip, toggleAnimation, seekAnimation | Animation selection, playback and timeline |
| Viewers.model.setPresentationCamera | Switch to an embedded model camera or orbit camera |
| Viewers.model.startLoop | Orbit controls, animation mixer, octahedral bone overlay, turntable and render |
| buildController | Lower-third controls for current media type |
| appendMediaTurntable | Shared image/video turntable toggle and speed selector |
| UIScale, Dialogs | UI scale and application settings |

## PLY and Gaussian splat preview

The model viewer detects Gaussian-splat PLY files by the presence of the DC colour, logarithmic scale, quaternion rotation and opacity property families. For each valid vertex it normalizes the quaternion, derives the full symmetric 3D covariance matrix from the rotated scale axes, and packs position, colour, opacity and covariance into an instanced interleaved GPU buffer. A custom shader projects the covariance into screen space and draws an elliptical Gaussian footprint with alpha falloff. The instanced data is sorted back-to-front when the camera direction changes to improve translucent compositing. Non-Gaussian PLY triangle meshes and vertex-coloured point clouds continue through their existing mesh/point fallback paths.

The shared helper replayBuildGaussianPLY(data, THREE) is embedded in the root app, generated standalone HTML, and Android web client. Manual validation is still required with ordinary mesh PLY, vertex-colour PLY, Gaussian-splat PLY, large splat files, and Android GPU/device variants.

## Surface normals
The 3D viewer has an independent Surface normals selector: Mesh normals restores the imported geometry and its original material flat-shading flags; Smooth creates a cached non-indexed geometry with area-weighted normals shared through smooth triangle-edge adjacency; Flat enables material flat shading on the original geometry. Smooth mode can optionally apply a numeric dihedral-angle crease threshold and preserve explicit imported normal discontinuities (split/hard-normal seams). This leaves the source geometry, bone weights, UVs and animation tracks intact. Generated smooth geometry drops any precomputed tangent attribute so tangent-space normal mapping can use the renderer's derivative basis against the newly generated normals. Generated geometries are cached per settings and disposed with the viewer/model.

## Model handling
The model root is inspected with Box3 bounds. It is scaled proportionally, centered at its bounds midpoint, then framed using a bounding sphere and the view camera FOV. If imported content has no mesh geometry (BVH), the code builds bounds from its bone world positions.

Normal MeshStandard/Physical/Phong/Lambert/Basic materials are kept. Unknown or shader-based material types are converted to MeshStandardMaterial using the material's base colour, base-colour map, alpha map, transparency, roughness/metalness where available and vertex colours. This preserves a useful base appearance, not every specialised shader effect.

Cameras are collected by traversing the imported scene. The camera dropdown switches the renderer to a selected scene camera and disables orbit controls until the user selects Orbit camera again.

## Animation
FBX and glTF scenes expose their animations array; BVH produces a bone hierarchy and motion clip. The viewer creates an AnimationMixer, an AnimationAction for the selected clip, updates it in the render loop, and exposes play/pause, timeline seek, speed and clip selection in the controller.

## Turntable
Turntable motion is delta-time based rather than frame-count based. Speed is adjustable, direction can be reversed and the model's turntable angle can be reset. Image and video viewers also expose a turntable toggle and speed selector; image rotation uses its own animation frame loop, while video rotation is updated alongside its playback timeline.

## Scrolling
The page shell remains viewport-fixed. Scrolling is assigned to explicit inner containers with flex growth, min-height: 0, overflow-y: auto, touch scrolling and overscroll containment. Media canvas gestures are bound only to the media canvas.

## Icons
Bootstrap Icons 1.11.3 (MIT) replaces the custom placeholder SVG paths. The pinned official CSS and WOFF2 font are converted to a data-URI font-face block and inserted into the embedded app stylesheet. No remote font or stylesheet request is required.

## Browser limitations
Codecs, folder access, persistent handles, orientation and fullscreen vary by browser and permissions. Blob URLs do not provide directory paths for arbitrary model sidecars; embedded model resources are more reliable. WebXR and casting are not guaranteed complete.


## Android edition

- Android/site/index.html is the mobile package target derived from the desktop app. Local runtime dependencies are copied under Android/site/JS/.
- Viewers.html parses an HTML document, resolves relative assets from the imported library, rewrites selected assets to Blob URLs, and presents the result inside a sandboxed iframe with a restrictive Content Security Policy.
- HTML anchors to other selected local HTML files return to the parent app and open the next file in the same viewer.
- Folder access prefers File System Access API, then WebToApp's WtaDirectory, then the native ReplayBridge adapter, then the browser directory input.
- MainActivity hosts Android/site with WebViewAssetLoader, opens the SAF file picker via WebChromeClient.onShowFileChooser, and offers a read-only SAF folder bridge.
- The native bridge uses WebViewCompat.addWebMessageListener with an origin allow-list and rejects non-main-frame messages so sandboxed preview scripts cannot invoke filesystem calls.
- The application shell is Kotlin; the media interface remains HTML/CSS/JavaScript.

The HTML preview blocks external network requests and disables forms and embedded objects. It supports ordinary static HTML pages with local assets; it is not a general server origin. Dynamic fetch/XHR, service workers, WASM and module dependency graphs require a true local HTTP origin.


## Viewer and input repairs — 2026-12-15

- Gesture.bind in both root and Android editions now calculates pinch from the incremental distance ratio and retains multi-pointer state until every active pointer is released. This prevents applying the original start-distance delta repeatedly and prevents the first pointer release from terminating the active two-finger gesture.
- The 3D viewer delegates touch and wheel camera control to Three.js OrbitControls to avoid applying the same zoom twice. Image/video contexts retain their own relative pinch scale behavior.
- Three.js r149 DRACOLoader is generated by JS/three/build-umd.py; matching JS/WASM decoder assets are downloaded and pinned by the vendor workflow. glTF/GLB registers the decoder through setDRACOLoader. The standalone builder embeds the runtime blocks; the vendor workflow copies runtime assets into Android/site.
- Root and Android model material preparation preserves supported texture-map properties and material-slot order. Phong/Lambert and unsupported materials are converted to an approximate Standard/Physical fallback; this is not exact shader parity.
- Bone display uses octahedral links between detected bone-child pairs and octahedral leaf markers. The display follows world transforms during animation and disposes its shared geometry/material on model changes.
- Picked local files wait for the bounded IndexedDB cache operation before preview. Native SAF/MediaStore items and large direct-preview files bypass duplicate browser caching. A preview sequence token ignores a stale asynchronous completion.
- The native Android file chooser forces a broad document MIME type for mixed file extensions so the platform picker does not present an image-only list for GLB/FBX/HTML.

The root static button audit found 15 HTML button IDs, all with a matching click binding and no duplicate IDs. This is source-level coverage, not proof that system pickers, WebGL actions or every menu item have been exercised on hardware.


## Root viewer update and control audit — 2026-12-16

- Added a model-controller bone presentation selector (`#modelBoneSelect`): model only, model plus octahedral skeleton, and skeleton only. It disables itself with an explanatory title when no skeleton is detected.
- Added material inspection rows to model information, including material slot/type, alpha state, available map slots, glTF generator and used/required extensions.
- Added explicit diagnostics when a model requires `KHR_texture_basisu` or `EXT_meshopt_compression`, because the current pinned r149 viewer does not yet configure KTX2/Basis or Meshopt decoders. Draco remains configured.
- Two additional special skeleton presentation modes remain a user-requested TODO; their visual design is not invented.
- Completed a full static and runtime DOM outcome audit across `Universal-Media-Player.html` and the regenerated `Universal-Media-Player-Standalone.html`:
  - Added missing `debounce(fn, ms)` utility (its absence threw during `wireGlobalEvents()`, breaking boot-time listeners, search, toolbar buttons, keyboard shortcuts, and drag-and-drop).
  - Fixed `this`-binding on `#btnFullscreen` / `#btnStereo`, `Viewers.pano` `zoomBy`/`resetCamera` (`this.setFov`), `Dialogs.stereo()` `.pill` node list handling and unguarded `buildController`, `Dialogs.newPlaylist()` `_afterPlaylist` callback flow and Enter submission, `Dialogs.diagnostics()` `maxTex` and async Clipboard fallback, `el()` dataset/boolean attributes, `Viewers.model` `setShading` texture/wireframe preservation + Space `togglePlay()` + `frameCamera()` `#modelCameraSelect` reset + STL/video/audio state cleanup, and `#btnInfo` toggle consistency.
  - Added `syncCapabilityControls()` and `:disabled` button styling so controls requiring unsupported capabilities (Fullscreen API, folder picking, WebGL, DeviceOrientation, multi-item queue step, non-empty recents/library, active media playlist save, and model bones) disable cleanly with an explanatory `title`.
  - Added missing `ZOOMOUT`, `VIDEO`, `MODEL3D`, and `REVROTATE` mappings in `tools/embed_icons.py` and re-embedded the icon set.
- Standalone output was regenerated cleanly via `tools/build_standalone.py`.

## Android 2.0.0 native & 3D parity rebuild — 2026-12-16

- Rebuilt `Android/native/` into a native Material 3 Kotlin file manager (`MainActivity`) backed by `StorageRepository` (`AllFilesStorageBackend`, `SafStorageBackend`, `MediaStoreBackend`), with Rename/Copy/Move enabled and standalone Delete permanently disabled (`StorageBackend.DELETE_UI_ENABLED = false`).
- Added centered default native viewers (`NativeImageActivity` with `ZoomableImageView`, `NativeMediaActivity` with Media3 ExoPlayer `1.4.1`) offering opt-in 360° VR handoff into `WebViewerActivity`.
- Added serverless offline HTML reinterpretation (`HtmlAssetScanner` + `ReplayOriginHandler`) serving `/root/<volumeId>/...`, `/files/...`, and `/media/...` on `https://replay-files.invalid` without opening any TCP/HTTP server port.
- Upgraded `Android/site/index.html` and `Android/site/JS/three/` with `KTX2Loader` + Basis Universal WASM/JS transcoder, `MeshoptDecoder`, `RoomEnvironment` PMREM studio lighting, `DRACOLoader`, `debounce()`, `syncCapabilityControls()`, `Dialogs.restoreSession()`, and `ReplayDirectory` launch/scanner integration.
- Added dedicated Android docs: `Android/API_AND_BOOKMARKS.md` and `Android/ANDROID_CONVERSATION_LOG.md`.

