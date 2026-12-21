# Replay Android — Dedicated Rebuild Conversation & Architecture Log

Scope: Standalone log documenting user requirements, design decisions, architecture choices, file inventory, and verification boundaries for the **Replay Android (`2.0.0`)** native rebuild.

---

## 1. User Directives & Clarifying Decisions

1. **Application Architecture (`Native Kotlin File Manager + WebView HTML/3D`)**
   - Build a genuine native Android application rather than an ordinary HTML wrapper page.
   - Keep `Android/` as the dedicated Android rebuild while leaving `Universal-Media-Player.html` as the canonical desktop reference.

2. **All Files Access & Safe File Operations**
   - Support full shared-storage root browsing (`/storage/emulated/0` plus mounted removable volumes) using `MANAGE_EXTERNAL_STORAGE` on Android 11+ (API 30+) and `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` on Android 7–10 (API 24–29), while keeping SAF (`ACTION_OPEN_DOCUMENT_TREE`) and scoped MediaStore fallback operational whenever special access is declined.
   - Enable **Rename**, **Copy**, and **Move** (atomic move plus verified buffered copy-with-`fd.sync()` then unlink across volume boundaries).
   - Keep **Delete permanently disabled** (`StorageBackend.DELETE_UI_ENABLED = false`): visible as a locked/disabled UI indicator with no delete backend, repository method, or WebView bridge endpoint.

3. **Serverless Offline HTML Runner & Dependency Reinterpretation**
   - **Zero local HTTP server**: no embedded HTTP server, no TCP port binding, no loopback server thread.
   - Implement `HtmlAssetScanner` in Kotlin to recursively inspect HTML projects (`<script>`, `<link>`, `<img>`, `<video>`, `<audio>`, `<iframe>`, `<a>`, `srcset`, inline `<style>`/`<script>`, CSS `@import`/`url()`, ESM `import`/`export`/`fetch`/`Worker`, and `.gltf` external resources) and surface discovered assets, missing files, and blocked remote URLs in an interactive Inspector sheet.
   - Serve the entire local hierarchy via `ReplayOriginHandler` using `WebViewAssetLoader` on `https://replay-files.invalid` (`/root/<volumeId>/...`, `/files/...`, `/media/...`) with strict same-origin CSP (`'wasm-unsafe-eval'`, `connect-src 'self' data: blob:`, `object-src 'none'`).

4. **Centered Default Multimedia Viewers & Full 3D Decoder Stack**
   - Images default to a centered native `ZoomableImageView` (`NativeImageActivity`), with pinch-zoom, double-tap fit/zoom, 90° rotation, and opt-in **360° VR View** button launching `WebViewerActivity`.
   - Video and audio default to a centered native Media3 ExoPlayer (`NativeMediaActivity`), with landscape fit, rotation/info sheet, Open With / Share, and opt-in **360° VR Video** handoff to `WebViewerActivity`.
   - Upgrade `Android/site/index.html` and `Android/site/JS/three/` to full Three.js r149 model technology parity:
     - **Draco** mesh decoding (`DRACOLoader` + `draco/gltf/*`)
     - **KTX2 / Basis Universal** GPU texture transcoding (`KTX2Loader` + `libs/basis/basis_transcoder.{js,wasm}`)
     - **Meshopt** geometry decompression (`MeshoptDecoder`)
     - **`RoomEnvironment` PMREM** studio HDR lighting
     - Multi-material PBR slot & alpha-mode preservation (`OPAQUE` / `MASK` / `BLEND`)
     - Octahedral bone overlay (`off` / `overlay` / `skeleton`) + glTF generator/extension diagnostics + root `syncCapabilityControls()` & `debounce()` repairs.

5. **Dedicated Android API Bookmarks & Implementation Logs**
   - Maintain `Android/API_AND_BOOKMARKS.md`, this `Android/ANDROID_CONVERSATION_LOG.md`, and keep all Android and root Markdown docs synchronized.

---

## 2. Implementation Chronology (2026-12-16 Build)

| Phase | Summary of Changes | Key Files |
|---|---|---|
| 1. Three.js r149 Vendor & Decoders | Vendored `KTX2Loader`, `MeshoptDecoder`, `RoomEnvironment`, and Basis transcoder WASM/JS; updated UMD generator and third-party notices. | `Android/site/JS/three/build-umd.py`, `three.umd.KTX2Loader.js`, `three.umd.MeshoptDecoder.js`, `three.umd.RoomEnvironment.js`, `libs/basis/*`, `THIRD_PARTY_NOTICES.md` |
| 2. Storage Backends & HTML Scanner | Implemented multi-backend repository (`AllFilesStorageBackend`, `SafStorageBackend`, `MediaStoreBackend`), `MimeSupport`, `HtmlAssetScanner`, `ReplayOriginHandler`, and `StorageBackend.DELETE_UI_ENABLED = false`. | `Android/native/app/src/main/java/com/dvstudio/replay/storage/*`, `html/*`, `model/FileModels.kt`, `util/ReplayLaunchExtras.kt` |
| 3. Native UI & Media Viewers | Built native Kotlin file manager with All Files Access banner, root/bookmark bar, list/grid views, search/sort, batch Copy/Move, disabled Delete control, plus centered `NativeImageActivity` (`ZoomableImageView`), `NativeMediaActivity` (Media3 ExoPlayer), and `WebViewerActivity` (`ReplayBridge`). | `MainActivity.kt`, `NativeImageActivity.kt`, `NativeMediaActivity.kt`, `WebViewerActivity.kt`, `FileManagerAdapter.kt`, `ZoomableImageView.kt`, `AndroidManifest.xml`, `build.gradle.kts`, `res/*` |
| 4. Android WebView 3D & Bridge Parity | Ported root 3D/control fixes (`debounce`, `syncCapabilityControls`, `Dialogs.restoreSession`, `#modelBoneSelect`, `setShading`, video/model cleanup), wired `KTX2Loader`/`MeshoptDecoder`/`RoomEnvironment`, integrated `getLaunchContext`, `scanHtmlDependencies`, `closeViewer`, and `/root/` sidecar resolution. | `Android/site/index.html` |
| 5. Documentation & Verification | Authored `API_AND_BOOKMARKS.md` and `ANDROID_CONVERSATION_LOG.md`, updated Android + root Markdown docs, audited Kotlin/XML files, ran CI script checks and DOM harness tests. | `Android/*.md`, `docs/*.md` |

---

## 3. Architectural Trade-offs & Known Boundaries

- **All Files Access + Least-Privilege Fallback**: `MANAGE_EXTERNAL_STORAGE` is declared to unlock `/storage/emulated/0` and removable volumes for root file management and multi-file offline HTML projects (matching standard Android file managers). If declined by the user, Replay never locks them out—SAF folder grants and MediaStore remain selectable inside the app. Play Store distribution still requires completing the Android All Files Access declaration form justifying core file-manager functionality.
- **No Delete Command**: Even under full `MANAGE_EXTERNAL_STORAGE`, standalone delete methods are omitted from `StorageBackend`, `StorageRepository`, and `ReplayBridge` by explicit user instruction. Only `move()` can unlink an already checksum/flush-verified destination copy across storage mounts.
- **Serverless Origin Constraints**: `ReplayOriginHandler` handles normal multi-page navigation, stylesheets, ESM modules, `fetch()`, WASM, JSON/glTF sidecars, audio, video, and images offline via `WebViewAssetLoader` with zero open network ports. Dynamic server-side scripting (PHP/Node) and external CDN calls remain blocked offline by CSP.
- **Skeleton Presentation Modes**: Three modes (`off`, `overlay`, `skeleton`) are active; two future special bone visualization styles remain marked with `TODO` pending explicit user visual specification.

---

## 4. Verification Ledger

- **Local Web Container Checks (Executed)**:
  - Python `HTMLParser` + Node `--check` syntax validation on all inline scripts in `Android/site/index.html` and all 14 `Android/site/JS/three/three.umd.*.js` bundles, plus `python3 -m py_compile Android/site/JS/three/build-umd.py`.
  - Node DOM-stub harness verification of `boot()`, `ReplayBridge` launch routing, `HtmlAssetScanner` inspection binding, `LibLoader` (`DRACOLoader`, `KTX2Loader`, `MeshoptDecoder`, `RoomEnvironment`), bone mode controls, and dialog/session recovery.
  - Exhaustive static source & XML/manifest/drawable reference audit across `Android/native/`.
- **CI / Device Boundary (Not Available in Container)**:
  - No JDK, Gradle, or Android SDK is installed in this web build container. Actual APK compilation (`gradle --no-daemon -p Android/native :app:assembleDebug` / `:app:assembleRelease`) and physical Android device testing must be executed via `.github/workflows/build-android.yml` and on hardware per `Android/DEVICE_TEST_PLAN.md`.
