# Agentic Handover — Replay

**Repository:** dvs-studio/replay  
**Branch:** main  
**Entry:** Universal-Media-Player.html

## Architecture contract
One production HTML application. Keep all first-party HTML, CSS and JavaScript embedded in that file. Embed UI images/icons as Base64 or inline SVG. The adjacent JS folder contains third-party runtime dependencies only; do not create app-level CSS or JS files.

The Qwen source arrived split into one HTML part and three JS parts. The uploaded archive included its real .git metadata. The partial GitHub upload mistakenly tracked .gitr, a renamed copy of Git metadata. The .gitr tree is removed from project content. A real .git directory is local Git metadata and must never be committed to the source repository.

## Existing subsystems
- Local file/folder selection and media library.
- Media browser, recent metadata and playlist foundations.
- Images: fit, actual size, zoom, pan and rotate.
- Native browser audio/video playback (codec dependent).
- WebGL 360/180 equirectangular image/video viewer.
- Pointer/touch panorama navigation and FOV adjustment.
- Full-screen review stage and context-sensitive lower-third controller.
- One primary menu icon and collapsible settings.
- UI Scale dialogue with slider, presets, percentage, reset and persistence.
- Browser/GPU/codec diagnostics.
- Stereo preview is optional and defaults off.
- Three.js model viewer foundations for GLB/glTF, OBJ, STL and PLY.

## Repairs in this repository update
1. Fixed the icon/logo injection collision by using the LOGO_B64 registry property.
2. Fixed invalid ternary syntax in the unsupported model-format error path.
3. Fixed stereo selector handling to use its explicit click event parameter, not global event.
4. Added 3DS (TDSLoader) and LightWave LWO (LWOLoader with IFFParser) dispatch and mount branches.
5. Added a pinned Three.js r149 vendor workflow and classic-script wrapper builder.

## Model parser matrix
| Format | Loader | Status |
|---|---|---|
| GLB/glTF | GLTFLoader | Existing foundation |
| OBJ | OBJLoader | Existing foundation |
| STL | STLLoader | Existing foundation |
| PLY | PLYLoader | Existing foundation |
| 3DS | TDSLoader | Wired; vendor build/sample validation pending |
| LWO | LWOLoader + IFFParser | Wired; vendor build/sample validation pending |
| FBX, USDZ, DAE, AMF, 3DM, LWS | — | Not implemented |

3DS/LWO are not fully verified until Actions generates JS/three/three.umd.TDSLoader.js and JS/three/three.umd.LWOLoader.js and real sample files are tested.

## Honest limitations
- File extension does not guarantee browser audio/video codec support.
- External glTF buffers/textures, OBJ/MTL companions and external 3DS/LWO texture images are not guaranteed when selecting one isolated file. Self-contained GLB is most reliable.
- Directory picker, persistent file handles, orientation and fullscreen support vary by browser and permissions.
- WebXR headset mode and casting are not complete guaranteed features.
- Stereo is optional preview functionality, not headset-grade VR.

## Maintenance rules
1. Keep app HTML/CSS/JS embedded in the root HTML.
2. Keep open-source vendor files and notices in JS/.
3. Pin Three.js version and do not mix revisions.
4. Update IMPLEMENTATION, CODE_BOOKMARKS and CHANGELOG when source changes.
5. Do not claim parser availability unless the corresponding local loader exists and registers on window.THREE.
6. Release object URLs and dispose WebGL resources when media changes.

## Remaining validation
- Confirm vendor workflow completes and commits the runtime plus add-on wrappers.
- Load real 3DS and LWO samples, with/without external textures.
- Test images/audio/video/panoramas/GLB on desktop and mobile.
- Test UI scale extremes and touch target sizes.
- Test repeated model switching and memory cleanup.
