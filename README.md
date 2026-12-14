# Replay — Universal Media Player

Replay is a local-first HTML5 media review application.

- Universal-Media-Player.html — main app; first-party HTML, CSS and JavaScript are embedded, with third-party libraries stored under JS/.
- Universal-Media-Player-Standalone.html — one HTML file with the runtime and model loaders embedded as Base64 vendor blocks. The app loads them on demand.

Viewer families include images, browser-native audio/video, equirectangular 360-degree images/video, and 3D/animation files including GLB/glTF, OBJ, STL, PLY, 3DS, LWO, FBX and BVH.

Engineering documents:
- docs/AGENTIC_HANDOVER.md
- docs/IMPLEMENTATION.md
- docs/CODE_BOOKMARKS.md
- docs/CHANGELOG.md

The application opens user-selected files locally in the browser. It does not upload their media.
