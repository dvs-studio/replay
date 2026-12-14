# Android Device Test Plan

Status: HTML/JS syntax validation and icon asset generation passed locally on 2026-12-14 (`Android/site/index.html` script check via Node.js; adaptive/monochrome/notification drawables and 512px/mipmap PNGs verified). Native Gradle APK compilation was not run in this container (no JDK/Android SDK installed) and must be verified via `.github/workflows/build-android.yml`. No physical Android device, WebToApp, or web2apk builder test has been completed. The manual signed release workflow has not yet been dispatched.

## Install and launch
- Install the signed APK produced by Actions.
- Confirm app label and adaptive launcher icon.
- Launch on Android 7+ API 24 and a current System WebView device.
- Rotate portrait/landscape, background/restore, relaunch after force-stop.
- Verify status/navigation bars and Android back behavior.

## Read-only filesystem access
- Confirm no broad storage permission dialog appears and no MANAGE_EXTERNAL_STORAGE/write permission is declared.
- Pick a test folder and confirm the app can list and read nested files only inside that granted tree.
- Attempt traversal paths (../, encoded traversal, backslashes) and confirm they are rejected.
- Confirm release-folder-access removes the persisted read grant.

## Native file picker
- Select one image, several images, audio, video, GLB, FBX and an HTML document.
- Confirm WebChromeClient.onShowFileChooser returns one or multiple URI values.
- Cancel the picker and check callbacks are cleared.
- Test Downloads, Documents, SD card and cloud document providers.

## Folder access
- Open a folder using ACTION_OPEN_DOCUMENT_TREE.
- Browse root, nested folders and files.
- Confirm the selected HTML opens first when the folder includes one.
- Verify relative paths, such as index.html, css/site.css and img/header.png.
- Force-stop and relaunch; verify persisted SAF permission remains valid.
- Revoke permission and verify clear fallback.
- Test large folders against the scan cap and memory limits.

## Offline HTML viewer
Prepare a folder containing index.html, about.html, css/style.css, js/app.js, images/logo.png and a local font.
- Confirm index.html renders inside Replay.
- Verify local CSS, scripts, images, font and audio/video.
- Follow a local anchor to about.html.
- Confirm remote script, stylesheet, image and navigation URLs do not load.
- Confirm iframe cannot access parent DOM and cannot open popups.
- Test malformed HTML and missing local resources.
- Test modules, WASM, fetch/XHR and service workers as documented limitations. Do not weaken the sandbox.

## Media and 3D
- Image: PNG, JPEG, GIF, WebP, AVIF; fit, zoom, pan and rotate.
- Audio: MP3, AAC/M4A, WAV, FLAC/OGG where device codecs permit.
- Video: H.264 MP4 and WebM where supported.
- 3D: GLB, glTF dependencies, OBJ+MTL+textures, STL, PLY, FBX clips and BVH.
- Switch models repeatedly and observe WebGL context/memory cleanup.
- Test low-memory device with lowPower and pixel ratio cap enabled.

## Builder compatibility
WebToApp: import Android/site, use System WebView, enable Native Bridge and Folder capability, verify WtaDirectory. Disable Folder and check file-picker fallback. Repeat on GeckoView and record the folder helper limitation.

web2apk: publish Android/site with the Pages workflow; wrap its deployment URL; verify hosted page, file chooser and 3D viewer. Do not claim first-load offline behavior for the hosted URL route.

## Signing
- Run Build Replay Android with random signing twice and compare signer certificate fingerprints.
- Confirm the second random-key APK cannot update the first without uninstall.
- Add stable keystore secrets only in GitHub Settings → Secrets and variables → Actions; use stored signing and verify update behavior.
