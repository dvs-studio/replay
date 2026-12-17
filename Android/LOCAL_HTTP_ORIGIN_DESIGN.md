# Native Virtual-Origin Design — Implemented

Status: implemented in the Android native project. CI validates syntax and compilation; physical-device verification remains required.

## Architecture

- Main app: `https://appassets.androidplatform.net/assets/index.html`.
- User-selected SAF tree: `https://replay-files.invalid/files/<relative-path>`.
- Android MediaStore shared media: `https://replay-files.invalid/media/<relative-path>`.
- `replay-files.invalid` is a reserved, non-routable host intercepted by WebViewClient and WebViewAssetLoader. No TCP socket, loopback listener, embedded HTTP server or external server is started.
- SAF requests resolve beneath the persisted DocumentFile tree. MediaStore requests resolve exact relative path + display name against the permitted shared-media index.
- HTML/CSS/JS/modules/JSON/SVG/fonts/images/audio/video/WASM receive MIME types where supported. Relative page links and local resources resolve from the selected SAF tree.
- The HTML iframe remains sandboxed and runs at a different origin from the Replay app. It receives resource read access only; no rename/copy/move/delete or raw URI bridge is exposed to preview scripts.
- The privileged ReplayBridge is restricted to the top-level appassets origin. It provides controlled native file-manager actions only to the app's own interface.
- HTML CSP allows same-origin local resources and blocks remote network connections, objects and form submissions. The app WebView keeps file/content URL access disabled.
- WebToApp and other browser wrappers retain the isolated static-Blob fallback; they do not get native SAF origin access.

## Storage model

### MediaStore
- Shared image/video/audio discovery uses MediaStore with Android scoped permissions.
- Android 12 and earlier use the applicable legacy read-media permission for the indexed media query.
- Android 13+ requests granular image/video/audio permissions.
- Android 14+ also handles `READ_MEDIA_VISUAL_USER_SELECTED` for selected-photo/video access. A partial grant must not be presented as full device visibility.
- This is a shared media index, not an arbitrary-file scanner. Non-media documents and models are discovered through SAF folder browsing.

### Storage Access Framework
- `ACTION_OPEN_DOCUMENT_TREE` requests persisted read and write URI grant flags.
- Android and the chosen DocumentsProvider remain authoritative about what can be listed, opened, renamed, copied or moved.
- Rename uses `DocumentsContract.renameDocument` only when provider flags advertise rename support.
- Copy uses provider-native copy when advertised, otherwise bounded streaming copy for readable sources and writable destinations. Recursive folder copies have depth and item-count limits.
- Move uses provider-native move when advertised. If not available, Replay may perform copy-then-remove only as part of the explicit Move operation and only when the source provider advertises delete support; failed copies leave the original in place.
- Replay exposes no standalone Delete command. It does not request `MANAGE_EXTERNAL_STORAGE` or `WRITE_EXTERNAL_STORAGE`.
- Protected Android locations, provider-specific virtual files, read-only cloud locations and removable storage restrictions remain subject to Android/provider policy.

## External applications

- Unsupported files remain visible in the SAF file manager.
- The user may choose Android `ACTION_VIEW` (Open with) or `ACTION_SEND` (Share), with read URI grants.
- Interface Settings selects automatic behavior for unsupported files: ask each time, open externally, or keep in Replay. Manual Open with and Share remain available.
- External app handoff passes the provider's content URI rather than exposing a filesystem path.

## 3D sidecar resolution

- The model viewer creates a Three.js LoadingManager for SAF-backed native model entries.
- It resolves normal relative resource URLs through the virtual folder origin.
- Before parsing, it indexes the model's immediate parent folder. If a texture/buffer URL contains an old absolute path or stale folder component, it tries a same-folder filename match.
- This assists loaders that request external sidecar resources, including glTF, FBX and OBJ+MTL. Android includes the Three.js r149 MTLLoader UMD add-on; OBJ `mtllib` files and their texture maps use the same LoadingManager URL modifier. The current OBJ integration loads the first `mtllib` directive; multiple material-library directives should be tested against representative assets.

## Validation

1. Run `gradle --no-daemon -p Android/native :app:assembleDebug` or use the Android GitHub Actions build workflow.
2. On Android 12, 13 and 14+, verify scoped MediaStore permission behavior, including partial permissions.
3. Exercise SAF browse, rename, copy, move, duplicate names, read-only provider and permission revocation on internal storage, SD card and a cloud provider.
4. Test HTML relative links, scripts, modules, fonts, media, WASM and CSP isolation.
5. Test glTF/FBX models with local sidecars, stale texture paths and same-folder basename fallback.
6. Verify Open with and Share receive the correct file from unsupported formats.

## Known limitations

- MediaStore is not a full filesystem index; SAF is required for arbitrary file types and provider-backed folders.
- Android may restrict special directories such as Android/data, Android/obb and other protected areas.
- Providers may not support all file operations even when the user chose a writable tree. Replay reports unsupported operations rather than bypassing provider controls.
- `WebResourceResponse` range/seek behavior for large MediaStore video streams and provider-specific virtual files still requires device testing.
- CI compile and JS syntax checks cannot prove runtime interoperability on a physical Android device.

## Android HTML top-level browser mode
SAF-backed HTML is handed from the app shell to the native WebView as a top-level page on https://replay-files.invalid/files/<path>. This avoids the previous iframe sandbox restrictions that interfered with standalone applications, module scripts, navigation and worker use. The WebViewAssetLoader path handler remains read-only and confined to the persisted SAF tree. Relative paths are resolved by the browser against the virtual origin and intercepted by the native path handler.

The native toolbar is always present and supplies browser Back, Replay Home, editable HTTP/HTTPS URL, Go, Online ON/OFF, Reload, progress and status. Direct remote browsing and remote subresources are opt-in. Online mode is off by default; when enabled the local HTML CSP permits HTTP/HTTPS scripts, styles, images, fonts, media, frames, workers and connect/fetch. When disabled, remote HTTP/HTTPS requests are blocked. The ReplayBridge remains registered only for the app shell origin and is not injected into preview pages. File/content access remains disabled in WebView settings. TLS certificate errors are not bypassed.

The native HTML preview does not scrape or mirror arbitrary sites. It lets WebView fetch the page's referenced resources using normal browser semantics, so remote servers' CORS, authentication, CSP, certificate and availability rules still apply. Local assets should be kept within the selected folder; use Online mode for deliberately remote dependencies.