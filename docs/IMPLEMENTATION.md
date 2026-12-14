# Implementation Notes

## Runtime
Universal-Media-Player.html is the only first-party application runtime: document markup, full CSS, app JavaScript and embedded UI image assets. JS/ contains third-party dependencies only. Three.js r149 is lazy-loaded when 3D/panorama functions need it. Add-on wrappers register constructors/helpers on global THREE for script-tag loading without ESM imports.

## Subsystems
| Symbols | Responsibility |
|---|---|
| VERSION, CFG, DEFAULTS | Version, supported extensions, dependency paths and defaults |
| State, loadSettings, saveSettings | Media/session settings |
| classify, isPanorama, detectStereoLayout | Media classification |
| Diag | Browser APIs, GPU and codec diagnostics |
| LibLoader | Three.js and model add-on loading |
| makeEntry, entryURL, releaseEntry | Local file records and object URL lifecycle |
| Viewers.image | Image fit/pan/zoom/rotate |
| Viewers.video | Native audio/video playback |
| Viewers.pano | Equirectangular sphere and camera |
| Viewers.model | Parser, WebGL scene and camera controls |
| Stereo | Optional stereo preview |
| UIScale, Dialogs.uiScale | UI scale/presets/persistence |
| buildController, Dialogs, Chrome | Lower-third controls and settings |
| wireGlobalEvents, boot | Input and startup |

## Model loader mapping
GLB/glTF: GLTFLoader; OBJ: OBJLoader; STL: STLLoader; PLY: PLYLoader; 3DS: TDSLoader; LWO: LWOLoader with IFFParser inlined. Vendor workflow pins Three.js r149 / npm 0.149.0 and generates classic scripts. Confirm generated outputs and sample-file loading before claiming production verification of 3DS/LWO.

## Local media lifecycle
Selected File objects become lightweight entries. Object URLs are created on open and revoked on clear/replacement. Image and native audio/video decoding is delegated to the browser; probe codec support instead of inferring it from extensions.

## Controls and settings
Viewer context supplies mode-specific actions to the lower-third controller. Gesture preferences are per viewing mode. Stereo defaults off. The --ump-ui root CSS variable scales interface dimensions; the media canvas is separately sized.

## Browser caveats
Codecs, folder access, persistent handles, orientation and fullscreen vary by browser and permissions. Blob URLs do not create directory paths for model sidecars; embedded resources are more reliable. WebXR and casting are not guaranteed complete.
