# Android Agent Handoff

Repository: dvs-studio/replay
Branch: main
Project root: Android/
Web entry: Android/site/index.html
Native host: Android/native/
Build workflow: .github/workflows/build-android.yml

## Implementation status verification — 2026-12-16
The Android programme is implemented in source, not only described by this handoff: `Android/native/` contains a Kotlin Activity and Gradle application; `Android/site/index.html` contains the separate player UI/viewers; and `.github/workflows/build-android.yml` performs HTML/vendor checks and builds a debug APK on Android source pushes (or a signed release APK on manual dispatch). CI build success verifies compilation and syntax, not real-device SAF/WebView/provider behavior; follow `Android/DEVICE_TEST_PLAN.md` for acceptance testing. The desktop Mesh/Smooth/Flat surface-normal control is not yet present in the Android viewer.

## Architecture
Keep this mobile package independent from the desktop root app. It is plain HTML/CSS/JavaScript for WebToApp local HTML project imports, devilAPI/web2apk HTTPS URL wrapping after GitHub Pages deployment, and the included native Kotlin WebView APK. Do not introduce a mandatory npm, React, Flutter or server build. Third-party runtime dependencies are copied under site/JS.

## Browser behavior
The gallery uses standard HTML file inputs. Android System WebView routes these through WebChromeClient.onShowFileChooser in the native wrapper. Folder selection supports:
1. window.showDirectoryPicker where available.
2. window.WtaDirectory when WebToApp Native Bridge Folder capability is enabled.
3. window.ReplayDirectory, an adapter for the native ReplayBridge SAF file and MediaStore APIs.
4. a webkitdirectory input fallback when the host browser supports it.

The native Android file manager is separate from the media gallery. It lists all items in a selected SAF tree, previews supported formats, and offers Open with / Share for unsupported files. It exposes rename, copy and move where provider permissions/capability flags allow them. There is no standalone Delete action. Folder scanning uses virtual native URLs, avoiding bulk materialization of every selected file into JS memory.

Keep file input acceptance broad for image, audio, video, HTML and 3D formats. Preserve each file's relative path for HTML assets and model sidecars.

## Offline HTML viewer
Viewers.html is separate from Viewers.image and the 3D renderer. In browser wrappers it parses HTML with DOMParser, rewrites selected local assets to Blob URLs and loads the sanitized document in a sandboxed iframe. In the native Kotlin app, it opens the selected SAF-tree path under https://replay-files.invalid/files/..., served by a second WebViewAssetLoader on an isolated origin; this supports normal relative navigation, local module graphs, fetch/XHR and WASM without starting a server. Shared MediaStore images, videos and audio are served through the /media/ route.

Security boundaries:
- Keep the browser-wrapper iframe sandbox without allow-same-origin. In the native app, allow-same-origin is permitted only on the separate replay-files.invalid origin, never on the parent appassets.androidplatform.net origin.
- Keep restrictive Content Security Policy and block network requests.
- Do not use remote scripts, fonts, stylesheets or CDNs.
- Never let the preview DOM access the parent window. Its message handler accepts only events from the active preview iframe.
- Revoke Blob URLs when leaving/replacing the HTML document.
- Do not relax the CSP to make an example page work.

Native Android HTML preview supports relative navigation, same-origin local fetch/XHR, module resources and WASM through the virtual folder origin. The preview remains read-only, network-restricted and sandboxed. Service-worker and provider-specific behaviors still require device verification.

## WebToApp integration
The upstream HTML app type imports a folder or ZIP. For directory browsing, the user must explicitly enable the Folder capability under Special settings → Native Bridge and use System WebView. GeckoView does not expose WtaDirectory. Keep the built-in HTML file input working when the bridge is disabled.

WtaDirectory methods used here:
- pick() → promise with granted boolean.
- list(relativePath) → {ok, entries}.
- read(relativePath) → Uint8Array.

Do not assume the capability is on by default.

## Native Kotlin bridge
MainActivity hosts WebViewAssetLoader at https://appassets.androidplatform.net/assets/index.html. Do not switch to file:// origins or enable universal file URL access.

The native folder bridge uses WebViewCompat.addWebMessageListener with an origin allow-list and rejects all non-main-frame calls. The HTML preview uses the distinct replay-files.invalid origin, so its scripts cannot access the privileged SAF bridge. SAF grants persist only the read/write flags returned by Android's system picker. WebView file/content URL access remains disabled.

ReplayBridge methods: `directoryInfo`, `pickDirectory`, `listDirectory`, `readDirectoryFile`, `renameDirectoryItem`, `copyDirectoryItem`, `moveDirectoryItem`, `openExternalFile`, `shareDirectoryFile`, `requestMediaIndex`, and `releaseDirectory`. MediaStore uses scoped image/video/audio permissions on the appropriate Android versions. Providers control individual operation support; use DocumentsContract capability flags. Never expose standalone delete or raw ContentResolver access to JavaScript. Move fallback may remove the original only after a successful copy as part of the explicit Move operation. Validate every path, reject dot-dot/backslash/null segments and keep the preview origin read-only.

## Build and signing
- JDK 17, Android Gradle Plugin 8.7.3, Gradle 8.9, Kotlin 2.0.21.
- Debug compile on push and pull request.
- Manual workflow_dispatch builds release APK and signs it.
- random mode creates a unique disposable keystore for the run.
- stored mode loads ANDROID_KEYSTORE_B64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS and ANDROID_KEY_PASSWORD from Actions secrets.
- Never check in a keystore or passwords. Random-key APKs cannot update builds signed by earlier random keys.

## Required next steps
1. Dispatch `.github/workflows/build-android.yml` on GitHub Actions to run Gradle `:app:assembleDebug` / `:app:assembleRelease` and `apksigner` verification (no JDK/Gradle/Android SDK is present in this web container).
2. Test on a real Android phone: adaptive/monochrome/notification icons, Android picker callback, SAF tree grant, persistence after process death, HTML local assets (including `srcset`), lower-third HTML viewer controls, and viewer navigation.
3. Keep `Android/LOCAL_HTTP_ORIGIN_DESIGN.md` aligned with the implemented virtual-origin, SAF and MediaStore architecture.
4. Test WebToApp in System WebView with Folder enabled and disabled; verify the file-picker fallback.
5. Verify the hosted URL path using `devilAPI/web2apk` after publishing `Android/site` via GitHub Pages.
6. Profile memory when scanning large media folders.
7. Test GLB, glTF, OBJ+MTL+textures (including stale absolute paths), FBX animations and BVH.
8. Keep `site/JS` vendor copies and third-party notices aligned with root `JS` sources.

## Known limitations
- Native Android preview serves the selected SAF tree and indexed MediaStore media through a virtual HTTPS origin with a restrictive CSP; WebToApp/static fallback still rewrites only selected static assets and does not support module graphs or relative runtime fetch/XHR.
- MediaStore indexes shared images/video/audio, not every arbitrary file. Use SAF folder browsing for documents, archives, 3D models and sidecar assets.
- Android includes the Three.js r149 MTLLoader UMD add-on. `OBJLoader` reads `mtllib`, loads the first referenced MTL library, sets its resource base and applies the material creator before parsing geometry. The shared SAF LoadingManager resolves texture paths relative to their model/MTL and falls back to same-folder basename lookup for stale references.
- The HTML virtual preview origin is read-only. The app's top-level file manager may rename/copy/move when the selected SAF provider permits it. Do not expose standalone delete and do not request MANAGE_EXTERNAL_STORAGE or WRITE_EXTERNAL_STORAGE.
- CI compile and HTML/JS syntax validation do not prove file provider interoperability or Android WebView runtime behavior on physical hardware.
- Audio/video codec support varies by Android version and device.


## Viewer repair status — 2026-12-15

- Pinch state now uses incremental distance ratios and remains in multi-touch mode until every pointer is released. The 3D viewer delegates pinch and wheel camera movement to OrbitControls.
- Three.js r149 DRACOLoader and its matching wasm/JS decoder assets are now generated by the vendor workflow and synchronized into Android/site. GLTFLoader registers the decoder.
- Model material normalization preserves supported texture slots and material-slot ordering. Unsupported legacy/custom materials still use an approximate fallback.
- The BVH-only helper was replaced with an octahedral bone-link overlay for detected skeletons; it follows animation transforms. No cross-rig retargeting is claimed yet.
- The Android native file chooser uses a broad MIME request for mixed extensions, including GLB, FBX and HTML.
- Selected local File previews wait for the bounded IndexedDB cache; SAF/MediaStore URI items and large direct previews bypass duplicate caching.

Latest CI evidence: Android debug build and Three vendor/standalone workflow both passed for 113d20ec8db678fc2a95e02692cc9c37c7875c68. Physical Android verification is still outstanding.

## Android storage decision

SAF remains the default and least-privilege storage route. Android 11+ blocks SAF tree selection of some storage roots. Any future All files access backend must be optional, justified as core file-manager functionality, checked on every resume, and reviewed against current Google Play policy before the permission is added. It is not part of the current manifest baseline. Standalone Delete remains absent from UI and page bridge; see DEVELOPMENT_PROCEDURE.md.


## Android parity and viewer updates — 2026-12-17
- Ported the desktop model surface-normal controls into the Android viewer: imported normals, smooth normals, flat shading, optional crease-angle threshold and optional preservation of imported split-normal seams. Generated geometries are cached per mesh/settings and disposed when the model is replaced or the viewer is closed.
- The model control shelf now exposes these settings and the model presentation controls carry stable IDs and reflect their active states.
- OBJ loading now parses and displays geometry first with a fallback material. The Model info panel then exposes separate MTL-file and texture-file/folder pickers; MTL is loaded only after the user selects it, and texture selection is independent. Sibling MTL files are still indexed for resolution, but are not auto-applied. Missing/broken MTL files leave geometry visible with a fallback material.
- The Android site includes the pinned Three.js r149 `MTLLoader` UMD add-on at `Android/site/JS/three/three.umd.MTLLoader.js`. The virtual-origin LoadingManager resolves manually selected MTL and texture sidecars against the SAF folder/library path index, including GLB sibling assets.
- Non-OBJ model formats expose an external-texture picker in Model info. Selected image files or folders are indexed for glTF/GLB/FBX sidecar resolution and matched to otherwise untextured materials by material/object/model name where a direct reference is absent. Existing embedded textures/materials are preserved.
- The SAF virtual-origin HTML preview now prefers extension-derived MIME types for web assets before provider MIME labels. This fixes storage providers that mislabel JavaScript, CSS, modules, maps or WebAssembly files while keeping `nosniff`, the isolated `replay-files.invalid` origin and offline-only CSP.
- The fallback `srcdoc` preview permits data/blob-backed fetches and workers, but still disallows external network connections.
- No explicit Android model geometry/file-size cap was found in the model viewer. SAF-loaded models are passed as native-path entries and do not go through the temporary gallery cache's 64 MB item / 180 MB total cache quota. Android WebView, GPU and device memory limits still apply and cannot be disabled by an app setting. The Performance panel now labels the heap figure as a WebView runtime constraint, not a Replay model-size limit.
- CI on Android-source pushes now builds both debug and release APKs, signs the release with a fresh one-run random key by default, verifies it with `apksigner`, and uploads `Replay-Android-signed.apk` plus `SHA256SUMS.txt`. A push's random signing identity is disposable and is not update-compatible with a previously signed APK.
- Build verification does not replace physical-device testing. Verify a multi-page HTML folder with CSS/JS/module/font/WASM assets, a local HTML link, an OBJ+MTL+textures folder, manual MTL selection, all model shelf actions and a large SAF-loaded GLB on a real Android device.


## Android HTML project loader, navigation and GLB foliage repair — 2026-12-18
- Rebuilt local HTML project opening as a preflight step: before navigation, Android indexes the selected SAF tree (bounded to 20,000 entries / depth 28), validates the requested HTML document and caches path-to-DocumentFile references for fast subresource lookup.
- Native WebView serves both the existing `/files/<document-relative-path>` origin and root-relative URLs (for example `/css/site.css`) through the selected SAF tree. Relative paths continue to resolve from the current HTML document folder. URL paths are not percent-decoded a second time because AndroidX WebViewAssetLoader supplies the decoded Uri path; this preserves literal-percent filenames.
- The HTML project preflight automatically enables Android Online mode so remote CSS, scripts, images, fonts, modules and other HTTP(S) resources can load. The native toolbar's Online switch can turn remote requests back off. The selected HTML document receives CSP rules that allow the corresponding resource classes while keeping object embedding disabled.
- Local project HTML, nested pages, CSS, JS, SVG, images, fonts, WASM and root-relative sidecars are served through the same virtual HTTPS origin. Files are streamed from the user's SAF permission; unrestricted `file://` access remains disabled.
- The earlier native Recent action and persistent recent-file history have been removed. The native HTML route now hands off to the external browser through the temporary localhost HTTP server; returning to Replay lands on the app home screen.
- Android and desktop model viewers now detect bone nodes from both the scene graph and `SkinnedMesh.skeleton.bones`, so skeleton presentation remains available when a loader exposes bones through skinning data.
- Added a conservative foliage-card repair in both Android and desktop GLB viewers: meshes/materials named for leaves, foliage, grass, fronds, needles, plants or petals use double-sided rendering and a modest alpha-test threshold when a colour/alpha texture exists. Existing glTF MASK/BLEND alpha settings are preserved. Model information reports the number of foliage materials repaired.
- The standalone HTML is regenerated by the existing vendor workflow from the updated desktop source; Android retains its separate mobile app and native SAF/WebView integration.
- Physical-device verification is still required for the exact customer HTML projects and tree GLBs. The SAF index is bounded; projects exceeding its scan limit report that status and can still resolve unindexed assets through the normal SAF path fallback.


## Vendor runtime sync and Android rebuild — 2026-12-18
- Vendor workflow run #27 succeeded after relaxing the LWO IFFParser check to validate the inlined parser rather than an implementation-specific assignment string.
- The standalone HTML was regenerated from the updated desktop source and now contains the foliage-card repair plus the complete 18-block dependency bundle.
- The same successful vendor run synchronised the pinned Draco, KTX2/Basis and Meshopt runtime files into `Android/site/JS/three/`.
- Because GitHub Actions commits made by the workflow bot do not automatically start another workflow, a follow-up documentation commit on `main` is used to trigger the Android build against the newly synchronised runtime. The resulting signed APK is the one to distribute.


## Native HTTP HTML project and dependency import update — 2026-12-18
- Android HTML project previews now use a loopback HTTP server bound only to 127.0.0.1, with the selected SAF tree as its document root. Relative paths, root-relative paths, CSS/JS/module/font/WASM assets and HTML navigation are served as normal HTTP resources. GET/HEAD and single byte-range requests are supported. The server is closed when the Activity is destroyed.
- The native browser toolbar uses a two-row responsive layout with larger touch targets, URL entry, Go, Online and navigation/reload actions. WebToApp bridge compatibility is no longer part of the Android app contract; the native ReplayBridge/SAF path is authoritative.
- OBJ imports treat MTL as a sidecar rather than a standalone model queue item. Multi-file selections prioritize OBJ entries while retaining related MTL/texture files in the gallery. The model dependency action accepts multiple MTL and image files, and the native loading manager is rebuilt before reloading the OBJ so newly selected textures can resolve.
- Desktop OBJ imports now use the same pinned Three.js MTLLoader path and resolve sidecar/texture files from the gallery. The vendor workflow now generates and syncs the MTLLoader UMD runtime.
- 360° panorama image and video viewers have a toggleable turntable control and adjustable speed; the camera yaw rotates independently of video playback.
- Draco decoder paths are resolved against the app document base URL to avoid relative-path failures in Android WebView.
- Build and real-device acceptance are required after these changes; a successful APK compile does not prove SAF provider or WebView resource behavior.


## Android external HTML browser handoff + 360° repair (2026-12-19)
- Replay's Android home/library remains inside the app WebView. The embedded HTML project viewer and its native URL/navigation toolbar have been removed.
- When a user opens an HTML project, Replay indexes the selected SAF tree, starts its temporary read-only loopback HTTP host, and launches the resulting `http://127.0.0.1:<port>/...` URL in the user's external browser. Returning to Replay restores the existing app interface. The server remains available while the Replay activity process is alive and is closed on activity destruction.
- The Android HTML app had a runtime failure: the panorama controller called `appendMediaTurntable(...)`, but that helper was missing from `Android/site/index.html`. The helper is now present and safely checks the context methods before enabling controls.
- Panorama spin delta-time is clamped to avoid a large jump after browser/app suspension, yaw is wrapped to one revolution, and the control exposes pressed state and a wider speed range. The same timing repair is present in the desktop source and standalone build.
- Android button icons continue to use the bundled Bootstrap Icons asset map; `ROTATE` is explicitly mapped to `bi-arrow-clockwise`.
- Build run 77 is the required signed Android release for this change. Complete physical-device tests for external-browser handoff, returning to Replay, nested project assets, and 360° image/video rotation before marking the change device-verified.


## OBJ dependency picker + legacy GLB compatibility (2026-12-19)
- Android OBJ dependency selection is split into a single-file MTL picker followed by a separate multi-image picker. The alternative folder route uses the browser's directory selection and filters to image files; texture candidates are matched against the texture basenames referenced by common MTL map properties. Selected image URLs are resolved by basename during MTL loading. Validate directory selection behavior on the target Android WebView and SAF provider because browser directory input support can vary.
- Desktop HTML and standalone HTML now preprocess GLB JSON chunks that use the deprecated `KHR_materials_pbrSpecularGlossiness` extension into core metallic-roughness fields before Three.js r149 parsing. Diffuse factors/textures are retained; glossiness factor is approximated as roughness, metallic is set to zero. Embedded BIN/image data and animation chunks are preserved. Specular-glossiness texture channel conversion is not yet implemented, so assets relying heavily on that texture may still need a more exact conversion pass.
- The desktop GLB compatibility change is intentionally not copied into Android. Android GLB rendering remains unchanged pending explicit user approval after desktop testing.
- Android release build is triggered from the main-branch Android source update. Device validation remains required for MTL selection, multi-image matching, folder selection, and OBJ reload.


## Skeleton display and bundled GLB — 2026-12-19
- Both desktop `Universal-Media-Player.html` and Android `Android/site/index.html` now expose skeleton visibility, bone-shape selection (square, bendy, hairline, octahedron), hairline multicolour/uniform colour selection, and a skeleton X-ray checkbox.
- Root-named bones use a blue rounded-plane visual independently of the selected non-root bone style.
- Bendy bones use a curved tube representation; square bones use block geometry; hairline bones use thin links; octahedron remains the default.
- The sample `Trees.glb` is not bundled in the Android application. Users can select external GLB files through the normal file picker.
- Desktop OBJ controls now open a dedicated MTL picker followed by multi-image selection or an alternative image-folder picker; image filenames are matched against MTL texture references where possible.
- Android retains its existing dedicated OBJ MTL + texture workflow.
- CI syntax validation and Android compilation are being checked for the latest commits. Physical-device validation of the bundled GLB and skeleton modes remains required.


## Desktop folder-based model pairing and lean Android build — 2026-12-19
- Desktop HTML and standalone HTML now offer a multi-file folder picker for supported 3D model files and their image assets.
- The folder scan exposes supported 3D model files and image files to the media library; MTL files are kept as private sidecars and are not listed as media.
- OBJ MTL pairing checks the OBJ `mtllib` reference first, then same-folder model-name matches, then a single unambiguous MTL candidate. MTL texture references resolve against folder paths and filename matches.
- FBX external textures are resolved through the same folder path/name URL mapping. A manual MTL + texture picker remains available in the desktop HTML build.
- Android build packaging no longer includes the extra `Android/site/models/Trees.glb` sample copy. The repository's pre-existing root-level sample file is retained but is not part of Android app assets.
- Android HTML/JS and skeleton changes remain in place; the Android build is being rerun without the bundled sample model.


## Android stability pass — 2026-12-19
- HTML project preview now exclusively uses the temporary read-only localhost HTTP server in the native Android build and launches the URL in an external browser. The in-app HTML iframe remains only as the non-native browser-wrapper fallback; the native app requires the selected SAF folder and a folder-relative HTML path.
- Returning from the external browser restores Replay home. Recent-file persistence, the recent menu section, the home recent strip and the native recent navigation hook have been removed; old recent settings are deleted when settings are loaded and saved.
- Fixed event callback context loss for fullscreen, side-panel close, stereo options and controller auto-hide. Primary UI bindings now tolerate missing optional elements rather than aborting later bindings. Cancelled file/folder picker callbacks are ignored safely.
- Native loopback HTTP connections use a four-worker bounded executor and a 32-request queue to avoid unbounded per-request thread creation.
- Android GLB loads no longer enumerate the selected SAF sibling directory as a preflight step. GLB external dependencies still resolve through the selected folder's direct virtual URL; non-GLB sidecar matching remains enabled.
- Android WebGL uses a maximum 1.25 device-pixel ratio (or 1.0 in low-power mode) and disables MSAA to reduce GPU fill and memory pressure. Oversized decoded model textures are downscaled to a maximum 2048 px edge on Android before the model is placed in the scene. Compressed textures are left unchanged.
- Desktop Universal-Media-Player.html remains the reference for shared viewer behavior; Android-specific storage, localhost handoff and mobile GPU optimizations remain in Android/.
- Android version bumped to 1.4.0 / versionCode 4. CI compilation and physical-device tests are still required; no physical-device result is claimed from source inspection alone.


## External model material picker update — 2026-12-20
- Corrected standalone packaging: the standalone HTML now embeds the missing `MTLLoader` dependency, and `tools/build_standalone.py` plus `.github/workflows/vendor-three.yml` enforce the 19-library bundle and check for `vendor-MTLLoader`.
- Desktop, standalone and Android all follow the same OBJ-first flow: display OBJ geometry, then expose independent MTL and texture file/folder actions in Model info.
- Other model formats expose a separate external texture file/folder action. The selected files are indexed for relative/basename sidecar lookup; missing unembedded maps can also be paired to empty materials by name. Embedded textures remain untouched.
- JavaScript syntax validation passed for the three application HTML files, and the standalone embedded MTLLoader script parses successfully. Real-browser and physical Android model/texture tests remain required.

## Repairs — 2026-12-27
- Before editing large parts of `site/index.html`, run `node --check` on each inline script; a text-replacement edit had removed about 110 lines and turned `$$(` into `$(`.
- `MainActivity` runs bridge operations on `bridgeExecutor`; post replies only through `postReply`.
- `WebViewerActivity`, `NativeImageActivity`, `NativeMediaActivity`, `HtmlAssetScanner`, `ReplayOriginHandler` and the `storage/` backends are compiled but not reachable: the manifest declares only `MainActivity`.
