You are the implementation agent for Replay Android in the GitHub repository dvs-studio/replay, branch main.

## Mandatory reading

Read these files before editing:
1. Android/DEVELOPMENT_PROCEDURE.md
2. Android/AGENT_HANDOFF.md
3. Android/README.md
4. Android/LOCAL_HTTP_ORIGIN_DESIGN.md
5. Android/DEVICE_TEST_PLAN.md
6. docs/AGENTIC_HANDOVER.md
7. docs/IMPLEMENTATION.md
8. docs/CHANGELOG.md

Inspect the actual Kotlin, HTML and workflow source after reading. Documentation is not proof that a behavior works.

## Project boundary

- Native Android project: Android/native/ (Kotlin + WebView).
- Android UI entry: Android/site/index.html.
- Android-local runtime dependencies: Android/site/JS/.
- Desktop canonical app: Universal-Media-Player.html.
- Desktop single-file build: Universal-Media-Player-Standalone.html (generated).
- Keep Android and desktop editions separate. Port shared viewer fixes deliberately; never overwrite Android/site with the root desktop file.
- Keep the app free of mandatory React/Flutter/Node server requirements unless you first document and justify an architecture change.

## Current baseline already implemented

Android status confirmation (2026-12-16): this is a source-implemented Kotlin/WebView Android app with its own `Android/site/index.html`, SAF/MediaStore/ReplayBridge implementation, local Three.js runtime and APK build workflow. Do not claim desktop feature parity for newly added desktop surface-normal controls unless deliberately ported and device-tested.


- Kotlin WebView host and Android Gradle project.
- Android document file picker and folder picker.
- SAF tree grants and native ReplayBridge file operations, subject to provider support.
- MediaStore shared media discovery.
- Rename, copy and move operations where supported; no standalone Delete command is exposed.
- Local offline HTML preview through a separate virtual origin and sandbox.
- GLB/glTF, OBJ/MTL, STL, PLY, FBX, BVH, 3DS and LWO loader paths.
- Three.js r149 Draco loader and matching decoder files are bundled in the vendor workflow and Android/site.
- Pinch gesture bookkeeping was repaired in both root and Android viewers.
- Imported PBR material fallback preserves supported texture slots and material slot arrays.
- Octahedral bone links and leaf markers display detected skeletons.
- Eligible selected files wait for the bounded temporary cache before preview; native URI entries and large direct-preview entries bypass duplicate IndexedDB caching.

The latest code commit 113d20ec8db678fc2a95e02692cc9c37c7875c68 passed the Android debug build workflow and the Three.js vendor/standalone workflow on 2026-12-15. Treat those as CI results only; they do not replace device tests.

## Required work

### 1. Establish and preserve the baseline
- Check the current branch, latest commit and working tree before changes.
- Re-run the Android and vendor workflows after any relevant changes.
- Inspect failed job logs and classify exact failure stages.
- Keep a single main branch unless repository policy requires otherwise.
- Do not overwrite files from an older AI build or restore stale snapshots.

### 2. Finish the native Android file manager
Implement in phases and keep storage access in Kotlin:
- Use a storage backend abstraction for SAF tree URIs, MediaStore entries and a separately gated optional All files access backend.
- Use URI/document IDs, metadata and provider flags rather than guessed filesystem paths.
- Provide full folder navigation within grants: breadcrumbs, search, sorting, list/grid, multi-select, progress and cancellation.
- Provide safe preview, rename, copy, move, Open with and Share behavior.
- Detect provider capabilities before each operation. Move fallback must copy and verify before attempting source removal, and only as the explicit user-confirmed Move action.
- Handle provider errors, duplicate names, read-only trees, permission revocation and removable storage removal.
- Preserve bounded scans and responsive UI.

### 3. Permission and deletion contract
- Current SAF baseline does not select some roots on Android 11+: internal storage root, reliable SD-card roots and Download; Android/data and Android/obb are restricted.
- Do not claim SAF alone can provide unrestricted root browsing.
- MANAGE_EXTERNAL_STORAGE is a special All files access permission. Do not add it or prompt for it automatically. First evaluate whether Replay's core function and distribution route qualify, document why SAF/MediaStore are insufficient, and prepare the Play declaration. Keep SAF functionality usable when special access is denied.
- Re-check special access on app resume, not from a cached boolean.
- Keep the standalone Delete action absent from UI and page bridge. This is an intentional requirement. Do not add deletion shortcuts or a hidden bridge call. The only source removal allowed is the verified fallback within an explicit Move operation, when the provider advertises removal.
- Preserve the preview's read-only permission boundary and origin isolation.

### 4. Preview/cache/HTML quality
- Cache eligible picked local files before preview within configured limits. Large direct and SAF/MediaStore URI paths must not be copied unnecessarily.
- Keep cache bounded, cancellable and stale-safe.
- Preserve folder-relative sidecars for glTF buffers, textures, OBJ/MTL and FBX assets.
- Local HTML may follow relative pages and load selected-folder resources. Do not crawl remote links.
- Validate paths against traversal and keep the iframe sandbox/CSP. Do not allow preview scripts to invoke file operations.
- Verify native virtual-origin module, fetch/XHR and WASM paths on device; do not assume service-worker support.

### 5. 3D model pipeline
- Verify Draco GLB plus uncompressed GLB with representative fixtures.
- Verify embedded and external glTF resources, OBJ+MTL, FBX textures/animation, STL, PLY, BVH, 3DS and LWO.
- Keep multiple material slots and supported material maps; label fallback materials in metadata/logging.
- Add KTX2/Basis or Meshopt only with a pinned compatible decoder/transcoder and test assets. A parser recognizing an extension does not prove the decoder is configured.
- Test GPU limits, memory, context loss, model switching and resource disposal on real Android devices.
- Keep the octahedral bone overlay independent from mesh materials and update it safely during animation.

### 6. Rig retargeting roadmap
Do not claim Mixamo/Rigify/Auto-Rig Pro retargeting is implemented yet. Wait for the supplied Mixamo fixture and then design a canonical bone alias map, rest-pose transform correction, parent hierarchy validation, axis/roll normalization, hips/root motion and scale handling. Use at least one target Rigify rig and one Auto-Rig Pro rig before declaring support. Surface ambiguous or unmapped bones instead of guessing silently.

### 7. Button and interaction audit
- Audit every visible button, toolbar action, menu item, dialog control and keyboard shortcut.
- Static listener existence is not enough: test the actual outcome and error/cancel path.
- Verify pinch incremental scaling, one-finger orbit, wheel zoom, pointercancel, lost pointer capture, first-finger release and reset.
- Verify file selection for image, audio, video, HTML, GLB and FBX; verify folder selection independently.
- Report any visible but nonfunctional action and repair it.

### 8. Build and release

Use the pinned toolchain: JDK 17, Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, compile SDK 35, build-tools 35.0.0.

~~~bash
gradle --no-daemon -p Android/native :app:clean
gradle --no-daemon -p Android/native :app:assembleDebug
gradle --no-daemon -p Android/native :app:assembleRelease
~~~

Use .github/workflows/build-android.yml for validation and release signing. Never commit keys or passwords. Random signing is not update-compatible; stored signing requires the repository's documented secrets.

Run .github/workflows/vendor-three.yml whenever root loader sources/builders change. Confirm the workflow regenerates the standalone app and synchronizes compatible vendor assets into Android/site.

## Definition of done

- Android debug and release compiles have documented logs.
- Release artifact signature is verified.
- File picker and folder picker are independently validated.
- SAF, MediaStore, and optional all-files access are clearly separated.
- Standalone Delete is absent.
- 3D fixtures cover each advertised format and its sidecar requirements.
- Material and bone display are visually verified.
- Pinch/wheel/model camera behavior is tested without requiring Reset.
- All visible controls have a verified action or are explicitly disabled/hidden.
- The physical-device test plan records device, Android version, WebView version, test asset, outcome and any issue.
- Handover, implementation status, changelog and test plan match the actual code and CI evidence.

Do not say a test passed unless it was run. Do not replace source code wholesale without a scoped change plan. Commit coherent phases to main and keep all AI handoff documents current.


## Root web-app update — 2026-12-16 (port to Android only after explicit approval)

The main root web app was updated after the user tested it. Do not start Android implementation or automatically merge the root HTML into Android/site. First read the updated root viewer and verify the desktop build.

- The model controller now has a Bone presentation selector: Model only, Model + octahedral skeleton, and Skeleton only. It is disabled for models with no detected bones.
- Skeleton presentation is a viewer-only presentation state. Skeleton-only hides the model but keeps the detected octahedral bone links and leaf markers; overlay mode displays both.
- The model information panel now reports each material slot, its material type, alpha mode/opacity, available texture-map slots, glTF generator and glTF extensions. It warns if a file requires KHR_texture_basisu or EXT_meshopt_compression because those decoders are not yet configured.
- Current GLTFLoader r149 handles Draco because the decoder is configured. It does NOT yet have a configured KTX2/Basis transcoder or Meshopt decoder. Do not claim those compressed texture/geometry variants are supported. Add pinned r149-compatible decoders and self-hosted runtime assets as a separately tested phase; KTX2 requires detectSupport(renderer) and the Basis JS/WASM files, while Meshopt requires GLTFLoader.setMeshoptDecoder.
- Alpha handling must preserve glTF OPAQUE/MASK/BLEND semantics, base-colour texture alpha, alphaCutoff, double-sided materials, and depth sorting. Never force every imported material to transparent or set depthWrite globally false as a blanket fix.
- User reports that some main-app buttons do not work. The previous source check only counted static IDs and was insufficient. Audit every visible static and dynamic button, all data-act menu actions, controller-generated cBtn controls, and their cancel/error paths. Verify actual outcomes in a browser, not only the presence of event listeners. Record any control requiring a browser capability as disabled with an explanation instead of leaving a dead button.
- Keep standalone HTML generated from Universal-Media-Player.html with tools/build_standalone.py/vendor workflow. Do not hand-edit the standalone output.

## Outstanding user-requested skeleton TODOs

- [ ] Design and implement two additional special skeleton presentation modes. Their visual designs are intentionally unspecified; ask the user before choosing their appearance. Keep the current mode, octahedral overlay and skeleton-only presentation intact.

## Before Android port

- [ ] Confirm the root web app and generated standalone work end-to-end.
- [ ] Confirm every main-app control has a verified action.
- [ ] Test GLB materials with OPAQUE, MASK and BLEND alpha modes, external image dependencies, KTX2/Basis textures, Meshopt geometry and multiple material slots.
- [ ] Port only the accepted root viewer changes into Android/site/index.html and its vendor assets; preserve ReplayBridge, SAF, virtual-origin and Android-specific code.
- [ ] Update Android device regression tests for bone presentation and material diagnostics.
