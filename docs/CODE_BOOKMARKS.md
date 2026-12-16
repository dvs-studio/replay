# Code Bookmarks

Production app code is in Universal-Media-Player.html. The standalone app is generated; edit the main HTML and rerun the workflow rather than patching the standalone.

## HTML and CSS landmarks
- #homeContent — main home scroller with flex/min-height constraints.
- #browserView, #mediaGrid — nested media browser scroll chain.
- #menuScroll — drawer scroll viewport.
- #modelCanvas — model and skeleton render target.
- #controller, #ctrlMain, #ctrlOpts — lower-third playback/model controls.
- RESET_AND_TOKENS, APP_SHELL, MEDIA_GRID, CONTROLLER (lower third), DIALOGS — CSS section markers.

## JavaScript landmarks
- CFG.MODEL_EXT, CFG.THREE_UMD — supported extensions and local parser paths.
- LibLoader.ensureThree, LibLoader.ensureUMD — local or inert-embedded dependency loading.
- Gesture.bind — touch/pointer interpretation; wheel zoom stays local to the media canvas.
- Viewers.model.mount — model/animation format dispatch.
- Viewers.model.prepareMaterials — base material fallback.
- Viewers.model.place, frameCamera — bounds, auto-centering and preview camera.
- Viewers.model.installAnimations, setAnimationClip, toggleAnimation, seekAnimation — animation system.
- Viewers.model.setPresentationCamera, cameraOptions — imported camera presentation.
- Viewers.model.startLoop — animation mixer, turntable and render loop.
- buildController — context-aware lower-third control builder (`#modelBoneSelect`, `#modelCameraSelect`, `#shadeSeg`).
- syncCapabilityControls — runtime enable/disable + tooltip sync for capability-dependent buttons, menus, and selectors.
- debounce — search input debouncer used by `wireGlobalEvents()`.
- UIScale, Dialogs.uiScale — UI scaling and dialogs (`Dialogs.stereo`, `Dialogs.newPlaylist`, `Dialogs.diagnostics`).
- TempGalleryStore — temporary IndexedDB gallery cache (`ump_replay_temp_gallery`) for mobile browser persistence.

## Build bookmarks
- JS/three/build-umd.py — classic Three.js r149 loaders.
- JS/three/build-animation-loaders.py — FBX/BVH bundling.
- tools/embed_icons.py — MIT iconfont embed/map generation.
- tools/build_standalone.py — embedded vendor-block standalone build.
- .github/workflows/vendor-three.yml — dependency build, standalone generation and Node syntax validation.

Update bookmarks when symbols or markers change.
