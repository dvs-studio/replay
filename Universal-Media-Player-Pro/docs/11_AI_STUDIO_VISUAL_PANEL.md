# Set Universal Media Player Pro as AI Studio's active project

## Requirement

The active project in Google AI Studio Build must be Universal Media Player Pro, not Replay HTML, not the existing Replay WebView package and not a generic web app.

## Import procedure

1. Open Google AI Studio and enter Build mode.
2. Choose Android/native Android platform explicitly.
3. Import GitHub repository dvs-studio/replay, branch main.
4. Set the Android Gradle project root to Universal-Media-Player-Pro/ (the folder containing settings.gradle.kts).
5. If AI Studio's GitHub importer cannot choose a nested Gradle root from a monorepo, download/export this project directory as its own folder and import that folder. Do not import root HTML files.
6. Sync Gradle and run app. Right visual panel must show the Compose dashboard from MainActivity.kt.
7. Set UMP Pro as the current active preview target and keep that preview open while working.
8. Capture phone and large-screen preview layouts. Test SAF selection and GLES capability/fallback.

## Prompt after import

Read Universal-Media-Player-Pro/AGENTS.md and docs/AI_STUDIO_MASTER_PROMPT.md in full. This nested Gradle project is authoritative. Keep Android platform selected, build the native app and leave Universal Media Player Pro active in the right visual preview. Do not switch to React, HTML, WebView, Three.js or a browser preview. Only selected HTML-file handoff may open external browser via Apache localhost server.

## AI Studio preview limitations

Visual preview is an emulator, not physical-device proof. It may not expose every codec, SAF provider, GPU extension or foreground-service behavior. Implement capability fallbacks, capture unresolved items and add physical-device tests. Never call Apache, decoder or 3D format fully tested because dashboard renders.

## Expected initial preview

- Native Material3 dashboard branded Universal Media Player Pro.
- Developer label Victory Ukpong in About/Settings.
- Files, Images, Video, Audio, 3D and Tools destinations.
- Working SAF folder selector and status display.
- Native OpenGL ES panel showing actual GPU string or a clear fallback.
- Honest development-status badges for incomplete media features.
