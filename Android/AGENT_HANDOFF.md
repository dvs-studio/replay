# Android Agent Handoff

Repository: dvs-studio/replay
Branch: main
Project root: Android/
Web entry: Android/site/index.html
Native host: Android/native/
Build workflow: .github/workflows/build-android.yml

## Architecture
Keep this mobile package independent from the desktop root app. It is plain HTML/CSS/JavaScript for WebToApp local HTML project imports, devilAPI/web2apk HTTPS URL wrapping after GitHub Pages deployment, and the included native Kotlin WebView APK. Do not introduce a mandatory npm, React, Flutter or server build. Third-party runtime dependencies are copied under site/JS.

## Browser behavior
The gallery uses standard HTML file inputs. Android System WebView routes these through WebChromeClient.onShowFileChooser in the native wrapper. Folder selection supports:
1. window.showDirectoryPicker where available.
2. window.WtaDirectory when WebToApp Native Bridge Folder capability is enabled.
3. window.ReplayDirectory, an adapter for the native ReplayBridge read-only SAF folder API.
4. a webkitdirectory input fallback when the host browser supports it.

Keep file input acceptance broad for image, audio, video, HTML and 3D formats. Preserve each file's relative path for HTML assets and model sidecars.

## Offline HTML viewer
Viewers.html is separate from Viewers.image and the 3D renderer. It parses HTML with DOMParser, rewrites selected local assets to Blob URLs, disables external navigations, and loads the sanitized document in a sandboxed iframe.

Security boundaries:
- Keep iframe sandbox without allow-same-origin.
- Keep restrictive Content Security Policy and block network requests.
- Do not use remote scripts, fonts, stylesheets or CDNs.
- Never let the preview DOM access the parent window. Its message handler accepts only events from the active preview iframe.
- Revoke Blob URLs when leaving/replacing the HTML document.
- Do not relax the CSP to make an example page work.

Supported target: ordinary static HTML documents whose local dependencies have been imported in the same folder selection. Module dependency graphs, WASM, service workers, runtime fetch/XHR, local storage with an origin, or arbitrary server routes need a local HTTP origin.

## WebToApp integration
The upstream HTML app type imports a folder or ZIP. For directory browsing, the user must explicitly enable the Folder capability under Special settings → Native Bridge and use System WebView. GeckoView does not expose WtaDirectory. Keep the built-in HTML file input working when the bridge is disabled.

WtaDirectory methods used here:
- pick() → promise with granted boolean.
- list(relativePath) → {ok, entries}.
- read(relativePath) → Uint8Array.

Do not assume the capability is on by default.

## Native Kotlin bridge
MainActivity hosts WebViewAssetLoader at https://appassets.androidplatform.net/assets/index.html. Do not switch to file:// origins or enable universal file URL access.

The native folder bridge uses WebViewCompat.addWebMessageListener with an origin allow-list and rejects all non-main-frame calls. This prevents sandboxed local HTML preview scripts from accessing the SAF bridge.

ReplayBridge message methods:
- directoryInfo → JSON with granted.
- pickDirectory → opens ACTION_OPEN_DOCUMENT_TREE and returns a granted result.
- listDirectory → JSON entries with name/path/directory/size/mime.
- readDirectoryFile → JSON base64 chunk.
- releaseDirectory → release persisted tree permission.

The bridge is read-only. Use DocumentFile and persisted Storage Access Framework grants. Validate every relative path and reject dot-dot path segments. Never expose a raw ContentResolver or filesystem path to JavaScript.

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
3. Implement `Android/LOCAL_HTTP_ORIGIN_DESIGN.md` when dynamic `fetch`/`XHR`, ES module imports, WASM, or service workers are required without weakening `Viewers.html`'s default CSP/sandbox.
4. Test WebToApp in System WebView with Folder enabled and disabled; verify the file-picker fallback.
5. Verify the hosted URL path using `devilAPI/web2apk` after publishing `Android/site` via GitHub Pages.
6. Profile memory when scanning large media folders.
7. Test GLB, glTF, OBJ+MTL+textures, FBX animations and BVH.
8. Keep `site/JS` vendor copies and third-party notices aligned with root `JS` sources.

## Known limitations
- The HTML preview rewrites static relative references (`link`, `script`, `img`, `srcset`, `video`, `audio`, `style`, `a`). Module import graphs and relative `fetch`/`XHR` are not supported under the isolated CSP/blob-origin model (see `Android/LOCAL_HTTP_ORIGIN_DESIGN.md`).
- The native SAF bridge currently reads files only; do not add writes, deletes or renames without explicit UX and permission design.
- CI compile and HTML/JS syntax validation do not prove file provider interoperability or Android WebView runtime behavior on physical hardware.
- Audio/video codec support varies by Android version and device.
