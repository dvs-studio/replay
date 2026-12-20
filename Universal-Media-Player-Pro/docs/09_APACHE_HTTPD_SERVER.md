# Optional Apache HTTP Server for HTML handoff

## Product behavior

A user-toggleable server serves one selected HTML project from an app-private staging directory and opens that URL in the external browser. It is not the app UI.

## Apache identity and research baseline

Use the real Apache HTTP Server project, not a replacement server with Apache branding. On the 20 December 2026 research date the stable security release is httpd 2.4.72 (released 9 December 2026), APR 1.7.6 and APR-util 1.6.6. Verify source signatures/checksums and re-check security advisories immediately before packaging.

## Android port risk

Upstream httpd build docs describe Unix-like build environments and require APR/APR-util; upstream does not define a supported Android application target. Android/Bionic, APR configure flags, process restrictions, MPM behavior and module loading mean an NDK port must be proven. Do not claim it works until CI builds the Android binary and a physical device serves a real local project. If it cannot be ported safely, document the blocker. Never silently substitute Ktor/NanoHTTPD/custom server and label it Apache.

## Native build sequence

1. Verify and pin httpd/APR/APR-util source archives and signatures.
2. Cross-compile APR and APR-util for each ABI using Android NDK/Bionic.
3. Build required PCRE2/native prerequisites.
4. Build minimal Apache modules only. Do not include proxy, CGI, WebDAV, SSI, scripting or unused network modules.
5. Validate selected MPM/process model for foreground single-app use; don't assume desktop daemon model works.
6. Add narrow JNI C ABI only after actual runtime has been proven.
7. Package ABI-specific libraries from CI; do not download executable binaries at runtime.

## Stage selected HTML project

SAF content URIs are not filesystem paths. Initially stream-copy only the user-selected website tree into app-private cache; preserve relative layout and stream with fixed-size buffers. Show progress/cancel and available-space errors. Do not hold all files in RAM. Reject path traversal, encoded traversal and symlink escape. Create a manifest of safe relative path/MIME/size/mtime. Clean staging root on stop.

No arbitrary low file-count/site-size cap; physical storage can still be insufficient and must be reported.

## Security

- Bind explicitly to 127.0.0.1, never 0.0.0.0, LAN or IPv6 wildcard.
- Choose available port and health-check.
- Generate cryptographically random session token with at least 128 bits.
- Token is first URL path segment and is checked before path lookup.
- Serve only selected staged web root.
- Only GET/HEAD. Disable directory indexes, CGI, proxy, WebDAV, SSI, uploads and dynamic executable handlers.
- No wildcard CORS.
- Do not serve hidden files, app config, logs, token metadata or signing keys.
- Show a persistent notification with Stop while background server is active.
- User action or stop lifecycle closes process/socket, removes staged folder and token.
- Android 14+ foreground-service type/permission must match actual server use. specialUse requires subtype description and policy review.

## UI flow

User enables Local Apache Server, chooses entry HTML and root folder, confirms staging, sees progress, starts Apache, gets status/local URL and launches ACTION_VIEW. Toggle-off or notification Stop shuts server down. No automatic boot start.
