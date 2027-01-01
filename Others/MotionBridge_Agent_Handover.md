# MotionBridge Studio: Agent Handover

Last updated: 2026-12-26. This file is for the next agent or developer picking up the project. Read it first, then `MotionBridge_API_Reference.md` and `MotionBridge_Changelog.md` for code bookmarks and change history.

---

## Changelog
- 2026-12-26 (v2): Implemented Phase 1 features (`1A–1Q`), multi-character scene manager, `.mbproj.json` save/reopen, shared Undo/Redo stack, Clay/Matcap preview, 3D Gizmo, Ball Offset IK handles, FABRIK + IK bake, Part animation path, Bezier spine, Pose drawing pen, Tail damped follow-through bake & visual hide, Intelligent Timeline Bezier Path Layer with offline Semi-AI Gait Choreographer (`parseAIPrompt`), right-click strip context menu, and Studio UI polish. All headless Chrome Playwright tests passed (0 errors, 0 network requests). See `MotionBridge_Changelog.md`.
- 2026-12-25 (plan): added the phased feature plan (section 5) and code bookmarks for it (API reference, section 8). No app code changed.
- 2026-12-25: finger poses, floating controllers, locomotion, full orbit, timeline scrollbars and height, clean timeline on new model, view-only scale.

## 1. Project in one paragraph

MotionBridge Studio is a single-file, offline HTML5 animation studio built on Three.js r128. It opens GLB, glTF, FBX and BVH files, lets you retarget animation between rigs of different naming and shape, mix clips on a layered timeline, bake the result, and export GLB, glTF, FBX, BVH and JSON. It also has Papagayo lip sync and a random or procedural blink editor. The shipped deliverable is `MotionBridge_Studio.html`, about 1.1 MB, with all libraries inlined. It works from `file://` with no network.

The user's original reference is "MotionBridge Studio – Repaired & Redesigned.html". The user's rebuild request is "Motion Builder 2.html", which had a startup crash (`THREE.CapsuleGeometry` does not exist in r128) and discarded a GLB's own clips when that GLB was the first file loaded. Both are fixed.

---

## 2. Deliverables and where they are

| File | Purpose |
|---|---|
| `/mnt/user-data/outputs/MotionBridge_Studio.html` | Shipped app (single file) |
| `/home/claude/MotionBridge_Studio.html` | Same build, working copy |
| `/home/claude/src/*.js`, `body.html`, `style.css` | Editable sources |
| `/home/claude/shared/free-orbit.js` | Camera control shared with the PLY converter (rebuild BOTH apps after editing) |
| `/home/claude/build.py` | Assembles the single file from sources and vendored libraries |
| `/mnt/user-data/outputs/MotionBridge_API_Reference.md` | Code bookmarks and API index |
| `/mnt/user-data/outputs/MotionBridge_Agent_Handover.md` | This file |

**Build prerequisites** (not durable across sessions; reinstall if missing):
- `/tmp/mb/node_modules` with `three@0.128.0`, `fflate@0.7.4` and `tailwindcss@3`.
- `build.py` reads from these paths and writes `/tmp/mb/out.css` for Tailwind.
- Test scripts used during development live in `/tmp/mb/` (`t.py`, `t2.py`, `t3.py`, `t5.py`, `t6.py`, `t7.py`, and `mbt.py`, `mbt2.py` for the 2026-12-25 features). They drive Chrome via Playwright. Chrome is at `/usr/bin/google-chrome`. Playwright and Pillow are needed.
- Blender-side checks used `bpy` in a venv at `/tmp/mb/bv`. This is optional.

Rebuild: `cd /home/claude && python3 build.py`.

---

## 3. History of this work (conversation summary)

1. **Diagnosis of Motion Builder 2.** Startup crash from `CapsuleGeometry`. The loader also dropped the clips of the first GLB. The user's original project had no demo rig in the file they wanted to work from.
2. **Rebuild of the engine** (`core`, `demo`, `retarget`, `io`, `fbx`, `timeline`, `face`, `ui`):
   - Demo humanoid with 55 bones (feet, toes, fingers, jaw, eyes) and a soft-skin body. Shape keys for blink and visemes.
   - Walk, Run and Wave authored on the reference skeleton, then retargeted to any rig. Built-ins come back on every new humanoid model. They can be deleted and restored.
   - Name-based and shape-based bone mapping for Mixamo, CMU (two styles), Rigify, Faceit, Unreal-style spine names, and name-free skeletons.
   - Frame-by-frame retargeting in world space, with a character basis, height scaling, a spine chain (start and end chosen by the user), and a temporary CCD IK that fits the chest.
   - Timeline mixer with layers (Replace or Add), bone masks, strips with blends, trim, split, repeats, auto-blend, bake, and per-clip solo preview.
   - Keyframe view with box select, delete, clone-to-playhead and simplify. Manual key insertion is intentionally excluded.
   - Papagayo `.dat` loader and blink generator (random and procedural).
   - Props parented to bones.
   - Exporters: GLB, glTF, FBX (binary 7.4, written from scratch), BVH, JSON.
3. **Verification:**
   - Exported GLB, glTF and FBX re-imported with the three built-in cycles within about 1 cm of the original pose (sampled at three times and several joints).
   - Blender 4.x opened the GLB and FBX. Bone count (55), shape keys and animation were present, and the sampled joint positions matched.
   - BVH re-import worked, with zero error on the sampled pose.
   - Retargeting tested on synthetic BVH skeletons: CMU (two styles), Rigify, anonymous `jNN` names, and a Z-up rig. The arm and leg motion was correct on each. The Z-up case gave an arm reading that was a sign error in the test file, not in the app.
   - Drag and drop: BVH on the demo, GLB as a model replacing the demo, FBX as an append. No console errors and no network requests.
   - Keyframe delete and undo, layer split and undo, strip drag, bake, solo auto-return, lip-sync and blink layer creation, object parent, rename to Rigify, retarget re-run, skin base, and all exports (no console errors).
4. **Fixes in the last sessions:**
   - Demo rig startup crash fixed. The bone map now matches all 55 slots.
   - Built-in clips are restored in their original order.
   - Skin base probe is skipped on `file://` to avoid a CORS error.
   - Wave_Idle: palm was facing backward. Hand rotation is now computed from the forearm's world orientation so the palm faces forward (+Z) and the fingers point up. Verified numerically (palm normal `[0,0,1]`) and from a front render.
5. **Model switch:** the session moved to Haiku 5.5 at the user's request. No code change is involved.

---

### Session of 2026-12-25 (user requests and results)

The user asked, in this order of priority: finger pose library, timeline and UI fixes (together with the PLY converter, converter first), then:

- **No pole lock** in either viewport: `shared/free-orbit.js`.
- **Physical scrollbars**, horizontal and vertical, on both timeline views; keyframe view got zoom (− +) so it can scroll sideways.
- **Height toggle** ("Height: locked / manual") with Taller and Shorter buttons; the drag bar only works when manual.
- **New model = clean timeline** with only the model's default clip. Presets still load into the library. A model with no clips starts empty. The demo rig starts with Walk_Cycle (our choice; the user did not name one). Added "Clear timeline".
- **Preview scale is view-only.** Before this, the scale reached exports and the retarget chest IK.
- **Floating IK controllers** (hips, spine, head, hands, feet), **IK locomotion** with foot lock, **finger pose library**: `src/controls.js`.

Verified in Chrome by script: default timeline on demo and GLB; export scale stays 1 at 3.98× preview; scrollbars and height buttons; camera passes over both poles; finger distances for all poses (Fist, Peace, Thumbs up checked visually); hand pin reaches its goal exactly; feet stay put when hips move; walk to a clicked point with zero median foot slip; all exports without errors.

---

## 4. Current state

- Single-file build works. No console errors in the test runs.
- All features requested so far are present except the items in the to-do list below.
- The app is not yet tested against real Mixamo, Rigify, or game-engine exports. Those are the most valuable next tests.

---

## 5. Plan and to-do list

Feature IDs match API reference section 8. Build simple tools before advanced ones.

### Phase 1: build
1. **Foundation:** 1F more characters, 1D project save, 1E shared undo.
2. **Keyframes and clips:** 1A keyframes, 1B clip editing on a live copy, 1C clone colour and badge.
3. **Viewing and handles:** 1G clay/matcap, 1I gizmo, 1J ball-handle controller type.
4. **Groups and IK:** 1H grouping, 1K IK bake, 1L part paths, 1M Bezier spine, 1N locomotion path.
5. **Advanced:** 1O pose pen, 1P tail bake, 1Q tail hide.

### Phase 2: manual testing and debugging
Then ship back to Claude for master finishing.
- [ ] Mixamo FBX, Rigify GLB and a CMU BVH load and retarget
- [ ] Each clip edit leaves the original clip unchanged
- [ ] Project save, reload, and compare
- [ ] Exports contain no preview material, scale or hidden-tail effect
- [ ] Undo and redo across keyframes, IK and groups
- [ ] Foot slip on a curved path
- [ ] Two or more characters play independently
- [ ] No console errors; works offline

### Phase 3: future
3A skirts, wrappers and flags.

### Other open items
Audio waveform for lip sync; FBX texture export; BVH face sidecar.

### Decisions (2026-12-25)
- IK is baked into keys. No live IK modifier.
- Spine and path curves are temporary tools that rewrite timeline keys.
- Edited clips are copies, never the original, shown in a different colour.
- Clip copies are saved in the project file (**Claude's default; the user has not confirmed**).
- Tail hiding is visual only.
- Matcaps: built-in and user files.
- "Speaks the entire animation" was read as "plays the entire animation".
- A separate **Quick Model Editor** is planned (`Quick_Model_Editor_Development_Plan.md`). The PLY converter is not to be modified.

---

## 6. Design decisions to keep

- **Planned tools keep the same rule:** they write keys only when the user bakes or applies.
- **Controllers are non-destructive.** They run after pose evaluation; only Bake or "Add to timeline" creates data.
- **Viewport transforms are not data.** `S.locoGroup > S.wrapper > model root`. `withExportState` neutralises preview scale and locomotion; `compileClip` detaches the root while retargeting.
- **New models start clean.** Do not put preset cycles on the timeline automatically.

- **One file, no network.** All JS is inlined. Tailwind is compiled to CSS and inlined. Nothing loads from a CDN at runtime.
- **Retarget in world space.** Rotations are transferred as world deltas through a character basis, so rest-pose differences and axis conventions do not break the animation.
- **Built-in cycles are authored once** on the reference skeleton, then retargeted. They are not tied to one rig.
- **Native clips are not retargeted.** `compileClip` skips clips whose source rig is the current model.
- **Keyframe edits clear `clip.src`.** This stops a later retarget from overwriting the user's edits. Keep this rule.
- **Undo** keeps 30 snapshots of layers and clips. Key edits and timeline edits share one stack.
- **Mapping edits in the Retarget panel** only take effect after "Re-run retargeting". The user asked for an explicit step.

---

## 7. Style and working preferences (from the user)

- Prefer complete replacement files over patch commands. When changing a source file, send or write the whole file, not a diff.
- Give a heads-up when extra scope or files are needed before code is written.
- The user works in plain language and expects a short status update after each block of work.
- Deliverables go to `/mnt/user-data/outputs/` and are sent with the file-send tool.

---

## 8. Known issues and risks

- The FBX writer is hand-written. Only the tested paths (Blender import, re-import in the app) are verified. Other readers may reject edge cases (for example, unusual Euler orders on quaternion keys).
- Quaternion-to-Euler conversion in FBX uses an unwrap step. Very fast spins may still look odd in some readers.
- `probeSkinBase` does nothing on `file://`. The user must choose `default.glb` with the button.
- The Papagayo parser accepts only the `MohoSwitch1` header and integer frame lines.
- Blink and lip-sync shape-key guesses use name patterns. Unusual names need manual selection.
- The demo face and eye morph targets are procedural. They are not art-quality.
- Finger poses and controllers are tested on the demo rig only. Unusual hands (no mapped fingers, very different thumb placement) may need tuning in `handPoseQuats`.
- Locomotion expects an in-place or forward walk cycle; side-step or turning clips will slide.

---

## 9. Quick start for the next agent

1. Read this file, then `MotionBridge_API_Reference.md`.
2. Read the converter handover too if you touch the shared camera. Confirm `/tmp/mb/node_modules` exists. If not, reinstall the three packages listed in section 2.
3. Edit the files in `/home/claude/src/`. Rebuild with `python3 build.py`.
4. Test with the scripts in `/tmp/mb/`. Watch the console for errors.
5. Copy the built file to `/mnt/user-data/outputs/` and send it to the user.
6. Update this handover file when the state changes.
