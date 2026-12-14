# Native Offline HTML Origin — Implemented Design

Status: implemented in Android/native on 2026-12-14; verify with Android CI and a physical device.

## Architecture

- Replay's main application stays at https://appassets.androidplatform.net/assets/index.html.
- The selected user folder is exposed at https://replay-files.invalid/files/<relative-path>.
- replay-files.invalid is a reserved, non-routable hostname. Requests are intercepted by Android WebViewClient and a second WebViewAssetLoader; no TCP socket, loopback listener, embedded HTTP server, or external server is started.
- The path handler resolves each relative path beneath the persisted SAF DocumentFile tree and returns a read-only WebResourceResponse.
- HTML, CSS, JavaScript, modules, JSON, SVG, fonts, images, media and WASM receive appropriate MIME types. Relative links and same-origin fetch/XHR resolve normally.
- HTML responses carry a restrictive CSP: same-origin resources only, no remote connections, no objects, no form submissions, and no remote frames.
- The HTML iframe is sandboxed with scripts and same-origin enabled only because it is hosted on a different origin from the Replay app. The ReplayBridge listener is registered exclusively for the appassets origin and top-level frame, so preview scripts cannot access the native bridge.
- Browser wrappers keep the existing sandboxed static Blob URL fallback; they do not get native SAF origin access.

## Read-only storage policy

- Use ACTION_OPEN_DOCUMENT_TREE with FLAG_GRANT_READ_URI_PERMISSION and FLAG_GRANT_PERSISTABLE_URI_PERMISSION only.
- Persist and release only the READ URI grant.
- Never request MANAGE_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE, or write URI grants.
- Expose only list/read/release operations. Reject dot segments, backslashes, null bytes and any path that cannot be resolved beneath the chosen tree.
- The user chooses the folder through Android's system picker. Android may restrict special directories such as system-managed app data folders; the app must respect those restrictions.

## Validation

1. Build with gradle --no-daemon -p Android/native :app:assembleDebug.
2. Select a folder with multiple HTML pages and nested assets; verify links, CSS, JS modules, fetch/XHR, fonts, images and WASM.
3. Confirm external network requests fail and preview JS cannot reach ReplayBridge.
4. Confirm folder traversal attempts fail and no file modification operation exists.
5. Confirm HTML links do not launch a server and do not open external sites from the preview.

## Limitations

Service-worker behavior, media seeking/range requests and provider-specific virtual files need physical-device verification. Android's Storage Access Framework cannot grant unrestricted access to every protected system location; it grants read access only to user-selected locations allowed by Android and the chosen DocumentsProvider.
