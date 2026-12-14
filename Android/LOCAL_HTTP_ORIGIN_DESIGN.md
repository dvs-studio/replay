# Local HTTP Origin Architecture (Design Specification)

## Problem Statement
`Android/site/index.html` (`Viewers.html`) renders static local HTML documents inside a sandboxed `iframe` (`sandbox="allow-scripts"`) using `srcdoc`, `Blob:` URLs, and a strict Content Security Policy (`default-src 'none'`). That isolation model must remain the default for untrusted individual files, and its CSP/sandbox must not be weakened.

However, HTML applications that rely on any of the following cannot function under `srcdoc` + `blob:` + `null` origin:
- ES module dependency graphs (`import ... from './mod.js'`, dynamic `import()`)
- Runtime `fetch()` / `XMLHttpRequest` to relative JSON/binary/text assets
- WebAssembly streaming compilation (`WebAssembly.instantiateStreaming`)
- Service workers or origin-bound storage (`localStorage`, `IndexedDB`, Cache API)

## Proposed Architecture: Loopback-Only Ephemeral HTTP Origin

### 1. Native Android Host (`LocalAssetHttpServer.kt`)
Run an embedded loopback HTTP/1.1 server inside the Android process only when the user explicitly opts into **Local HTTP Mode** for a selected directory:
- **Bind address**: `InetAddress.getByName("127.0.0.1")` on port `0` (OS-assigned ephemeral port). Never bind `0.0.0.0`.
- **Capability token path prefix**: Generate a 128-bit cryptographically random URL prefix per launch/session (e.g. `http://127.0.0.1:<port>/<session-token>/index.html`). Reject requests without the exact prefix with `403 Forbidden`.
- **Host header check**: Validate `Host` matches `127.0.0.1:<port>` (or `localhost:<port>`) to block DNS-rebinding attacks.
- **Read-only SAF backing**: Resolve paths strictly under the persisted `ACTION_OPEN_DOCUMENT_TREE` `DocumentFile` root. Reject `..`, `.`, null bytes, and backslashes before `findFile` traversal.
- **HTTP Range support**: Parse `Range: bytes=start-end` and respond with `206 Partial Content` + `Accept-Ranges: bytes` so `<video>`/`<audio>` seeking and large WASM streaming work smoothly.
- **MIME types**: Map `.html`, `.css`, `.js`/`.mjs` (`application/javascript`), `.wasm` (`application/wasm`), `.json`, `.svg`, `.woff2`, images, audio, and video explicitly; default unknown binaries to `application/octet-stream` with `X-Content-Type-Options: nosniff`.
- **Origin-preserving CSP**: Serve HTML documents with a CSP that keeps external internet access blocked while enabling local origin features:
  `default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval' blob:; style-src 'self' 'unsafe-inline' blob:; img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data: blob:; connect-src 'self' blob:; frame-src 'self'; object-src 'none'; base-uri 'self';`
- **No bridge leakage**: Do **not** register `ReplayBridge` on the local HTTP preview `WebView` or `iframe` origin (`http://127.0.0.1:<port>` is not in `ReplayBridge`'s `BRIDGE_ORIGIN` allow-list of `https://appassets.androidplatform.net`).

### 2. WebToApp Alignment
When packaged via WebToApp instead of the native Kotlin shell, enable WebToApp's **Local HTTP** load mode (which serves the imported project over a local HTTP origin natively) while keeping `WtaDirectory` optional.

### 3. UX & Lifecycle Rules
- Keep `Viewers.html` (`srcdoc` + `sandbox="allow-scripts"` + `default-src 'none'`) as the **default** offline HTML viewer.
- Add an explicit per-project **"Open in Local HTTP Mode"** action only when the native `ReplayBridge` reports a loopback server capability.
- Stop the loopback socket and invalidate the session token immediately when leaving the viewer or destroying `MainActivity`.
