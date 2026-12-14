You are continuing Replay Android in repository dvs-studio/replay on branch main.

Read first:
1. Android/AGENT_HANDOFF.md
2. Android/README.md
3. Android/DEVICE_TEST_PLAN.md
4. Android/ICON_BRIEF.md
5. docs/AGENTIC_HANDOVER.md
6. docs/IMPLEMENTATION.md

Android is isolated under Android/. Web entry is Android/site/index.html; native Kotlin WebView shell is Android/native/. Do not overwrite or redesign the desktop root application.

Tasks:
- Run .github/workflows/build-android.yml, compile and fix all Gradle/Kotlin/manifest/dependency errors.
- Verify WebViewAssetLoader routing, file chooser, SAF tree picker, persisted URI permission, directory listing and chunked reads.
- Test WebToApp local HTML import with System WebView and Folder capability enabled; retain standard file input fallback when it is off.
- Test devilAPI/web2apk using the published Pages URL and record its online dependency.
- Finish touch UI while retaining image-first and 3D-by-selection behavior.
- Test static HTML local CSS, scripts, images, fonts and navigation. Do not weaken CSP or sandbox. Design a local HTTP origin for dynamic fetch/XHR, ES module imports, WASM, service workers or origin-bound apps.
- Generate adaptive launcher, monochrome and notification icons following Android/ICON_BRIEF.md; preserve licences.
- Test media, 3D, animation, memory and large folders on a real Android phone.
- Update the handoff, README, test plan and changelog with actual outcomes.

Do not claim physical-device tests passed unless performed. Never commit signing keys/passwords. Keep work on main unless repository policy requires otherwise.
