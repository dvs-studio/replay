# Code Bookmarks

Production source: Universal-Media-Player.html. Search the exact marker/symbol names; line numbers are approximate and may move.

## HTML landmarks
| Approx. line | Selector/marker | Purpose |
|---:|---|---|
| 332 | PRIMARY_MENU_BUTTON | Single main menu icon |
| 343 | HOME_HERO | Home/open actions |
| 375 | MEDIA_BROWSER | Media grid/list |
| 397 | MAIN_MENU | Menu and settings |
| 485 | stereoIframe | Optional stereo preview |
| 494 | reviewTop | Review navigation |
| 510 | controller | Lower-third controls |
| 519 | filePicker | Local media picker |

## CSS landmarks
- RESET_AND_TOKENS — theme palette and --ump-ui.
- APP_SHELL — main layout/header.
- HOME_HERO — landing screen.
- MEDIA_GRID — media browser.
- CONTROLLER (lower third) — lower-third controller.
- REVIEW — media viewing surface.
- DIALOGS — settings/modals.

## JavaScript landmarks
- VERSION / CFG / DEFAULTS — configuration.
- classify() / isPanorama() — media classification.
- ICONS / LOGO_B64 — embedded SVG registry and brand mark.
- Diag — browser/codec/GPU diagnostics.
- LibLoader — Three.js dependency loading.
- UIScale — interface scale engine.
- Gesture — mode-sensitive gestures.
- makeEntry() / entryURL() / releaseEntry() — local file lifecycle.
- Viewers.image / video / pano / model — viewer implementations.
- disposeTree() — WebGL cleanup.
- Stereo — optional stereoscopic preview.
- buildController() — lower-third controls.
- Dialogs — settings and info.
- wireGlobalEvents() / boot() — input bindings and startup.

Update this file whenever source sections or key functions move.
