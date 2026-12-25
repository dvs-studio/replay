# MotionBridge Studio: Agent Handover

Last updated: 2026-12-24. This file is for the next agent or developer picking up the project. Read it first, then `MotionBridge_API_Reference.md` for code bookmarks.

---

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
| `/home/claude/build.py` | Assembles the single file from sources and vendored libraries |
| `/mnt/user-data/outputs/MotionBridge_API_Reference.md` | Code bookmarks and API index |
| `/mnt/user-data/outputs/MotionBridge_Agent_Handover.md` | This file |

**Build prerequisites** (not durable across sessions; reinstall if missing):
- `/tmp/mb/node_modules` with `three@0.128.0`, `fflate@0.7.4` and `tailwindcss@3`.
- `build.py` reads from these paths and writes `/tmp/mb/out.css` for Tailwind.
- Test scripts used during development live in `/tmp/mb/` (`t.py`, `t2.py`, `t3.py`, `t5.py`, `t6.py`, `t7.py`). They drive Chrome via Playwright. Chrome is at `/usr/bin/google-chrome`. Playwright and Pillow are needed.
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

## 4. Current state

- Single-file build works. No console errors in the test runs.
- All user-requested features in the first brief are present except the items in the to-do list below.
- The app is not yet tested against real Mixamo, Rigify, or game-engine exports. Those are the most valuable next tests.

---

## 5. To-do list (open, in priority order)

1. **Real-file testing.** Try Mixamo FBX, Rigify GLB and a CMU BVH from the user's own library. Report any mismatch to a retarget bug.
2. **Manual keyframe assignment.** Add keys, pose bones by hand, auto-key on change. Not started. The user explicitly listed this as a to-do.
3. **Clip editing.** Curve or graph editor, per-key value editing, easing. Not started.
4. **Object animation tools.** Props currently follow their parent bone. They have no own timeline.
5. **Spine spline with Bézier handles.** Future item. The current spine uses a temporary CCD IK in `retarget.js:155`.
6. **Foot locking and full-body IK.** Not started.
7. **Project save and reopen.** Save timeline, maps and clips to a file. Not started.
8. **Audio track and waveform for lip sync.** Not started.
9. **Texture export in FBX.** Currently not written.
10. **BVH shape-key or face data.** BVH has no format for it. Consider a sidecar JSON if needed.

---

## 6. Design decisions to keep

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

---

## 9. Quick start for the next agent

1. Read this file, then `MotionBridge_API_Reference.md`.
2. Confirm `/tmp/mb/node_modules` exists. If not, reinstall the three packages listed in section 2.
3. Edit the files in `/home/claude/src/`. Rebuild with `python3 build.py`.
4. Test with the scripts in `/tmp/mb/`. Watch the console for errors.
5. Copy the built file to `/mnt/user-data/outputs/` and send it to the user.
6. Update this handover file when the state changes.
