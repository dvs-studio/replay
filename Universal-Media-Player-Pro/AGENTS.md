# Agent instructions — Universal Media Player Pro

## Identity and boundaries

- Product: Universal Media Player Pro.
- Developer: Victory Ukpong.
- Work only inside Universal-Media-Player-Pro/ unless changing its dedicated workflow at .github/workflows/build-ump-pro-android.yml.
- Keep this native application separate from Replay HTML desktop/standalone and the existing Android WebView package.
- This is not a website, HTML clone, PWA, WebView wrapper or Three.js viewer. The one approved exception (owner request, 2026-12) is the built-in HTML/MHTML previewer in media/WebViewerScreen.kt; no other screen may use a WebView.
- Kotlin + Jetpack Compose for UI; C++/NDK for direct OpenGL ES rendering and measured high-performance native work.
- **3D format ownership boundary (confirmed)**: `.dae`, `.fbx`, `.x`, `.3ds`, and `.lwo` (both binary and ASCII variants via content sniffing), plus two-stage Fast Geometry → Full Load reloading, pure opaque black backdrop, toggleable DOF post-process, and Studio HDRI lighting live exclusively inside **Universal Media Player Pro's native C++20 / OpenGL ES 3.0 engine** — not Replay HTML/Standalone or the Replay Android WebView package.

## Required procedure

1. Read docs/00_HANDOFF_AND_CURRENT_STATE.md and docs/AI_STUDIO_MASTER_PROMPT.md before coding.
2. Read the relevant subsystem documentation before changing storage, permissions, graphics, decoders, encoding or Apache.
3. Check current official Android API docs and release notes before adding/upgrading dependencies.
4. Implement a small, working vertical slice with tests. Do not make a UI-only fake control look implemented.
5. Keep file operations streaming. SAF mode stays permission-scoped; the device file browser uses All files access, granted by the user inside the app (owner request, 2026-12).
6. Preserve embedded model materials and textures. Offer sidecar selection when dependencies are absent.
7. Do not claim a format, codec, importer, encoder or Apache server is supported before actual integration and tests.
8. Update the roadmap, format matrix, handoff and test plan after each feature.
9. Build through the dedicated GitHub Actions workflow. Do not alter existing Replay workflows.
10. Separate static validation, emulator testing and physical-device testing in status reports.
11. Pin dependencies and native source versions. No dynamic '+' versions or unlicensed binary blobs.

## Performance

- No arbitrary fixed small file-size or vertex-count rejection cap.
- Do not load an entire file, video, animation or audio track into one heap array.
- Use cancellable workers, structured concurrency, paged browsing, progressive decode, GPU resource disposal and an adaptive cache.
- Animated thumbnail work is limited by visibility, frame cadence, thermal pressure and memory class. Pause off-screen items.
- Handle onTrimMemory, surface lifecycle and GL context loss.
- Be truthful: Android process heap, native heap and GPU budgets cannot be made unlimited.

## Security

- Request MANAGE_EXTERNAL_STORAGE only from the device file browser, never at startup.
- Persist SAF grants only after the user deliberately selects a folder.
- Apache server starts only after explicit user action, binds to 127.0.0.1, uses a high-entropy session token, serves only the staged selected site, allows GET/HEAD only and stops on request.
- Unsupported media goes to an external ACTION_VIEW intent with a read-only URI grant.
- No silent uploads or background scans. file:// URIs are used only inside the app (device browser); other apps receive FileProvider content URIs. Local web pages are offline unless the user allows the internet.

## Status notation

Use: Planned / not implemented; Partial / experimental; Implemented + automated tested; Implemented + emulator tested; Implemented + physical-device tested; Unsupported / external fallback. Never replace these with “done” or “fully supported” without evidence.
