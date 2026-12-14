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

Android/native is a Kotlin Android WebView project using Android Storage Access Framework for file selection and a read-only tree-folder bridge. It requests only persisted read permission for the folder the user chooses; it does not request broad storage-management or write permissions. The native HTML viewer serves that selected folder through an isolated virtual HTTPS origin using WebViewAssetLoader interception, not a local HTTP server. Relative links, local scripts/styles/images/fonts, same-origin fetch/XHR, modules and WASM can resolve inside the selected tree while CSP blocks remote network access. Build it through the included GitHub workflow:

1. Open Actions → Build Replay Android → Run workflow.
2. Leave signing_mode at random for a fresh signed APK.
3. Download the replay-android-signed artifact and install Replay-Android-signed.apk.

Random signing creates a new key for each run. A random-key APK cannot update an installation signed by an earlier random run. Uninstall the earlier build first, or set up stored signing secrets to preserve the app signing identity.

### Stable signing setup

Create an Android keystore off-repository and store its Base64 contents and passwords in repository Actions secrets:
- ANDROID_KEYSTORE_B64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

Never commit a keystore or place passwords in workflow files. Select signing_mode=stored for a stable update certificate.

## Structure

- site/index.html — Android web application.
- site/JS/ — pinned local runtime, Three.js r149 loaders and icon assets copied from the main app.
- native/ — Kotlin WebView shell with Android SAF integration.
- icons/ — master vector SVGs, 512px PNG preview and resource mapping document.
- LOCAL_HTTP_ORIGIN_DESIGN.md — loopback HTTP origin architecture for dynamic HTML/WASM apps.
- AGENT_HANDOFF.md — implementation and maintenance contract for another agent.
- AI_STUDIO_PROMPT.md — ready-to-paste continuation request.
- ICON_BRIEF.md — specifications for a polished icon set.
- DEVICE_TEST_PLAN.md — physical-device and builder acceptance tests.

## Format behavior

Images open in the normal image viewer. Audio and video use browser-native media decoders. Existing 3D formats open in the 3D viewer, including GLB/glTF, OBJ, STL, PLY, FBX, BVH, 3DS and LWO. Images remain in the image viewer; choosing a 3D file enters the 3D viewer.

## Offline HTML preview

The HTML viewer has two modes. For the native Android build, a selected read-only SAF folder is exposed at a reserved virtual HTTPS origin intercepted by WebViewAssetLoader; no socket, loopback listener or HTTP server is started. Relative page links navigate normally, and local CSS/JS/modules/fonts/images/media, same-origin fetch/XHR, WebAssembly and origin-bound browser storage resolve under that folder origin. The preview runs in an iframe sandbox on a separate origin from the Replay app, so it cannot access the app's native bridge. Its CSP blocks remote network resources, and the folder handler has read-only operations only.

WebToApp and other browser wrappers retain the isolated static-asset fallback: the HTML viewer rewrites local assets selected into the gallery and blocks external requests. This fallback does not support full runtime fetch/XHR, module graphs, WASM or service workers. These differences are intentional; the native Android implementation is the full offline HTML workspace.

## Development

Edit the Android copy in site/ only for Android-specific viewer behavior. If root JS/ vendor runtime files change, copy the changed dependency blobs into site/JS/ and keep third-party notices synchronized. Root Universal-Media-Player.html remains the desktop baseline. Its vendor workflow regenerates the desktop Standalone HTML; it does not regenerate the Android copy.

The native app loads Android/site as Android assets via WebViewAssetLoader. Toolchain: Android Gradle Plugin 8.7.3, Kotlin 2.0.21, Gradle 8.9, JDK 17, compile SDK 35, min SDK 24. CI verifies debug builds on Android changes and produces a signed release artifact on a manual run.
