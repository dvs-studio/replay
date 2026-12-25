# PLY to GLB Converter: Agent Handover

Last updated: 2026-12-25. Read this first, then `PLY_Converter_API_Reference.md`.

## Changelog
- 2026-12-25: the user asked for the converter to be left unchanged. Texture editing moves to a separate app (`Quick_Model_Editor_Development_Plan.md`).

**Do not modify the converter unless the user asks.**

## 1. What it is

A single-file, offline HTML5 app that turns SAM 3D Gaussian splat PLY files into a textured, unlit GLB with a real mesh and UVs.

## 2. Files

| File | Purpose |
|---|---|
| `/mnt/user-data/outputs/PLY_to_GLB_Converter.html` | Shipped app |
| `/home/claude/ply2glb/{app.js, worker.js, page.html, build.py}` | Sources |
| `/home/claude/shared/free-orbit.js` | Camera shared with MotionBridge |

Build: `cd /home/claude/ply2glb && python3 build.py`. Needs `/tmp/mb/node_modules` with `three@0.128.0` (reinstall if missing). Tests: `/tmp/mb/ply_test2.py` (Playwright, synthetic splats), `/tmp/mb/h/m.js` and `d.js` (Node checks of mesh and displacement accuracy), `/tmp/mb/h/bl.py`, `bl2.py` (Blender import checks).

## 3. User requirements (from the conversation)

- Loading only shows the splats. Construct, then bake, then export, each on a button press.
- One construction slider only (Density). Unlit diffuse only: no roughness, metallic, normal or AO maps.
- Manual texture size, quad conversion as an experimental copy, clean dark UI, no placeholders.
- Added 2026-12-25: displacement bake from the PLY itself (not from texture detail), and no pole lock in the viewport.

## 4. History

1. First build delivered with construct, unwrap, bake, GLB/OBJ/PNG export and quads.
2. Fixed: blank Before view (splat quads were back-face culled); inside-out mesh (reversed winding); hollow double shell at high Density; ring artefacts.
3. Added displacement (16-bit PNG, preview toggle, "Displacement Map" view, displaced GLB, OBJ `disp` line) and FreeOrbit.

## 5. State and limits

- Tested only with synthetic splats, never a real SAM 3D file. **This is the most valuable next test.**
- Own chart unwrapper (not xatlas). Coverage on test models is roughly 50 to 65%.
- GLB stores triangles only; "Export Quad OBJ" keeps true quads.
- Baking at 2048 with displacement took about 30 s on the test machine (software rendering host).
- Displacement detail is limited by splat size.

## 6. To-do (open)

1. User tests with real SAM 3D PLY files. No code changes unless the user asks.

## 7. Working preferences (from the user)

Complete replacement files rather than patches; a heads-up before extra scope or files are needed; plain-language status.

## 8. Related project

MotionBridge Studio (animation suite) has its own two MD files. The only shared code is `shared/free-orbit.js`. Models exported here can be opened in MotionBridge with Open Model or Add Object. They have no skeleton, so they act as static props there.
