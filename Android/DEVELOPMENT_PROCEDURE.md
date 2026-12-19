# Replay Android — Development and Rebuild Procedure

Status: implemented Android source project (Kotlin host + separate HTML/JS client). Android debug APK build and JavaScript/vendor checks passed in GitHub Actions on 2026-12-15. Physical-device and external wrapper acceptance tests remain open. The desktop Surface normals selector added on 2026-12-16 is not yet ported to Android.

## 1. Product scope and architecture

Replay Android is a real Android APK built as a Kotlin application with an Android WebView media interface. It is not merely a web shortcut. The Kotlin host owns Android lifecycle, document-provider access, permissions, media indexing, URI grants, and system-app handoff. The HTML/CSS/JavaScript client owns the media-browser interface and viewer presentation.

| Layer | Location | Responsibility |
|---|---|---|
| Android host | Android/native/ | Activity, WebView, Android intents, SAF, MediaStore, URI grants, native file operations |
| Android app UI | Android/site/index.html | Gallery, file manager, settings, image/audio/video/HTML/3D viewers |
| Android vendor runtime | Android/site/JS/ | Local Three.js r149 add-ons, animation loaders, icon/font assets |
| Desktop reference app | Universal-Media-Player.html | Canonical root browser version; do not replace with the Android clone |
| Standalone desktop app | Universal-Media-Player-Standalone.html | Generated single-file desktop build |
| Android release workflow | .github/workflows/build-android.yml | Syntax validation, Gradle build, optional release signing |
| Three.js vendor workflow | .github/workflows/vendor-three.yml | Pinned loader generation, standalone rebuild, Android vendor sync |

The Android UI is a separate maintained copy. Do not blindly overwrite Android/site/index.html with the desktop root file: doing so loses the Android-only ReplayBridge, SAF path resolver, virtual resource origin, and Android-specific controls. When shared viewer logic changes, port the change deliberately to both copies and run both relevant workflows.

## 2. Pinned build toolchain

Current project configuration:

- Android Gradle Plugin: 8.7.3
- Kotlin Android plugin: 2.0.21
- Gradle: 8.9
- JDK: 17
- Compile SDK / Android SDK Platform: 35
- Android Build Tools: 35.0.0
- Minimum SDK: 24
- AndroidX WebKit and DocumentFile are declared by the Android app module.

Use the exact pinned versions. Do not silently upgrade Gradle, AGP, Kotlin, compile SDK, or runtime libraries as a way to suppress an error. First classify the failing layer and inspect its diagnostic.

### Open in Android Studio

1. Check out dvs-studio/replay and open the project at Android/native/ (not the repository root and not Android/site/).
2. Install JDK 17 and Android SDK Platform 35 plus Build Tools 35.0.0 through Android Studio SDK Manager.
3. Allow Gradle sync using the versions in Android/native/build.gradle.kts and Android/native/settings.gradle.kts.
4. Confirm the app module resolves before changing application code.
5. Run the app debug build on an emulator or physical device.

The repository currently uses the CI-installed Gradle 8.9 command rather than relying on a committed Gradle wrapper. When adding a wrapper, pin it to 8.9 and commit the wrapper scripts and wrapper JAR together; do not commit a locally generated, unpinned distribution.

### Reproducible command-line build

From the repository root, with JDK 17, Android SDK, platform 35, and build-tools 35.0.0 installed:

~~~bash
gradle --no-daemon -p Android/native :app:clean
gradle --no-daemon -p Android/native :app:assembleDebug
~~~

Expected debug APK:

~~~text
Android/native/app/build/outputs/apk/debug/app-debug.apk
~~~

Build the unsigned release package:

~~~bash
gradle --no-daemon -p Android/native :app:assembleRelease
~~~

Expected unsigned release APK:

~~~text
Android/native/app/build/outputs/apk/release/app-release-unsigned.apk
~~~

For routine source work, build debug first. Use the repository's manual GitHub Actions workflow for the release signing path.

## 3. CI, release signing and artifacts
### Random-signed release run checklist

For the requested one-off installable release artifact, open the repository Actions tab, select **Build Replay Android**, choose **Run workflow** on `main`, and leave `signing_mode` set to `random`. This must be a `workflow_dispatch` event; a push-triggered run intentionally builds only the debug APK and does not execute signing or upload a release artifact.

Expected successful sequence:
1. Android HTML and vendor JavaScript validation.
2. `assembleRelease` creates `app-release-unsigned.apk`.
3. The workflow creates a fresh temporary PKCS12 signing key for this run.
4. `zipalign` and `apksigner sign` produce `Replay-Android-signed.apk`.
5. `apksigner verify --verbose --print-certs` verifies the certificate.
6. The run uploads artifact `replay-android-signed-<run number>` containing the APK and `SHA256SUMS.txt`.

If a step fails, capture its complete job log and failing step name in the handoff before changing source. A fresh random key is intentionally not persisted; every run produces a different signing identity.


Workflow: .github/workflows/build-android.yml.

- Pushes and pull requests affecting Android/** run inline HTML/JavaScript syntax checks, generated Three.js loader syntax checks, and a debug APK compile.
- Manual workflow_dispatch builds a release APK and signs it.
- signing_mode=random is the default. It produces a fresh temporary PKCS12 key for that run.
- signing_mode=stored requires GitHub Actions secrets: ANDROID_KEYSTORE_B64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, and optionally ANDROID_KEY_PASSWORD.

A random-signing APK is not an update-compatible replacement for another run's random key. For repeatable installation updates, use a securely backed-up stored key. Never commit a keystore, store password, private key, or signing secret.

After a release run, inspect the artifact, SHA-256 file, and apksigner certificate verification. The CI debug compile does not produce a signed release APK.

## 4. Android storage access architecture

Do not model Android storage as an unrestricted filesystem path. Most modern Android document providers expose opaque content URIs, and the provider is authoritative about available operations.

Replay should keep three backends distinct:

1. Storage Access Framework (SAF): user-selected document or folder trees, including ordinary files, documents, 3D assets, archives and local HTML projects.
2. MediaStore: shared image, video and audio collections exposed under the permissions appropriate to the Android version.
3. Optional All files access backend: a separately gated implementation for a qualifying file-manager core use case. This is not enabled by the current baseline and must not be treated as the default.

The native Kotlin layer should expose narrow operations to the UI, not a raw filesystem API. Store stable URI/document identifiers and metadata; use ContentResolver streams or file descriptors for data. Do not derive a raw disk path from a content URI.

### SAF file selection and folder grants

- Use ACTION_OPEN_DOCUMENT for individual files and support multiple selection when the WebView requests it.
- Use ACTION_OPEN_DOCUMENT_TREE for folder navigation.
- Persist only the read/write grant flags actually returned by Android.
- Save the tree URI and the granted flags, and re-check the persisted permission on app resume and after process recreation.
- The currently selected folder is the security boundary for folder listing and sidecar resolution.
- The native single-file WebView chooser must use a broad document MIME intent for mixed extension-only types such as GLB, FBX and HTML. A photo-only inferred MIME must not hide model files.
- Keep the web file-input fallback available when the native bridge is disabled.

On Android 11 (API 30) and later, SAF intentionally blocks selecting the internal shared-storage root, reliable SD-card roots, and the Download directory through ACTION_OPEN_DOCUMENT_TREE. It also blocks access to Android/data and Android/obb through the affected document-picker flows. Therefore the ordinary folder-grant route cannot promise access to every root location on every device.

### Optional All files access

If unrestricted shared-storage navigation is essential to Replay's primary purpose as a file manager, assess MANAGE_EXTERNAL_STORAGE as a separate, optional backend:

1. Demonstrate that SAF and MediaStore cannot provide the required core file-manager workflow.
2. Keep the app usable with SAF and MediaStore when the special access is not granted.
3. Explain the requested access in the app before opening Android's Special app access page.
4. Declare the permission only for the eligible build and check Environment.isExternalStorageManager() after returning from Settings. Where relevant, check the overload for the specific storage path.
5. Use Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION to open the app-specific settings page, and handle devices where no matching Settings activity exists.
6. Re-check the permission every time the app resumes; never persist a cached boolean as the truth.
7. Do not make app startup, media playback, file picker, or basic SAF browsing depend on the special access.
8. Before publishing through Google Play, submit the required Permissions Declaration Form and explain why SAF/MediaStore are insufficient. Google Play treats this as sensitive, restricted access and can reject an unjustified declaration.

This is not implemented by the current code change. Do not add the permission to the manifest or prompt users for it without a reviewed product decision and Play policy assessment. Never claim that it bypasses every Android restriction; app-specific private directories and provider policies remain protected.

### Provider-aware file operations

Query each document's DocumentsContract.Document.COLUMN_FLAGS before enabling an operation. In particular, inspect FLAG_SUPPORTS_RENAME, FLAG_SUPPORTS_COPY, FLAG_SUPPORTS_MOVE, FLAG_SUPPORTS_REMOVE, FLAG_SUPPORTS_DELETE, and directory-create support. Providers differ: local storage, SD cards, cloud drives and corporate providers do not expose identical capabilities.

- Rename: call the provider's rename operation only when advertised; refresh the parent listing and metadata afterwards.
- Copy: use a provider-native copy when supported. Otherwise stream from the source to a newly created destination document with bounded buffers, cancellation and progress reporting.
- Move: use provider-native move when supported. Otherwise, only for an explicit user-confirmed Move action, copy the entire item successfully, verify the destination, and then remove the source only if its provider advertises the required remove/delete capability. If source removal is unsupported or fails, report that the copy succeeded but the source remains.
- Directories: prevent copying/moving a directory into itself or a descendant; enforce recursion depth and item-count limits; handle duplicate names explicitly.
- Unsupported provider features: disable the individual action or return a clear unsupported result. Do not attempt permission or provider bypasses.

### Hidden Delete action

The current product deliberately exposes no standalone Delete command in the file manager and no Delete method through the page bridge. Keep this invariant in all future UI and bridge work. The internal provider capability model may recognize that a provider supports deletion so that a carefully implemented Move fallback can reason about source removal, but do not expose a standalone Delete button/menu item/API to the HTML page.

Keep a single explicit feature gate such as DELETE_UI_ENABLED = false if a future design needs a central policy switch. The default must remain false. Do not add a visible trash icon, context-menu deletion, keyboard deletion, or accidental delete through a file-row action. A future deletion feature requires a separate user-approved task, explicit confirmation, and updated test coverage.

## 5. File manager implementation procedure

Treat the file manager as a native-backed capability system rather than a web page that assumes direct access to arbitrary paths.

Recommended components:

- StorageBackend interface for query/list/open/read/metadata and provider capability reporting.
- SafStorageBackend for persisted tree and document URIs.
- MediaStoreBackend for permitted public image/audio/video collections.
- Optional AllFilesStorageBackend behind the separate special-access decision above.
- FileEntry model containing stable ID/URI, display name, MIME, extension, size, modified time, relative path, directory flag, source backend and capability flags.
- A navigation state containing current root, breadcrumbs, sort order, view mode, selection, search query and grant status.
- Repository/use-case layer for list, open, preview, rename, copy, move, share and open-with.
- UI layer for list/grid, selection, progress, empty/loading/error states and settings.

Implementation order:

1. Implement and test provider listing and stable IDs.
2. Implement file and directory navigation, breadcrumbs, sorting and search without eagerly reading file contents.
3. Implement metadata and preview routing by file type.
4. Implement read streams and cache policies with progress/cancellation.
5. Add rename and copy using advertised provider capability flags.
6. Add Move using native move or the verified copy-then-remove fallback.
7. Add external Open with and Share through ACTION_VIEW and ACTION_SEND, including read URI grants.
8. Keep unsupported files visible in the browser; present configurable Open with / Share behavior rather than pretending the app can preview every type.
9. Test permission revocation, provider disappearance, removable storage removal, duplicate names, partial downloads and large folders.

Do not scan the entire device recursively by default. Make scans user-directed and bounded, and keep UI responsive by paging or batching provider results.

## 6. Cache and preview pipeline

The current web layer uses a bounded temporary IndexedDB cache for eligible user-selected File objects before the preview is mounted:

- Single item cache ceiling: 64 MiB.
- Total temporary cache ceiling: 180 MiB.
- Maximum items: 120.
- Retention: 24 hours.
- Larger direct-preview files bypass this IndexedDB cache to avoid forcing a large copy into browser storage.
- Native SAF and MediaStore items use their native virtual resource URLs and should not be duplicated into the web cache just to open them.

The preview entry point waits for an eligible item's cache task before mounting it. A preview sequence token prevents an old asynchronous load from replacing a newer selection or reopening a viewer after the user exits.

For future native disk caching, use the app's internal cache directory and a bounded LRU policy. Use a stable cache key based on source URI/document ID plus observable metadata (size, modification time, provider version where available). Make cache writes cancellable, clean stale entries, never modify the source file, and report cache failure separately from source-read failure. A cache miss must remain a valid preview path.

For large videos and models, prefer streaming/range-aware access or decoder-supported file descriptors rather than materializing the whole asset in JavaScript memory. Profile memory and WebGL allocations on real devices.

## 7. Local HTML and linked-file browsing

The Android native shell serves the selected SAF tree through the reserved virtual HTTPS origin described in LOCAL_HTTP_ORIGIN_DESIGN.md. Keep it separate from the privileged appassets origin.

- Discover HTML documents only within the current selected folder tree.
- Resolve relative anchors, stylesheets, scripts, images, fonts, media and glTF sidecars relative to the selected tree.
- Open a local relative HTML anchor in Replay's HTML viewer rather than sending it to a remote browser.
- External HTTP/HTTPS links must follow a deliberate external-link policy; do not recursively crawl them or include remote content in the local cache.
- Validate normalized relative paths and reject traversal, encoded traversal, null bytes, unexpected backslashes and attempts to escape the granted tree.
- Keep the preview sandbox, origin separation and CSP. The preview document may read selected assets but must not call privileged rename/copy/move APIs.
- The native virtual origin is designed for same-origin local resources, module assets, fetch/XHR and WASM where the MIME/resource handler supports them. Verify these on device. Service workers and arbitrary web applications are not assumed to work.
- WebToApp and simple browser wrappers retain a static-asset fallback and do not inherit Replay's native SAF origin.

Do not loosen CSP or iframe sandbox attributes just to make an external example page work. Add a narrowly scoped local resource type and test it instead.

## 8. 3D model, material and animation pipeline

Pinned runtime: Three.js r149, with locally generated classic-script loader wrappers. The root workflow builds the desktop standalone version and synchronizes required vendor outputs into Android/site.

Current viewer formats include GLB/glTF, OBJ/MTL, STL, PLY, FBX, BVH, 3DS and LWO. Exact behavior differs by parser:

- GLB/glTF supports scenes, embedded content, animation clips, cameras and model sidecars where resources are available.
- Draco-compressed glTF/GLB requires the explicit DRACOLoader registration and its matching JS/WASM decoder assets. This has now been added to the pinned r149 vendor workflow, root viewer, standalone build, and Android vendor copy.
- FBX loading is handled by FBXLoader, not by Draco. A Draco error reported while loading an FBX should be traced to the actual request stack; FBX materials, embedded/external textures, binary/ASCII revision and parser compatibility are separate concerns.
- OBJ uses its material-library and texture dependencies; STL/PLY are primarily geometry formats; BVH is an animation hierarchy format, not a model interchange format.
- Preserve material arrays and geometry group slots. Keep native supported Standard/Physical/Basic materials. Convert unsupported Phong/Lambert/custom shader materials only to a clearly identified PBR-style fallback while preserving texture slots and relevant parameters where possible.
- The viewer now builds octahedral links between detected bones and small octahedral leaf markers for imported skeletons, updating them from animated world transforms. This is a visualization overlay, not a rig-retarget system.

Do not promise universal material parity. glTF and FBX can represent features that a particular renderer, Three.js revision, loader, device GPU or source export cannot render identically. The pinned r149 GLTFLoader has Draco added in this change; KTX2/Basis textures and Meshopt compression need their matching decoder/transcoder integrations before those variants can be declared supported. Custom node graphs and application-specific shader networks may need conversion or a source-application export.

### Rig naming and retargeting roadmap

A future retarget layer should not simply match bone names. Use a canonical anatomy map and alias registry for Mixamo, Rigify, Auto-Rig Pro and other known naming families. Normalize namespaces/prefixes, side markers and deform/control/helper prefixes, then validate parent hierarchy, left/right mapping, hips/root, spine, limbs, hands, feet, rest pose, local axes and translation scale.

The retargeter must build source-to-target rest-pose correction transforms, account for differing bone roll and local axes, separate root motion from limb motion, and expose unmapped/ambiguous bones to the user. Keep the imported source skeleton unchanged. Provide a mapping preview and allow the user to confirm or edit ambiguous matches.

Do not implement a name-only automatic retarget and claim compatibility. A supplied Mixamo character is required to calibrate the first reference mapping; test at least one target Rigify and one Auto-Rig Pro rig before making support claims. Until those fixtures are provided and verified, this remains a planned feature.

## 9. Android rebuild roadmap for AI Studio

AI Studio should work in short, verifiable phases and keep the existing Kotlin + HTML architecture unless a source-audited reason requires a redesign.

### Phase A — baseline and source audit
- Read Android/AGENT_HANDOFF.md, this procedure, Android/LOCAL_HTTP_ORIGIN_DESIGN.md, Android/DEVICE_TEST_PLAN.md, docs/AGENTIC_HANDOVER.md, and docs/IMPLEMENTATION.md.
- Record branch/head, toolchain versions, existing bridge APIs, manifest permissions and workflow state.
- Build debug APK before changing anything; capture current logs.

### Phase B — native file manager
- Consolidate SAF, MediaStore and optional all-files access behind storage backends.
- Preserve URI grants and tree scoping. Test root navigation only where platform grants allow it.
- Add robust listing, breadcrumbs, search, sort, selection, multi-select and cancellable batch copy/move/rename.
- Keep Delete hidden and absent from the page bridge.
- Add capability-aware error messages and tests for local, removable and cloud providers.

### Phase C — preview, cache and HTML
- Make cache policy observable, bounded and cancellable; stream big files.
- Ensure model and HTML sidecars retain relative paths.
- Add local HTML search/navigation within the granted tree with path traversal protection.
- Preserve the isolated preview origin and CSP. SAF-backed Android HTML opens as a top-level native WebView document, not a sandboxed iframe. Remote resources remain opt-in through the Android Online toggle; no automatic site crawling or mirroring.

### Phase D — 3D viewer
- Test uncompressed and Draco GLBs; embedded and external glTF textures/buffers; FBX ASCII/binary samples; OBJ/MTL texture paths; PLY/STL; BVH motion.
- KTX2/Basis and Meshopt are pinned to the same Three.js r149 release as GLTFLoader. Register both decoders in desktop and Android, embed Basis JS/WASM in the standalone, and test required extensions plus alpha-mask/blend foliage.
- Test multiple material slots, alpha modes, vertex colour, physical-material parameters, embedded cameras and multiple animation clips.
- Verify octahedral bone overlay performance and disposal on device.
- Do not begin production retargeting until the Mixamo and target-rig fixtures are available.

### Phase E — real Android integration
- Test Android 7/API 24 through current Android, with emphasis on API 30 SAF restrictions, API 33 granular media permissions and API 34 selected-photo access.
- Test rotation, app background/restore, process death, WebView updates, file picker cancellation and permission revocation.
- Test storage providers, SD card, cloud provider, large files and low-memory devices.
- Verify the release signing workflow and update compatibility with a stored key.

### Phase F — closeout
- Run both Android build and Three vendor workflows.
- Update the implementation status, changelog, handover and device test plan.
- List CI evidence separately from physical-device acceptance.
- Never mark an item complete merely because code compiles.

## 10. Required acceptance checklist

- [ ] Debug APK compiles from a clean checkout.
- [ ] Release APK signs and certificate verifies.
- [ ] Open Files selects image, audio, video, HTML, GLB, FBX and multiple files.
- [ ] Open Folder persists and restores a user-granted SAF tree.
- [ ] Browse root of the selected tree, nested folders, SD-card tree where allowed, and provider limitations clearly.
- [ ] Rename/copy/move work only where provider capabilities allow them.
- [ ] No standalone Delete UI or page-bridge method exists.
- [ ] Cache occurs before selected-file preview within configured limits; large/native paths bypass safely.
- [ ] Local HTML links/resources resolve only within the selected tree; traversal and remote crawling are blocked.
- [ ] Draco and uncompressed GLB both load; external sidecars resolve from the selected folder.
- [ ] FBX, OBJ/MTL, STL, PLY and BVH fixtures load as documented.
- [ ] Material arrays, transparency, textures and fallback are visually checked.
- [ ] Bone overlay follows animation without leaking WebGL resources.
- [ ] Pinch zoom, one-finger orbit, mouse wheel, pointer-cancel and repeated model switching work without reset.
- [ ] All buttons and menu actions have working outcomes on an actual device.
- [ ] Physical Android, WebToApp and web2apk tests are recorded separately from CI.

## 11. Official platform references

- Android Storage Access Framework and document access: https://developer.android.com/training/data-storage/shared/documents-files
- Android 11 storage and document-picker restrictions: https://developer.android.com/about/versions/11/privacy/storage
- Environment.isExternalStorageManager: https://developer.android.com/reference/android/os/Environment#isExternalStorageManager()
- Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION: https://developer.android.com/reference/android/provider/Settings#ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
- Google Play All files access policy: https://support.google.com/googleplay/android-developer/answer/10467955
- DocumentsContract document capability flags: https://developer.android.com/reference/android/provider/DocumentsContract.Document
- Android 14 selected photo/video access: https://developer.android.com/about/versions/14/changes/partial-photo-video-access
- Three.js GLTFLoader and decoder registration: https://threejs.org/docs/pages/GLTFLoader.html

These links are implementation references; always re-check current platform and Play requirements before a production release.


## Android viewer parity and random-signed push builds
The Android site remains an independent mobile UI, but it now includes the desktop surface-normal workflow in the model control shelf (Mesh normals / Smooth / Flat, optional crease threshold and imported hard-normal seam preservation). Model controls expose stable identifiers and live toggle state.

The HTML workspace is served through the isolated `replay-files.invalid` virtual HTTPS origin. For HTML, CSS, JavaScript/module, JSON/map, SVG, font and WASM sidecars, extension-based MIME mappings take precedence over unreliable storage-provider labels. The `nosniff` header and offline-only CSP remain enabled. The fallback single-file `srcdoc` path supports data/blob-backed fetch and workers, but does not permit internet access.

OBJ files can use a referenced MTL, automatically detect a same-folder MTL (matching OBJ basename first, then a single available sibling), choose among discovered sibling MTL files, or manually pick an MTL. Failed MTL resolution preserves geometry with a fallback material.

There is no app-enforced model geometry/file-size limit in the SAF model viewer. The 64 MB / 180 MB values apply to temporary browser gallery caching only; native SAF model entries bypass that cache and are served via the native virtual path. Android WebView heap, GPU memory and device RAM still impose runtime limits.

Android-source pushes now run the debug compile and the release compile/sign/upload path. Pushes and manual `workflow_dispatch` runs default to a fresh random one-run signing key unless the manual run explicitly chooses stored signing. Every random-signed run is a different signing identity and is not suitable for in-place upgrades over a previous random-signed APK. Pull requests continue to run debug verification only.

## Native browser and model decoder changes
- SAF HTML preview is top-level, not an iframe. Relative resources resolve against the isolated virtual origin. Online mode is an explicit native toggle, disabled by default, and only then are external HTTP/HTTPS resources permitted.
- Browser Back/Reload/Home and direct URL controls live in the native Android shell. Back from a local page returns to Replay; Home always restores the app shell.
- The app bridge is only exposed on the app shell origin. Preview pages cannot call file operations.
- Recent SAF entries persist their relative paths and can be reopened after returning to the app shell if the persisted tree grant is still valid.
- Android now includes the desktop bone presenter and its three presentation modes.
- GLTFLoader now receives KTX2Loader/Basis and MeshoptDecoder. Root and Android builds share the pinned r149 runtime; standalone embeds the decoder scripts and Basis WASM.
- Validate alphaMode MASK/BLEND tree leaves on device; a successful APK build is not visual acceptance.

## Android native browser implementation note
The Android HTML browser uses the native WebView as the top-level preview surface. Its toolbar remains outside the WebView content, so browser Back, Replay Home, direct HTTP/HTTPS URL entry, reload and progress remain available while viewing local or remote pages. The app bridge is restricted to the Replay app-shell origin. Online mode is off by default; when off, both CSP and request interception block remote HTTP/HTTPS loads. When on, the page's ordinary referenced assets load through WebView, subject to server CORS/CSP/TLS rules. No arbitrary site scraper or network proxy is implemented.


## Android HTML project loader, navigation and GLB foliage repair — 2026-12-18
- Rebuilt local HTML project opening as a preflight step: before navigation, Android indexes the selected SAF tree (bounded to 20,000 entries / depth 28), validates the requested HTML document and caches path-to-DocumentFile references for fast subresource lookup.
- Native WebView serves both the existing `/files/<document-relative-path>` origin and root-relative URLs (for example `/css/site.css`) through the selected SAF tree. Relative paths continue to resolve from the current HTML document folder. URL paths are not percent-decoded a second time because AndroidX WebViewAssetLoader supplies the decoded Uri path; this preserves literal-percent filenames.
- The HTML project preflight automatically enables Android Online mode so remote CSS, scripts, images, fonts, modules and other HTTP(S) resources can load. The native toolbar's Online switch can turn remote requests back off. The selected HTML document receives CSP rules that allow the corresponding resource classes while keeping object embedding disabled.
- Local project HTML, nested pages, CSS, JS, SVG, images, fonts, WASM and root-relative sidecars are served through the same virtual HTTPS origin. Files are streamed from the user's SAF permission; unrestricted `file://` access remains disabled.
- Added a native Recent toolbar action that opens Replay's persisted recent-file strip. Back now returns to Replay home if the WebView has no history, rather than doing nothing on a local HTML page. Home remains a direct reload of the Replay app shell. Direct URL, Go, Reload, Online, progress and page-status controls remain in the native shell.
- Android and desktop model viewers now detect bone nodes from both the scene graph and `SkinnedMesh.skeleton.bones`, so skeleton presentation remains available when a loader exposes bones through skinning data.
- Added a conservative foliage-card repair in both Android and desktop GLB viewers: meshes/materials named for leaves, foliage, grass, fronds, needles, plants or petals use double-sided rendering and a modest alpha-test threshold when a colour/alpha texture exists. Existing glTF MASK/BLEND alpha settings are preserved. Model information reports the number of foliage materials repaired.
- The standalone HTML is regenerated by the existing vendor workflow from the updated desktop source; Android retains its separate mobile app and native SAF/WebView integration.
- Physical-device verification is still required for the exact customer HTML projects and tree GLBs. The SAF index is bounded; projects exceeding its scan limit report that status and can still resolve unindexed assets through the normal SAF path fallback.


## Vendor runtime sync and Android rebuild — 2026-12-18
- Vendor workflow run #27 succeeded after relaxing the LWO IFFParser check to validate the inlined parser rather than an implementation-specific assignment string.
- The standalone HTML was regenerated from the updated desktop source and now contains the foliage-card repair plus the complete 18-block dependency bundle.
- The same successful vendor run synchronised the pinned Draco, KTX2/Basis and Meshopt runtime files into `Android/site/JS/three/`.
- Because GitHub Actions commits made by the workflow bot do not automatically start another workflow, a follow-up documentation commit on `main` is used to trigger the Android build against the newly synchronised runtime. The resulting signed APK is the one to distribute.


## Native Android HTML server and model dependency workflow (2026-12-18)
- Android HTML projects are served through Replay's loopback HTTP server on 127.0.0.1, not the WebToApp directory bridge or iframe asset rewriting. The server is scoped to the granted SAF tree and supports relative/root-relative resource requests, HTTP GET/HEAD, and byte ranges.
- The native toolbar has separate navigation and URL rows with 46dp touch targets. WebToApp compatibility is not maintained in this native project.
- Multi-file model selection should include the primary OBJ plus any MTL and texture images. The gallery keeps sidecars visible, but MTL files are excluded from playback navigation. If dependencies are missing, use the model viewer's Add MTL / textures action or open the containing folder through SAF.
- 360° panorama viewer controls include a turntable toggle and speed selector for both photos and videos.
- The pinned Three.js MTLLoader is generated by vendor-three.yml and copied into Android/site/JS/three/.


## Android external browser handoff and 360° turntable repair (2026-12-19)
- The Android native shell must not recreate an HTML browser UI. Keep Replay's main media library in its app WebView, but launch selected HTML projects in an external browser after starting the temporary read-only loopback HTTP host.
- Do not bind the project host to a LAN interface. It is bound to `127.0.0.1`; the external browser on the same Android device can open the returned URL. The SAF-granted tree remains the only served document root.
- Keep the Activity and HTTP server alive while the external browser is in front; close the server in `onDestroy`. Returning from the external browser should return to Replay without rebuilding its library UI.
- Android `site/index.html` must define `appendMediaTurntable` before `buildController` uses it. Missing this helper previously caused the 360° panorama controller to throw at runtime. The helper now guards unavailable methods and keeps the speed selector in sync with the viewer context.
- Clamp large panorama animation deltas after background suspension and wrap yaw modulo one revolution. Apply the same implementation to desktop and standalone HTML.
- Every Android/** commit triggers `.github/workflows/build-android.yml` on `main`; check the resulting run, inspect failed job logs, and provide the signed APK artifact together with the standalone HTML download link.
