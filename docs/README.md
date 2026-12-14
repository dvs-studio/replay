# Replay documentation

Replay is a local-first HTML5 media viewer. Application markup, CSS and first-party JavaScript are embedded in the app HTML.

## Builds
- Universal-Media-Player.html uses the neighbouring JS/ folder for pinned third-party libraries.
- Universal-Media-Player-Standalone.html embeds the required runtime and add-on loaders in inert Base64 blocks, injecting each when first needed. It is intended to work as one HTML file.

## Viewers
- Image review with pan, zoom, rotate, fit and actual size.
- Browser-native audio/video playback, depending on browser codec support.
- 360-degree equirectangular photo/video viewing.
- 3D model viewing: GLB/glTF, OBJ, STL, PLY, 3DS, LWO and FBX.
- BVH skeleton and motion preview, with an animation timeline/player.
- Optional stereo preview, disabled by default.

The model viewer supports automatic centering/framing, base-material fallback for custom or unsupported shader materials, model turntable rotation and previewing cameras embedded in imported scenes.

## Browser boundaries
Video/audio codec support, file/folder pickers, local storage, fullscreen and device orientation vary by browser. External model textures or sidecar files may not be available when only a single source file is selected. A self-contained GLB remains the most portable model option.
