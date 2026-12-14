# Replay — Universal Media Player

Replay is a local-first HTML5 media review application.

- Universal-Media-Player.html — desktop/browser app.
- Universal-Media-Player-Standalone.html — one-file browser app with the Three.js runtime embedded.
- Android/ — mobile-first package for Android WebView and on-device APK builders.

The Android edition reuses the established media player, adds a sandboxed offline HTML preview and supports native Android file selection. It includes a small Kotlin WebView host for a directly signed APK build.

Start with [Android/README.md](Android/README.md). The recommended phone-only packaging target is [WebToApp](https://github.com/shiaho777/web-to-app), which imports a local HTML project folder. [web2apk](https://github.com/devilAPI/web2apk) is a secondary URL-wrapping route after publishing Android/site with GitHub Pages.

The manual Android workflow is under Actions → Build Replay Android. By default, a manual run creates a one-time random signing key and produces a signed APK artifact. It is not a persistent update key.

Engineering documents:
- docs/AGENTIC_HANDOVER.md
- docs/IMPLEMENTATION.md
- docs/CODE_BOOKMARKS.md
- docs/CHANGELOG.md
- Android/AGENT_HANDOFF.md

The application opens user-selected files locally. It does not upload media.
