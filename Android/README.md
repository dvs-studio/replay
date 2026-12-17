# Replay for Android

This folder contains a mobile-ready web app, two phone-only packaging paths, and an optional native Android project with a manual signed-APK workflow.

## Recommended route: WebToApp

Use https://github.com/shiaho777/web-to-app first. Its HTML project type imports a local folder or ZIP containing HTML/CSS/JS and packages local files into an APK. Import Android/site, or ZIP that folder so index.html is at the ZIP root.

1. Install WebToApp from its GitHub Releases on the Android phone.
2. Create an HTML app and import Android/site as a local project.
3. Set the entry file to index.html and use automatic load mode.
4. In Special settings, enable Native Bridge and specifically enable the Folder capability if recursive folder browsing is desired.
5. Keep System WebView for WtaDirectory access. The current WebToApp folder helper is not available in GeckoView.
6. Build the APK and test the file picker, folder selection and 3D preview.

The standard HTML input file picker is still present. On a host WebView implementing onShowFileChooser, Open files uses Android's native document picker even when the optional folder bridge is unavailable.

## Alternative route: devilAPI/web2apk

The current web2apk workflow is URL-oriented rather than a local-folder import workflow.

1. Open Actions → Publish Replay Android Web App → Run workflow.
2. Enable GitHub Pages once in repository Settings → Pages, using GitHub Actions as the source, if it is not already enabled.
3. Wait for the Pages action to complete and open its deployment URL.
4. In web2apk, create a Web app using that HTTPS URL, then generate the Android APK.

This route wraps the hosted page; the first load and uncached assets depend on network access. The published page is Android/site, not the desktop root app. Folder browsing depends on the wrapper's WebView bridge; basic file selection is provided by its WebView file chooser.

## Direct native build

Android/native is a Kotlin Android WebView project using a hybrid MediaStore + Storage Access Framework design. MediaStore indexes shared images, videos and audio under Android's scoped media permissions; SAF provides user-selected general folders, documents and provider-backed browsing. The folder picker requests persisted read/write grants, but each DocumentsProvider still decides which rename/copy/move operations it supports. Replay exposes no standalone Delete command. Move may use the provider's move API or, when permitted, copy-then-remove as the semantics of an explicit Move action. It does not request MANAGE_EXTERNAL_STORAGE or legacy broad write permissions. The Android HTML viewer opens SAF-backed pages as top-level WebView documents on an isolated virtual HTTPS origin. Its native browser bar provides Back, Home, URL entry, reload, loading progress and an Online toggle. Online mode is off by default; enabling it permits normal HTTP/HTTPS resource loading for remote libraries, fonts, scripts, images, modules and frames. The Replay JavaScript bridge remains restricted to the app's own origin and is not exposed to local or remote HTML pages. Local file access is read-only and relative resources are served through WebViewAssetLoader; Replay does not crawl arbitrary websites or bypass CORS. Build it through the included GitHub workflow:

1. Open Actions → Build Replay Android → Run workflow.
2. Leave signing_mode at random for a fresh signed APK.
3. Download the replay-android-signed artifact and install Replay-Android-signed.apk.

Random signing creates a new key for each run. A random-key APK cannot update an installation signed by an earlier random run. Uninstall the earlier build first, or set up stored signing secrets to preserve the app signing identity. The random key uses a PKCS12 keystore with the same store/key password, as required by the JDK PKCS12 implementation. Stored JKS keystores may use a separate key password; stored PKCS12 keystores use the store password for the private key.

### Stable signing setup

Create an Android keystore off-repository and store its Base64 contents and passwords in repository Actions secrets:
- ANDROID_KEYSTORE_B64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

Never commit a keystore or place passwords in workflow files. Select signing_mode=stored for a stable update certificate.

## Verified implementation state — 2026-12-17
This repository contains a real native Android project (`native/`, Kotlin + Gradle), a separate Android web client (`site/index.html`), local vendor runtime files, SAF/MediaStore/ReplayBridge code, and a GitHub Actions APK build workflow. Android now has a native top-level HTML browser route with URL/back/home/reload controls and opt-in network access, persistent SAF-backed recent reopening, desktop surface-normal and bone-presentation controls, and KTX2/Basis plus Meshopt glTF decoder integration. CI compilation is not a substitute for physical-device testing of complex websites, provider-specific SAF resources, large GLBs and transparency.

## Structure

- site/index.html — Android web application.
- site/JS/ — pinned local runtime, Three.js r149 loaders and icon assets copied from the main app.
- native/ — Kotlin WebView shell with Android SAF integration.
- icons/ — master vector SVGs, 512px PNG preview and resource mapping document.
- LOCAL_HTTP_ORIGIN_DESIGN.md — implemented virtual-origin design for offline HTML and native file/media resources.
- AGENT_HANDOFF.md — implementation and maintenance contract for another agent.
- AI_STUDIO_PROMPT.md — ready-to-paste continuation request.
- ICON_BRIEF.md — specifications for a polished icon set.
- DEVICE_TEST_PLAN.md — physical-device and builder acceptance tests.

## Format behavior

Images open in the normal image viewer. Audio and video use browser-native media decoders. Existing 3D formats open in the 3D viewer, including GLB/glTF, OBJ+MTL+external textures, STL, PLY, FBX, BVH, 3DS and LWO. The native file manager lists all items in the selected SAF tree, previews supported formats in Replay, and provides Android Open with / Share handoff for unsupported types. Unsupported-file handoff is configurable in Interface Settings. Shared-media scan uses MediaStore; arbitrary documents and model sidecars are browsed through the selected SAF tree. The 3D loader resolves sidecar paths through the selected folder and falls back to a same-folder filename match when a stored texture path is stale.

## Offline HTML preview

The HTML viewer has two modes. For the native Android build, a selected SAF folder is exposed at a reserved virtual HTTPS origin intercepted by WebViewAssetLoader; no socket, loopback listener or HTTP server is started. HTML pages can navigate to other local pages and load relative assets, while the preview origin only receives read access and cannot call the native file-operation bridge. Relative page links navigate normally, and local CSS/JS/modules/fonts/images/media, same-origin fetch/XHR, WebAssembly and origin-bound browser storage resolve under that folder origin. The preview runs in an iframe sandbox on a separate origin from the Replay app, so it cannot access the app's native bridge. Its CSP blocks remote network resources, and the folder handler has read-only operations only.

WebToApp and other browser wrappers retain the isolated static-asset fallback: the HTML viewer rewrites local assets selected into the gallery and blocks external requests. This fallback does not support full runtime fetch/XHR, module graphs, WASM or service workers. These differences are intentional; the native Android implementation is the full offline HTML workspace.

## Development

Edit the Android copy in site/ only for Android-specific viewer behavior. If root JS/ vendor runtime files change, copy the changed dependency blobs into site/JS/ and keep third-party notices synchronized. Root Universal-Media-Player.html remains the desktop baseline. Its vendor workflow regenerates the desktop Standalone HTML; it does not regenerate the Android copy.

The native app loads Android/site as Android assets via WebViewAssetLoader. The main app bridge remains origin-locked to the top-level appassets document; it provides SAF list/read/rename/copy/move, MediaStore discovery and ACTION_VIEW/ACTION_SEND external handoff. No standalone delete command is exposed. Provider limitations are reported instead of bypassed. Toolchain: Android Gradle Plugin 8.7.3, Kotlin 2.0.21, Gradle 8.9, JDK 17, compile SDK 35, min SDK 24. CI verifies debug builds on Android changes and produces a signed release artifact on a manual run.


## Full rebuild and AI Studio procedure

See DEVELOPMENT_PROCEDURE.md for the complete native Android rebuild, SAF/MediaStore permissions, optional All files access assessment, file-manager operation rules, cache policy, HTML sandbox, 3D loader/rig plan and staged AI Studio implementation contract.

Pinned toolchain: JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3, Kotlin 2.0.21, SDK 35 and Build Tools 35.0.0.

From the repository root:

~~~bash
gradle --no-daemon -p Android/native :app:assembleDebug
~~~

For an installed debug APK, use Android/native/app/build/outputs/apk/debug/app-debug.apk. For a signed release APK, use Actions → Build Replay Android → Run workflow and choose the appropriate signing mode. Random signing keys are disposable; use the securely stored certificate for update-compatible releases.

## Android HTML browser and recent-file improvements — 2026-12-17
- SAF-backed HTML files are opened as top-level documents in the native WebView at the isolated replay-files.invalid HTTPS origin, rather than in a sandboxed iframe. Relative CSS, JS/module, images, fonts, workers, WASM and local links resolve through the selected tree.
- The native browser bar provides Back, Replay Home, editable URL, Go, Online ON/OFF, Reload, page progress and status. Direct URLs are limited to HTTP/HTTPS.
- Online mode is opt-in and off by default. When enabled, WebView may load ordinary remote resources referenced by the page. Local-page CSP allows remote HTTP/HTTPS sources only in this mode. When disabled, external resource requests are blocked. The app bridge remains restricted to the app shell origin and is not available to previewed pages.
- Recent items record the SAF-relative path and can be reopened after the app shell is restored, provided the same persisted folder grant remains available. Temporary picker-only files still require re-selection.
- The Android model viewer now has the desktop octahedral bone presenter and a selector for Model only / Model + skeleton / Skeleton only.
- Both root and Android GLTFLoader configurations register the pinned Three.js r149 KTX2/Basis transcoder and Meshopt decoder. The standalone build embeds the Basis JS/WASM payloads; the Android vendor workflow synchronizes the UMD loaders and transcoder files.
- Tree foliage transparency relies on the glTF material alphaMode (OPAQUE/MASK/BLEND) and base-colour texture alpha. KTX2/Basis textures and Meshopt geometry are now decoded before the material is rendered. Verify on representative tree fixtures; CI cannot establish visual correctness.