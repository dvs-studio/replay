# Replay Android — API & Code Bookmarks

Version: `2.0.0` (2026-12-16)  
Package: `com.dvstudio.replay` · Application ID: `com.dvstudio.replay.android`  
Toolchain: JDK 17 · Gradle 8.9 · AGP 8.7.3 · Kotlin 2.0.21 · `compileSdk 35` · `minSdk 24`

---

## 1. Native Kotlin Module Map

| Package / Layer | File | Core Types & Responsibilities |
|---|---|---|
| Root Activities | `MainActivity.kt` | Native Android file manager: volume/root switching, quick bookmarks (`Root`, `Download`, `Documents`, `DCIM`, `Pictures`, `Movies`, `Music`), search/sort, list/grid views, single-item + multi-select batch Rename/Copy/Move, permanently disabled Delete badge/action, permission onboarding (`MANAGE_EXTERNAL_STORAGE` / SAF / scoped media), launcher for `NativeImageActivity`, `NativeMediaActivity`, and `WebViewerActivity`. |
| Root Activities | `NativeImageActivity.kt` | Centered default native image viewer backed by `ZoomableImageView`; supports pinch-zoom, double-tap fit/2.5× toggle, 90° rotate, Open With / Share, and explicit opt-in **360° VR View** handoff to `WebViewerActivity` (`WEB_MODE_PANO_IMAGE`). |
| Root Activities | `NativeMediaActivity.kt` | Centered default native Media3 ExoPlayer (`androidx.media3:media3-exoplayer:1.4.1`) video/audio viewer for `/root/`, SAF URIs, and MediaStore items; includes landscape full-bleed resize, rotation/info sheet, Open With / Share, and opt-in **360° VR Video** handoff to `WebViewerActivity` (`WEB_MODE_PANO_VIDEO`). |
| Root Activities | `WebViewerActivity.kt` | Hosts `Android/site/index.html` on `https://appassets.androidplatform.net/assets/index.html`, runs serverless `ReplayOriginHandler` on `https://replay-files.invalid`, injects `ReplayBridge` via `WebViewCompat.addWebMessageListener`, handles HTML Inspector sheet (`HtmlAssetGraph`), native `onShowFileChooser`, and fullscreen custom view callbacks. |
| Models (`model/`) | `FileModels.kt` | `StorageBackendType`, `FileCategory`, `SortOrder`, `FileCapabilities` (`deletePermitted = false`), `StorageVolumeRoot`, `FileEntry`, `PermissionSnapshot`, `TransferMode`, `PendingTransfer`, `OperationResult<T>`, `HtmlAssetGraph`. |
| Storage (`storage/`) | `StorageBackend.kt` | Common backend contract (`list`, `resolve`, `openInputStream`, `rename`, `copy`, `move`) + policy constant `DELETE_UI_ENABLED = false`. Intentionally declares **no** `delete` method. |
| Storage (`storage/`) | `AllFilesStorageBackend.kt` | Direct filesystem backend (`Environment.getExternalStorageDirectory()` + secondary mounted volumes under `/storage/*`) enabled via `MANAGE_EXTERNAL_STORAGE` (API 30+) or legacy storage grant (API 24–29). Supports directory/file rename, buffered copy with `fd.sync()`, atomic move, and verified cross-volume copy-then-unlink move fallback. |
| Storage (`storage/`) | `SafStorageBackend.kt` | Persisted `ACTION_OPEN_DOCUMENT_TREE` backend using `DocumentFile` & `DocumentsContract` capability flags (`FLAG_SUPPORTS_RENAME`, `COPY`, `MOVE`, `REMOVE`/`DELETE` used solely for explicit Move fallback). |
| Storage (`storage/`) | `MediaStoreBackend.kt` | Scoped MediaStore read-only index for images, video, and audio (handling API 33 granular permissions and API 34+ `READ_MEDIA_VISUAL_USER_SELECTED` partial grants). |
| Storage (`storage/`) | `StorageRepository.kt` | Facade coordinating `allFiles`, `saf`, and `mediaStore`, runtime permission checks (`hasAllFilesAccess`, `hasMediaPermission`, `hasPartialVisualMediaOnly`), cross-backend file streaming copies, `FileProvider` external sharing, and `virtualOriginUrlFor(entry)`. |
| Storage (`storage/`) | `MimeSupport.kt` | Extension classification (`IMAGE`, `VIDEO`, `AUDIO`, `MODEL_3D`, `HTML`, `OTHER`), MIME resolution (`js`/`mjs`/`cjs` → `text/javascript`, `.wasm` → `application/wasm`, `.ktx2` → `image/ktx2`, `.glb` → `model/gltf-binary`, `.gltf` → `model/gltf+json`), and path-traversal sanitizer (`sanitizeRelativePath`). |
| Offline HTML (`html/`) | `HtmlAssetScanner.kt` | Recursive local dependency crawler (up to 160 files, HTML depth 5, 1 MiB text read cap) indexing HTML `<script>`/`<link>`/`<img>`/`<video>`/`<audio>`/`<a>`/`<iframe>`/`srcset`, inline `<style>`/`<script>`, CSS `@import`/`url()`, ESM `import`/`export`/`fetch`/`Worker`, and `.gltf` external URI sidecars into `HtmlAssetGraph`. |
| Offline HTML (`html/`) | `ReplayOriginHandler.kt` | Serverless `WebViewAssetLoader` builder on `https://replay-files.invalid` serving `/root/<volumeId>/...`, `/files/...`, and `/media/...` streams with strict HTML CSP (`default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' blob: 'wasm-unsafe-eval'; connect-src 'self' data: blob:; object-src 'none'; form-action 'none'`). Zero TCP sockets or HTTP server threads. |
| UI (`ui/`) | `FileManagerAdapter.kt` | `RecyclerView` adapter supporting list & grid view modes, multi-select state, file size/type badges, and menu/long-press triggers. |
| UI (`ui/`) | `ZoomableImageView.kt` | Hardware-friendly custom `ImageView` with `Matrix` fit-center default, `ScaleGestureDetector`, drag pan, double-tap zoom toggle, and 90° incremental rotation. |
| Utilities (`util/`) | `ReplayLaunchExtras.kt` | Intent extra keys (`EXTRA_BACKEND`, `EXTRA_RELATIVE_PATH`, `EXTRA_VOLUME_ID`, `EXTRA_ABS_OR_URI`, `EXTRA_NAME`, `EXTRA_MIME`, `EXTRA_SIZE`, `EXTRA_MODIFIED`, `EXTRA_MODE`, `EXTRA_PANO_DEFAULT`) and launch mode constants (`WEB_MODE_MODEL`, `WEB_MODE_PANO_IMAGE`, `WEB_MODE_PANO_VIDEO`, `WEB_MODE_HTML`, `WEB_MODE_WORKSPACE`). |

---

## 2. Storage Policy & Safety Invariants

- **Delete Policy Gate**: `StorageBackend.DELETE_UI_ENABLED = false` and `FileCapabilities.deletePermitted = false`.
  - No `delete` method exists on `StorageBackend`, `StorageRepository`, or `ReplayBridge`.
  - `MainActivity` shows Delete only as a permanently disabled control/explanation so users see it is intentionally locked off.
  - Cross-volume `move(...)` unlinks a source file only after the destination stream is written and `fd.sync()` succeeds.
- **Origin Isolation**:
  - Privileged UI & JS-to-Kotlin bridge run solely on `https://appassets.androidplatform.net` (main frame only).
  - Offline HTML pages and local project assets render under `https://replay-files.invalid` via `ReplayOriginHandler`. The preview origin receives read-only asset streams and has zero access to `ReplayBridge`.
  - `WebSettings.allowFileAccess` and `WebSettings.allowContentAccess` remain `false`.

---

## 3. Native-to-Web Bridge API (`ReplayBridge` / `window.ReplayDirectory`)

Transport: `WebViewCompat.addWebMessageListener(webView, "ReplayBridge", setOf("https://appassets.androidplatform.net"), ...)`  
Message envelope: `{ "id": <string>, "method": <string>, "args": <object> }`  
Reply envelope: `{ "id": <string>, "result": <object> }`

| Method | Request `args` | Result Payload |
|---|---|---|
| `getLaunchContext` | `{}` | `{ ok, hasLaunch, mode, panoDefault, deleteDisabled: true, allFilesGranted, entry?: { backend, volumeId, relativePath, name, mime, size, virtualUrl }, htmlGraph?: HtmlAssetGraph }` |
| `scanHtmlDependencies` | `{ backend?, volumeId?, relativePath }` | `{ ok: true, graph: HtmlAssetGraph }` |
| `closeViewer` | `{}` | Finishes `WebViewerActivity` (`{ ok: true }`) back to native `MainActivity`. |
| `directoryInfo` | `{}` | `{ ok: true, granted, readOnly, writable, backend, deleteDisabled: true, name }` |
| `pickDirectory` | `{}` | Triggers `ACTION_OPEN_DOCUMENT_TREE` and resolves after user grants/cancels (`{ granted, readOnly, writable, name }`). |
| `listDirectory` | `{ path }` | `{ ok: true, entries: [...], truncated }` (capped at 2,500 entries per listing). |
| `readDirectoryFile` | `{ path, offset?, length? }` | `{ ok: true, size, length, eof, data }` (Base64 chunk capped at 256 KiB per read). |
| `renameDirectoryItem` | `{ path, newName }` | `{ ok: true, path, name, uri }` (fails cleanly with `PERMISSION_DENIED` on read-only backends). |
| `copyDirectoryItem` | `{ path, destination, newName? }` | `{ ok: true, path, name }` |
| `moveDirectoryItem` | `{ path, destination }` | `{ ok: true, path, name }` |
| `openExternalFile` | `{ path }` | Launches `Intent.createChooser(ACTION_VIEW, ...)` with `FLAG_GRANT_READ_URI_PERMISSION`. |
| `shareDirectoryFile` | `{ path }` | Launches `Intent.createChooser(ACTION_SEND, ...)`. |
| `requestMediaIndex` | `{}` | Queries `MediaStoreBackend` (`ok, count, items`). |
| `releaseDirectory` | `{}` | Releases persisted SAF tree grant (`{ ok: true, released: true }`). |

---

## 4. `Android/site/index.html` Code Bookmarks (`/*@@NAME@@*/`)

### Stylesheet Markers
- `@@RESET_AND_TOKENS@@` — Design tokens, safe-area padding, `@media` touch floors, `:disabled` button states.
- `@@UTILITIES@@` — Utility flex/scroll/hidden helpers.
- `@@APP_SHELL@@` — Viewport shell (`#app`), header, drawer backdrop, scroller rules.
- `@@HOME_HERO@@`, `@@MEDIA_GRID@@`, `@@BROWSER_TOOLBAR@@`, `@@MENU_DRAWER@@` — Library home, gallery grid cards, drawer controls.
- `@@REVIEW_LAYER@@`, `@@REVIEW_TOPBAR@@`, `@@CONTROLLER (lower third)@@`, `@@SIDE_PANEL@@`, `@@DIALOGS@@`, `@@TOAST & OVERLAYS@@`, `@@RESPONSIVE@@` — Fullscreen viewer shell and controller chrome.

### JavaScript Markers
- `@@CONFIG@@` — `VERSION = '2.0.0'`, `BUILD_DATE = '2026-12-16'`, format sets (`IMG_EXT`, `VID_EXT`, `AUD_EXT`, `HTML_EXT`, `MODEL_EXT`), `THREE_UMD` loader URLs (`RoomEnvironment`, `KTX2Loader`, `MeshoptDecoder`, `DRACOLoader`, `GLTFLoader`, `FBXLoader`, `BVHLoader`, `OBJLoader`, `MTLLoader`, `STLLoader`, `PLYLoader`, `TDSLoader`, `LWOLoader`, `OrbitControls`), `DRACO_PATH`, `BASIS_PATH: 'JS/three/libs/basis/'`.
- `@@STATE@@` — App state, queue/playlist/recents, `viewMode`, `settings`, `urlRegistry`.
- `@@UTIL@@` — `el()`, `debounce()`, size/time formatting, extension helpers.
- `@@DIAGNOSTICS@@` — `Diag.check()` detecting WebGL, `maxTex`, `AudioContext`, codecs, `showDirectoryPicker`, `WtaDirectory`, `ReplayBridge`, device memory.
- `@@LIBLOADER@@` — Dynamic script loader + `ensureThree()`, `ensureUMD()`, `ensureDraco()`, `ensureKTX2(renderer)`, `ensureMeshopt()`, plus `installReplayDirectoryAdapter()` mapping `/root/<volumeId>/...`, `/files/...`, and `/media/...` URLs and wrapping `ReplayBridge`.
- `@@MEDIA_MODEL@@` — Entry normalization (`addFilesFromList`, `addNativeUrlEntries`) + `exitReviewAndClear()`.
- `@@TEMP_GALLERY_CACHE@@` — Bounded IndexedDB cache (`ump_replay_temp_gallery`, 64 MiB single item / 180 MiB total / 24h) for web-picked items only; native `/root/`, `/files/`, and `/media/` URLs bypass duplication.
- `@@THUMBNAILS@@`, `@@BROWSER_UI@@`, `@@MENU@@`, `@@UISCALE@@`, `@@GESTURES@@` — Library UI & multi-touch pinch/drag engine.
- `@@VIEWER_BASE@@` — `ViewerHost`, fullscreen, chrome auto-hide, `syncCapabilityControls()`.
- `@@CONTROLLER_BUILD@@` — Dynamic lower-third controller bar, `#modelBoneSelect`, `#modelCameraSelect`, `#shadeSeg`, `#btnModelTurntable`, `#btnModelAnimation`.
- `@@SIDE_PANEL@@`, `@@VIEWER_IMAGE@@`, `@@VIEWER_HTML@@`, `@@VIEWER_AV@@`, `@@VIEWER_PANO@@` — Image viewer, offline HTML sandbox iframe (`ReplayOriginHandler` + `scanHtmlDependencies`), AV player, equirectangular 360° viewer.
- `@@VIEWER_MODEL@@` — Full 3D pipeline: `RoomEnvironment` PMREM studio lighting, `DRACOLoader` + `KTX2Loader` + `MeshoptDecoder` registration on `GLTFLoader`, `createNativeLoadingManager` sidecar + same-folder basename recovery, `prepareMaterials` (alpha-mode + texture-slot preservation), octahedral bone overlay (`off`/`overlay`/`skeleton`), `gltfAssetInfo` extension diagnostics, `setShading`, `frameCamera`, `startLoop`, and resource disposal.
- `@@STEREO@@`, `@@PLAYER_CORE@@`, `@@DIALOGS@@`, `@@BOOT@@` — Stereoscopic split, `openEntry()`, `stepMedia()`, `Dialogs.restoreSession()`, and `boot()` launch-context auto-open.

---

## 5. Three.js r149 Vendor Assets (`Android/site/JS/three/`)

Generated and pinned via `Android/site/JS/three/build-umd.py`:
- Core & controls: `three.min.js`, `three.umd.OrbitControls.js`
- Geometry / mesh / animation loaders: `three.umd.GLTFLoader.js`, `three.umd.OBJLoader.js`, `three.umd.MTLLoader.js`, `three.umd.STLLoader.js`, `three.umd.PLYLoader.js`, `three.umd.TDSLoader.js`, `three.umd.LWOLoader.js`, `three.umd.IFFParser.js`, `three.umd.FBXLoader.js`, `three.umd.BVHLoader.js`
- Compression & lighting decoders: `three.umd.DRACOLoader.js` (`JS/three/draco/gltf/*`), `three.umd.KTX2Loader.js` (`JS/three/libs/basis/basis_transcoder.{js,wasm}`), `three.umd.MeshoptDecoder.js`, `three.umd.RoomEnvironment.js`
