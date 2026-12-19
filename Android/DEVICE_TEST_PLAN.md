# Android Device Test Plan

Status (2026-12-15): Android debug build, Android HTML/JS syntax validation, Three.js vendor generation and standalone rebuild passed in GitHub Actions for 113d20ec8db678fc2a95e02692cc9c37c7875c68. No physical Android device or external WebToApp/web2apk builder test has been completed. Treat provider-specific file operations, pinch gestures, material appearance, bone overlay, MediaStore permission combinations, video seeking and texture resolution as device acceptance tests, not as verified by CI.

## Install and launch
- Install the signed APK produced by Actions.
- Confirm app label and adaptive launcher icon.
- Launch on Android 7+ API 24 and a current System WebView device.
- Rotate portrait/landscape, background/restore, relaunch after force-stop.
- Verify status/navigation bars and Android back behavior.

## SAF file manager and controlled file operations
- Confirm there is no MANAGE_EXTERNAL_STORAGE or WRITE_EXTERNAL_STORAGE permission request.
- Pick a folder through ACTION_OPEN_DOCUMENT_TREE and grant read/write when the provider offers it; confirm the app can browse only inside that selected tree.
- Confirm list, open, and read operations work at the selected root and in nested directories.
- Rename a file and a folder; verify provider-supported names update in place and unsupported operations return a clear message.
- Copy a file, then copy a nested directory containing several files; verify destination content and names.
- Move a file and directory. Test providers supporting DocumentsContract.moveDocument and providers that require the explicit copy-then-remove fallback.
- Verify no standalone Delete action is present in the UI or bridge. Confirm a Move removes its source only after a successful copy when the provider lacks native move support.
- Test duplicate names, read-only folders, failed copy streams, moving/copying a folder into itself or a descendant, cloud providers and SD cards.
- Attempt traversal paths (../, encoded traversal, backslashes and null bytes) and confirm they are rejected.
- Revoke/release the folder grant and verify file-manager operations stop working until another folder is selected.

## Native file picker
- Select one image, several images, audio, video, GLB, FBX and an HTML document.
- Confirm WebChromeClient.onShowFileChooser returns one or multiple URI values.
- Cancel the picker and check callbacks are cleared.
- Test Downloads, Documents, SD card and cloud document providers.

## MediaStore discovery and folder scan
- On Android 12, grant READ_EXTERNAL_STORAGE only when prompted by Scan shared media; verify visible images, video and audio are indexed.
- On Android 13, grant each requested READ_MEDIA_IMAGES, READ_MEDIA_VIDEO and READ_MEDIA_AUDIO permission independently; verify partial permissions only expose accessible categories.
- On Android 14+, test full access and selected-photos/video access using READ_MEDIA_VISUAL_USER_SELECTED. Confirm permission changes are reflected on the next foreground scan.
- Verify MediaStore items preview using the virtual `/media/` origin and do not require a separate folder grant.
- Confirm documents, archives, fonts, model files and other non-media items remain discoverable through SAF folder browsing rather than MediaStore.

## Folder scan
- Open a folder using ACTION_OPEN_DOCUMENT_TREE.
- Browse root, nested folders and files; test the 6,000-entry scan cap and 2,500-entry single-folder display cap.
- Confirm native SAF folder scan indexes by virtual URL without materializing every media file into memory.
- Confirm the selected HTML opens first when the folder includes one.
- Verify relative paths, such as index.html, css/site.css and img/header.png.
- Force-stop and relaunch; verify persisted SAF permission remains valid.
- Revoke permission and verify clear fallback.
- Test large folders against the scan cap and memory limits.

## Android HTML project — external browser + localhost server
Prepare a selected SAF folder containing index.html, about.html, css/style.css, js/app.js, images/logo.png, a local font, a module script and a WASM asset.
- Open the folder in Replay, then open index.html from the folder browser.
- Confirm Replay starts a temporary server bound to 127.0.0.1 on an automatically selected port and launches the localhost URL in the external browser.
- Verify local CSS, scripts, modules, images, fonts, audio/video, WASM, relative links and root-relative links load from the selected SAF tree.
- Follow a local anchor to about.html and verify the external browser stays on the same localhost origin.
- Verify the HTML page is not rendered inside Replay's WebView and that returning to Replay shows the home screen rather than a blank HTML stage.
- Verify remote HTTP/HTTPS resources work under the external browser's own network policy; do not claim Replay scrapes or mirrors remote websites.
- Test malformed HTML, missing local resources, percent-encoded filenames, large media assets and byte-range video requests.
- Verify traversal paths cannot escape the selected SAF root and that only GET/HEAD are accepted.
- Confirm the temporary server stops when the Android Activity is destroyed. Repeat after process recreation and confirm a fresh server/port is started.
- Confirm opening a picker-only HTML file without a path inside the selected SAF folder gives a clear instruction to open it from the folder browser.


## Android UI button and interaction audit
- Verify menu open/close, every section header, every menu action, home open-file/open-folder/browser actions, browser search/sort/grid/list/add/clear, and file-manager actions.
- Verify all viewer controls: back, fullscreen, info, side-panel close, stereo options, play/pause, previous/next, timeline, volume, speed, image zoom/pan/rotate, panorama controls, and all 3D presentation/normal/animation/camera controls.
- Verify dialogs: display, interface, UI scale, gestures, performance, diagnostics, about, playlist creation and playlist actions.
- Cancel each Android picker and confirm no empty operation or stuck pending callback occurs.
- Open/close the menu and dialogs repeatedly; confirm no dead controls, duplicate listeners, or stuck overlay remains.

## Media and 3D
- Image: PNG, JPEG, GIF, WebP, AVIF; fit, zoom, pan and rotate.
- Audio: MP3, AAC/M4A, WAV, FLAC/OGG where device codecs permit.
- Video: H.264 MP4 and WebM where supported; test MediaStore playback, seeking and range behavior.
- Unsupported types: choose Ask each time, Open with external app, and Keep in Replay in Interface Settings. Confirm Android's chooser receives a read-granted content URI. Test Share separately.
- 3D: GLB, glTF external buffers/textures, FBX embedded/external textures, STL, PLY and BVH. Put textures beside the model, then test correct relative paths and intentionally stale/absolute paths to verify basename fallback scans the same folder. Confirm no remote model texture URL is fetched.
- OBJ: test OBJ+MTL material mapping, texture maps in the same folder, texture paths containing subfolders, and stale absolute/Windows texture paths. Verify same-folder basename fallback recovers stale references.
- Switch models repeatedly and observe WebGL context/memory cleanup.
- Test low-memory device with lowPower and pixel ratio cap enabled.

## Builder compatibility
WebToApp: import Android/site, use System WebView, enable Native Bridge and Folder capability, verify WtaDirectory. Disable Folder and check file-picker fallback. Repeat on GeckoView and record the folder helper limitation.

web2apk: publish Android/site with the Pages workflow; wrap its deployment URL; verify hosted page, file chooser and 3D viewer. Do not claim first-load offline behavior for the hosted URL route.

## Signing
- Run Build Replay Android with random signing and verify the generated PKCS12 keystore, alias, APK signature and certificate fingerprint. Random mode must use identical store/key passwords.
- Confirm the second random-key APK cannot update the first without uninstall.
- Add stable keystore secrets only in GitHub Settings → Secrets and variables → Actions; use stored signing and verify update behavior.


## New 3D and gesture regression tests

- Open an uncompressed GLB and a Draco-compressed GLB. Confirm the latter loads without an absent-decoder error in Android and root browser builds.
- Test GLB with external .bin buffer and sibling texture files, including a folder containing untyped sidecar files.
- Test an FBX ASCII and binary fixture, embedded and external textures, animation playback and model switching. Do not treat an FBX error mentioning Draco as proof that the FBX is Draco-compressed.
- Use a model with multiple material slots/groups. Confirm that each slot remains assigned to its original group.
- Test base colour, alpha/transparency, double-sided surfaces, normal/roughness/metalness maps, vertex colours and fallback materials.
- Load a skinned GLB and FBX. Confirm octahedral bone links and leaf markers follow animation and disappear cleanly after switching models.
- Test Mixamo/Rigify/Auto-Rig Pro retarget only after the supplied Mixamo fixture and target rigs are available. Record source rig, target rig and unmapped bones.
- On a touch device, pinch inward/outward continuously without reset. Release either finger first, release both, trigger pointer cancel, then begin a fresh one-finger orbit. Repeat after repeated model switches.
- On desktop, use wheel zoom and drag/orbit. Confirm zoom is applied once, not once by OrbitControls and again by Gesture.

## Android storage-root assessment (future feature)

- Verify ordinary SAF browsing works only within a user-selected persisted tree.
- On Android 11+, verify the picker prevents selection of restricted shared-storage roots and protected application directories.
- Do not mark root browsing complete through SAF if the system picker blocks that location.
- If a reviewed All files access implementation is later approved, test permission-denied and permission-granted paths, Settings return, app resume and removable-volume behavior. Confirm the app still browses the SAF tree when special access is denied.
- Keep standalone Delete absent throughout these tests.

## HTML browser and GLB transparency regression — 2026-12-17
- [ ] Open a SAF folder containing a multi-file HTML project with nested CSS, JS, ES modules, images, fonts, workers and WASM. Confirm every relative path loads from the selected tree.
- [ ] Navigate between sibling and parent HTML pages. Confirm browser Back and Reload work, and Home returns to Replay without clearing the selected file library.
- [ ] Open a remote HTTPS standalone page directly in the native URL bar. Confirm its CDN scripts, CSS, images, fonts and API requests load when Online is ON.
- [ ] Open a local page referencing a remote library. Confirm the request is blocked while Online is OFF and loads after enabling Online and reloading.
- [ ] Turn Online OFF while on a remote page. Confirm external resource reloads are blocked; verify Replay Home remains available.
- [ ] Confirm preview pages cannot access ReplayBridge, file://, content:// or unrestricted local paths.
- [ ] Close a preview to Replay Home and reopen it from Recent after process restart while the persisted SAF grant remains.
- [ ] Load a skinned model and verify Model only / Model + skeleton / Skeleton only; animate it and confirm the overlay follows the bones.
- [ ] Test GLBs using KHR_texture_basisu, EXT_meshopt_compression, alphaMode MASK and BLEND foliage cards. Confirm leaf textures and cut-outs render correctly in desktop, standalone and Android.
- [ ] Switch between these GLBs repeatedly and check that KTX2 workers, WebGL contexts, textures and bone geometry are disposed.

## HTML project and GLB foliage verification (2026-12-18)
1. Open a nested HTML page from an Android SAF folder. Confirm local CSS, JS, images, SVG, fonts and WASM load.
2. Confirm both `css/site.css` (document-relative) and `/css/site.css` (project-root-relative) resolve.
3. Open an HTML file whose name contains spaces, a plus sign, percent sign or non-ASCII characters; confirm all same-folder assets load.
4. With Online ON (automatically enabled for a new HTML project), confirm HTTPS and HTTP CDN assets load; toggle Online OFF and confirm remote requests are blocked while local assets continue.
5. Navigate between local HTML pages, use native Back, Recent, Home and Reload, and reopen a recent SAF file.
6. Open a GLB with a skinned mesh; confirm Model only / Model + octahedral skeleton / Skeleton only options are enabled and update with the model.
7. Open a foliage-heavy tree GLB; confirm leaf cards are double-sided and alpha-tested, then compare Android and desktop results. Check Model information for foliage materials repaired.
8. Test a folder exceeding 20,000 entries; confirm status reports the bounded preflight and unindexed files still load via SAF fallback.


## Additional acceptance tests — 2026-12-18
- Open an HTML project whose entry page is nested two or more folders deep; verify relative and root-relative CSS, JS modules, images, fonts and WASM requests use the loopback HTTP origin.
- Navigate between local HTML pages and verify Back, Home, Recent, URL, Go, Reload and Online controls.
- Verify a local video or other ranged asset can be requested with HTTP byte ranges and that the server remains bound to loopback only.
- Multi-select OBJ + one or more MTL files + texture images; verify automatic MTL matching and texture resolution. Also test missing sidecars, then use Add MTL / textures.
- Test 360° photo and video turntable on/off, speed changes, and interaction with manual camera movement.
- Test compressed GLB assets requiring Draco on physical Android, with both WebAssembly and JS decoder fallback environments.


## Android external-browser handoff + 360° viewer (2026-12-19)
1. Open a nested local HTML project from the Replay library. Confirm Replay starts the temporary loopback HTTP host and opens the project in the device's external browser rather than an in-app HTML viewer.
2. Verify relative and root-relative CSS, JS modules, images, fonts, WASM and other sibling assets load. Confirm online CDN resources work when online access is enabled by the project handoff policy.
3. Return from the external browser to Replay. Confirm the Replay library/interface is still present and usable; repeat the project open to confirm the temporary server can be reused.
4. Open both a 360° image and a 360° video. Confirm the turntable toggle is visible, responds without JavaScript errors, starts/stops rotation, and all speed choices change the rate. Rotate manually while spinning, pause/resume video, and background/restore the browser to confirm no large yaw jump occurs.
5. Confirm the Bootstrap Icons button assets render, including the turntable icon, and no native browser toolbar remains above Replay.
