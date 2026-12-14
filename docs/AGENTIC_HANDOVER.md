# Agentic Handover — Replay

Repository: dvs-studio/replay  
Branch: main  
Main app: Universal-Media-Player.html  
Standalone app: Universal-Media-Player-Standalone.html

## Architecture contract
The main application is one production HTML file with first-party HTML, CSS and JavaScript embedded. Bootstrap Icons are MIT-licensed and the font/CSS are embedded into the app. The adjacent JS/ folder contains third-party runtime sources/builds only.

The standalone HTML embeds the Three.js runtime and all supported loader wrappers as Base64 text inside inert script blocks. The existing LibLoader injects each block only when needed, avoiding initial WebGL startup. The standalone must not require a sibling JS folder, remote script, remote stylesheet or remote font.

## Viewer features
- Local file/folder selection, library, media browser, recent items and playlists.
- Image viewing: fit, actual-size, zoom, pan and rotate.
- Native browser audio/video, limited to codecs provided by the browser.
- Equirectangular 360/180 image/video viewer.
- Fullscreen review with context-aware lower-third controls.
- Single top-level menu icon, collapsible sections and UI Scale settings.
- Optional stereoscopic preview; it stays off by default.
- 3D model viewer for GLB/glTF, OBJ, STL, PLY, 3DS, LWO and FBX.
- BVH skeleton and motion preview with an animation play/pause control, clip selection, timeline seek and playback-speed selection.
- FBX/glTF animation clips are retained and exposed to the animation player.
- Auto-centering, camera framing, base-material fallback, turntable rotation and embedded-camera presentation.

## Recent repairs and additions
1. Repaired nested scrolling by giving the main home scroller and media grid explicit flex growth, min-height: 0, vertical overflow, touch scrolling and overscroll containment.
2. Added FBXLoader and BVHLoader with official Three.js r149 sources; FBX support bundles its fflate and NURBS helper dependencies.
3. Added BVH skeleton construction using the file's root bone plus SkeletonHelper, and connected its motion clip to AnimationMixer.
4. Retained GLTF animation clips rather than dropping them when selecting gltf.scene.
5. Added model animation timeline, clip selector, play/pause and speed.
6. Added turntable speed/direction/reset controls.
7. Added a camera selector for cameras found in imported model scenes, with return to the orbit camera.
8. Added robust material conversion: if a custom shader/material type cannot be rendered as a normal mesh material, preserve its base colour and available colour/alpha textures in MeshStandardMaterial.
9. Improved model bounds handling and camera-distance framing, including geometry-less BVH skeletons.
10. Replaced custom placeholder glyphs with Bootstrap Icons 1.11.3 MIT icon font; the font and CSS are embedded into the HTML.
11. Added a single-file standalone builder which Base64-embeds Three.js and all required UMD add-ons.

## Model and animation parser matrix
| Format | Loader | Capability |
|---|---|---|
| GLB / glTF | GLTFLoader | Scene, materials, embedded textures, cameras and animation clips |
| OBJ | OBJLoader | Mesh and basic material fallback |
| STL | STLLoader | Static geometry |
| PLY | PLYLoader | Static geometry and vertex colour |
| 3DS | TDSLoader | Static mesh/material data |
| LWO | LWOLoader + IFFParser | LightWave geometry/material data |
| FBX | FBXLoader | Scene, bones and animation clips |
| BVH | BVHLoader | Skeleton hierarchy and motion clip |

FBX and BVH add-on wrappers are generated from official Three.js r149 modules by JS/three/build-animation-loaders.py. The standalone build embeds the generated wrappers.

## Honest limitations
- Browser media decoder capabilities govern audio/video support.
- External texture dependencies may not resolve from an isolated file selection because a blob URL does not provide the original directory structure.
- Imported shader extensions that cannot compile are reduced to their base colour/available texture representation; this is a fallback, not full extension rendering.
- The camera selector can preview cameras carried in the parsed scene; it cannot reconstruct camera metadata omitted by a parser.
- Animation tracks play only when the imported file contains usable clip data. BVH previews its own skeleton; it is not a retargeting tool for an unrelated model.
- Folder selection, file handles, orientation and fullscreen vary by browser.
- WebXR headset presentation and casting are not claimed as complete.

## Build and maintenance
1. Keep first-party code in the single root application HTML.
2. Keep pinned vendor sources and generated wrappers under JS/.
3. Keep the main and standalone HTML in sync by running the workflow builders; never edit the standalone independently.
4. Update this file, IMPLEMENTATION.md, CODE_BOOKMARKS.md and CHANGELOG.md after material changes.
5. Run the vendor workflow; it downloads upstream sources, builds the classic-script loaders, embeds icon assets, assembles standalone and syntax-checks the HTML/vendor JS.
6. Do not advertise a parser or capability that is missing from both the main and standalone builds.

## Remaining manual tests
- Scroll through long media libraries and menu/dialog panels on touch and desktop.
- Open representative FBX animations and BVH skeleton/motion files.
- Test multiple FBX/glTF animation clips, pause, seek, loop and speed.
- Verify embedded perspective/orthographic cameras and switch back to orbit view.
- Test difficult material files with custom shaders, vertex colours, transparency and base-colour textures.
- Test 3DS, LWO and self-contained GLB sample files.
- Repeat model switches to check resource disposal and memory use.
