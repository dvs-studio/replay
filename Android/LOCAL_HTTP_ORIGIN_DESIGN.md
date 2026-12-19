# Native Virtual-Origin Design — Implemented

Status: implemented in the Android native project. CI validates syntax and compilation; physical-device verification remains required.

## Architecture

- Main app: `https://appassets.androidplatform.net/assets/index.html`.
- User-selected SAF tree for 3D/model sidecars: `https://replay-files.invalid/files/<relative-path>`. HTML projects use the loopback HTTP origin described below.
- Android MediaStore shared media: `https://replay-files.invalid/media/<relative-path>`.
- `replay-files.invalid` remains a reserved, non-routable host intercepted by WebViewClient and WebViewAssetLoader for model sidecars and indexed MediaStore assets. Native HTML projects are served by a separate read-only loopback HTTP server bound only to `127.0.0.1`; this supersedes the earlier no-socket design for HTML preview.
- SAF requests resolve beneath the persisted DocumentFile tree. MediaStore requests resolve exact relative path + display name against the permitted shared-media index.
- HTML/CSS/JS/modules/JSON/SVG/fonts/images/audio/video/WASM receive MIME types where supported. Relative page links and local resources resolve from the selected SAF tree.
- Native HTML projects open as top-level WebView pages on the loopback HTTP origin, not in an iframe. The HTTP server only reads from the currently granted SAF tree and does not expose file operations or the privileged ReplayBridge to project scripts.
- The privileged ReplayBridge is restricted to the top-level appassets origin. It provides controlled native file-manager actions only to the app's own interface.
- HTML CSP allows same-origin local resources and blocks remote network connections, objects and form submissions. The app WebView keeps file/content URL access disabled.
- WebToApp compatibility is not maintained by the Android native project. The Android app uses ReplayBridge/SAF and its loopback server directly.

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

## Android HTML top-level browser mode — current implementation (2026-12-18)

A selected HTML document is opened as a top-level page on a random-port HTTP origin bound to `127.0.0.1`. The app pre-indexes the selected SAF tree, then serves the chosen HTML file and its dependencies from that tree. The server supports GET and HEAD requests, MIME types for HTML/CSS/JavaScript/modules/fonts/images/WASM/media, and single byte-range requests. It is read-only, scoped to the user's persisted SAF grant, and closed when the Activity is destroyed.

- Relative URLs resolve from the selected HTML document's folder.
- Root-relative URLs resolve from the selected SAF tree root.
- Local scripts, stylesheets, modules, fonts, SVG, images and WASM are served directly over HTTP without rewriting the document into `srcdoc` or Blob URLs.
- Replay opens the localhost URL in the external browser; the native app does not provide an in-app HTML browser toolbar or recent-file history. Returning from the external browser restores Replay's home screen.
- Opening a local HTML project enables Online mode so deliberately remote dependencies can load. The Online control can disable remote HTTP/HTTPS requests again. Local loopback requests remain available in either mode.
- The loopback server does not send permissive CORS headers; project assets are same-origin and the response sets same-origin resource policy.
- The separate `replay-files.invalid` virtual origin remains available to the 3D model/sidecar loader and MediaStore asset resolver. It is not the top-level HTML project origin.
- The ReplayBridge remains registered only for the app shell origin. Project scripts cannot access privileged SAF operations.
- The Android native app does not maintain WebToApp compatibility. It does not depend on Python, an external server, or a public network listener.

Online mode does not scrape or mirror arbitrary sites. WebView fetches remote resources normally, so remote servers' CORS, authentication, CSP, certificate and availability rules still apply. TLS certificate errors are not bypassed.