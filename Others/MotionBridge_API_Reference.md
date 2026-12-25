# MotionBridge Studio: API Reference and Code Bookmarks

Quick reference for code review. Line numbers refer to the source files in `src/` (the build concatenates them in this order: `core.js`, `demo.js`, `retarget.js`, `io.js`, `fbx.js`, `timeline.js`, `face.js`, `scroll.js`, `controls.js`, `ui.js`). The shipped `MotionBridge_Studio.html` is one file that inlines the libraries and these sources.

Line numbers are current as of the latest build. If you edit a source file, re-run the bookmark search.

---

## 1. Architecture at a glance

| Layer | File | Responsibility |
|---|---|---|
| State and rigs | `core.js` | Global state `S`, humanoid slots, naming conventions, bone mapping, rig snapshot, clip channels |
| Built-in content | `demo.js` | Demo humanoid, soft skin generator, Walk/Run/Wave cycles |
| Retargeting | `retarget.js` | Frame-aware rotation transfer, spine chain, temporary IK, clip compile |
| Import and export | `io.js` | Parse GLB/glTF/FBX/BVH, export GLB/glTF/BVH |
| FBX writer | `fbx.js` | Binary FBX 7.4 encoder and exporter |
| Mixer | `timeline.js` | Layers and strips, pose composition, bake, undo, timeline view, keyframe view |
| Face | `face.js` | Papagayo `.dat` parser, lip-sync clip, blink generator |
| Dock scrollbars and height | `scroll.js` | Physical scrollbars, manual timeline height |
| Controllers | `controls.js` | IK handles, IK locomotion, finger pose library |
| Camera (shared) | `shared/free-orbit.js` | Orbit camera with no pole lock, also used by the PLY converter |
| UI and wiring | `body.html`, `style.css`, `ui.js` | Markup, styles, scene, model lifecycle, event wiring |

Data flow: a file is parsed into a `THREE.Object3D` tree, `makeRig` maps it to humanoid slots, and `sourceFrom` produces channel sets. Clips are compiled against the current target rig by `compileClip`. `composePose` mixes the timeline and `applyTimeline` writes it to the scene.

---

## 2. Core data model

| Name | Where | Shape |
|---|---|---|
| `S` | `core.js:10` | Global app state: `model`, `clips`, `layers`, `tl`, `solo`, `selClip`, `selStrip`, `selLayer`, `selBone`, `objects`, `display`, `orient`, `spine` |
| `SLOTS` | `core.js:26` | Canonical humanoid slots (Hips, Spine…Spine2, Neck, Head, Jaw, EyeL/R, per-side arm, hand, fingers 1-3, leg, foot, toe) |
| `FINGERS` | `core.js:25` | `Thumb, Index, Middle, Ring, Pinky` |
| `rig` | `makeRig` returns `{root, nodes, bones, rest, map}` | `rest` is a `Map<Object3D, {p,q,s,wp,wq,m,morph}>` snapshot of the rest pose. `map` is slot to bone |
| Channel | `channelsFromClip` returns `{key, node, prop, morph?, times[], values[]}` | `prop` is `position`, `quaternion`, `scale`, or `morph` |
| Clip | `newClip` returns `{id, name, source, channels, duration, loop, src?, builtin?}` | `source` is `builtin`, `original`, `imported`, `baked`, `lipsync`, `blink`, `pose`, or `copy`. `src` holds the retarget source (rig and channels) |
| Layer | `newLayer` (`timeline.js:2`) | `{id, name, mute, solo, weight, mode: 'replace'|'add', mask: Set<uuid>|null, cycle, strips[]}` |
| Strip | `newStrip` (`timeline.js:3`) | `{id, clip, start, in, out, speed, repeat, blendIn, blendOut, weight}` |

---

## 3. Function index (bookmarks)

### 3.1 `core.js`: rigs and naming

| Symbol | Line | Purpose |
|---|---|---|
| `conventionName(scheme, slot)` | 34 | Builds a bone name for Mixamo, CMU, Rigify or Faceit from a slot |
| `norm(name)` | 58 | Lower-cases and strips prefixes (`mixamorig`, `DEF-`, and so on) for comparison |
| `sideOf(raw)` | 60 | Detects Left or Right from a bone name (`foo.L`, `LeftArm`, `lUpLeg`) |
| `mapByNames(bones)` | 74 | Name-based slot detection. Handles Rigify, CMU (collar and elbow styles), Mixamo, Unreal spine names, and Faceit |
| `mapByShape(bones)` | 135 | Fallback: detects hips, legs, spine and arms from the skeleton's shape when names fail |
| `makeRig(root)` | 180 | Builds the rig snapshot. Runs `mapByNames`, then `mapByShape` if the core slots are missing |
| `resetPose(rig)` | 202 | Restores every node's rest position, rotation, scale and morph values |
| `channelsFromClip(clip, root)` | 221 | Converts a `THREE.AnimationClip` to channels. Shape-key tracks fan out to each morph |
| `sampleChannel(ch, t, out)` | 250 | Samples one channel at time `t` (linear, quaternion slerp) |
| `simplify(ch, tol)` | 265 | Removes keys that linear interpolation already reproduces |
| `clipType(channels)` | 287 | Returns `Bones`, `Shape keys`, or `Bones + Shape keys` |
| `newClip(...)` | 292 | Clip constructor |
| `getClip(id)` | 296 | Looks up a clip in `S.clips` |

### 3.2 `demo.js`: demo rig and built-in cycles

| Symbol | Line | Purpose |
|---|---|---|
| `V(x,y,z)` | 2 | `THREE.Vector3` shorthand |
| `buildReferenceSkeleton()` | 4 | Builds the demo skeleton with Mixamo names. Feet, toes, eyes, jaw and fingers included |
| `skinRadius(slot, len, H)` | 37 | Soft-skin radius per slot |
| `boneTail(rig, bone, slotOf)` | 45 | Bone tip used for the octahedral display and the soft skin |
| `buildSoftSkin(rig, color, opacity)` | 76 | Generates a skinned tube mesh bound to the rig's bones (used for the Skin view and the demo body) |
| `bindSkin(mesh, parent)` | 123 | Adds a skinned mesh to a parent and binds it to its bones |
| `buildDemoFace(headBone, headPos)` | 131 | Eyes with blink morphs and mouth with nine viseme morphs |
| `buildDemoModel()` | 163 | Assembles the demo rig |
| `qE(x,y,z)` | 174 | Euler to quaternion helper |
| `builtinSource()` | 178 | Authors Walk_Cycle, Run_Cycle and Wave_Idle on the reference skeleton |

Wave_Idle, right hand: the palm normal is local +Y and the fingers run along local -X. The hand rotation is computed from the forearm's world orientation so the palm faces +Z (forward) with fingers up. A small sideways sway is applied around world Z. See `demo.js`, the block that starts at the `forearmWorld` comment.

### 3.3 `retarget.js`: retargeting

| Symbol | Line | Purpose |
|---|---|---|
| `characterBasis(rig)` | 2 | Character frame (left, up, forward) from the rest pose, snapped to world axes |
| `ALIGN_CHILD` | 17 | Child slot used to align each bone's direction (for example, Arm to ForeArm) |
| `chainBetween(start, end)` | 24 | Bone chain between two bones, inclusive |
| `spineChain(rig, override)` | 29 | Spine chain from the mapped spine, or from a user-chosen start and end |
| `retargetChannels(src, tgt, opts)` | 39 | Main retarget. Samples the source per frame, transfers world-space rotation deltas through the character frame, scales hips translation by height, and interpolates the spine. Shape keys are copied by name. Output is simplified |
| `spineIK(src, tgt, chain, out, C, frames, fps)` | 155 | Temporary CCD IK that moves the target chest toward the source chest position (`opts.ik`) |
| `compileClip(clip)` | 192 | Recompiles one clip for the current target. Native clips are left alone. Non-humanoid clips match nodes by normalized name |
| `recompileAll()` | 216 | Recompiles every clip and returns the time taken |

### 3.4 `io.js`: import and export

| Symbol | Line | Purpose |
|---|---|---|
| `baseName(name)` | 2 | File name without extension |
| `parseFile(file, extraFiles)` | 5 | Parses `.glb`, `.gltf`, `.fbx` or `.bvh`. Texture URLs resolve to uploaded companions or to a 1×1 placeholder (no network) |
| `uniquifyNames(root)` | 34 | Makes node names unique (`name`, `name_1`, …) |
| `bvhChannels(parsed)` | 44 | Binds BVH tracks to bone objects directly |
| `sourceFrom(parsed, fileName)` | 58 | Returns `{rig, sets}` with one set per animation |
| `download(data, name, type)` | 74 | Triggers a browser download. Stores the last blob in `window.__lastExport` |
| `toThreeClip(clip)` | 84 | Converts an app clip to a `THREE.AnimationClip` for the GLTF exporter |
| `exportMaterial(m)` | 103 | Copies a material into an exporter-safe `MeshStandardMaterial` |
| `withExportState(fn)` | 113 | Resets the pose, swaps materials and morph names for export, then restores everything |
| `exportGLTF(binary)` | 138 | GLB or glTF export with all clips |
| `exportBVH(clip)` | 151 | BVH export. Rest offsets are world-space and rotations are ZXY. Hips carry position |
| `safeFile(s)` | 194 | Makes a file-name-safe string |

### 3.5 `fbx.js`: FBX writer

| Symbol | Line | Purpose |
|---|---|---|
| `FB` | 2 | Typed property helpers (I, L, D, S, R, C, and arrays) |
| `N(name, props, kids)` | 6 | FBX node constructor |
| `P(...)` | 7 | `Properties70` entry constructor |
| `KTIME` | 10 | FBX time unit (46186158000 per second) |
| `encodeFBX(top)` | 12 | Binary FBX 7.4 encoder with footer |
| `fbxEuler(q, prev)` | 55 | Quaternion to Euler (order ZYX), unwrapped for continuity |
| `exportFBX()` | 67 | Writes Model, Geometry, Material, Skin, Cluster, BlendShape, AnimStack and Curve objects |

### 3.6 `timeline.js`: mixer

| Symbol | Line | Purpose |
|---|---|---|
| `newLayer(name)` | 2 | Layer constructor |
| `newStrip(clip, start, o)` | 3 | Strip constructor |
| `stripLen(s)` / `stripEnd(s)` | 6 / 7 | Strip duration and end time, including speed and repeats |
| `findStrip(id)` | 8 | Returns `[layer, strip]` |
| `applyClip(clip, t)` | 11 | Plays one clip alone on the rest pose (keyframe preview and solo) |
| `maskAllows(mask, ch)` | 22 | Checks a layer mask against a channel |
| `activeStrips(layer, t)` | 28 | Strips active at `t`, with blend weights, speed, and layer cycling |
| `composePose(t)` | 51 | Mixes every layer bottom to top. Replace or Add modes, weight, mute and solo, cross-fades overlapping strips |
| `applyTimeline(t)` | 97 | Writes `composePose` to the scene |
| `bakeTimeline(name)` | 118 | Samples the timeline at `S.tl.fps` and returns a new `baked` clip |
| `snapshot()` / `undo()` | 148 / 154 | Undo stack (30 steps) for timeline and key edits |
| `fitEnd()` | 160 | Sets the timeline end to the last strip end |
| `splitStrip(layer, s, t)` | 165 | Splits a strip at `t`. Expands repeats first |
| `autoBlend(layer)` | 186 | Cross-fades adjacent strips on one layer |
| `renderTimeline()` | 202 | Draws the lanes, strips and layer controls |
| `updatePlayhead()` | 231 | Updates playhead, scrubber and time readouts |
| `timelinePointer(e)` | 245 | Pointer handling: strip drag, trim, move between layers, layer buttons, seek, add layer |
| `KEY` | 322 | Keyframe view state |
| `drawKeys()` | 336 | Canvas keyframe editor |
| `keysPointer(e)` | 371 | Click and box select, and scrub from the ruler |
| `selectedKeys()` | 403 | Groups selected keys by channel |
| `deleteKeys()` | 408 | Removes selected keys and clears `clip.src` so retarget will not overwrite edits |
| `cloneKeys()` | 422 | Copies selected keys to the playhead time |

### 3.7 `face.js`: lip sync and blink

| Symbol | Line | Purpose |
|---|---|---|
| `PHONEMES` | 2 | `rest, AI, E, O, U, etc, L, WQ, MBP, FV` |
| `GUESS` | 3 | Shape-key name guesses for each phoneme |
| `JAW_OPEN` | 9 | Jaw opening per phoneme, used when no shape keys are mapped |
| `allShapeKeys()` | 11 | All morph names on the current model |
| `guessKeys(ph)` | 16 | Finds the best shape-key match for a phoneme |
| `parsePapagayo(text)` | 26 | Parses a `MohoSwitch1` `.dat` file |
| `morphChannelsFor(names, times, values)` | 36 | Builds morph channels across all meshes |
| `lipSyncClip(name, events, mapping, opts)` | 49 | Builds the lip-sync clip. Falls back to the jaw bone |
| `rng(seed)` | 85 | Seeded random generator (mulberry32) |
| `blinkTimes(o)` | 87 | Blink times: random (min/max gap, double-blink chance) or procedural (fixed interval) |
| `blinkClip(name, o)` | 100 | Builds the blink clip |
| `guessBlink(side)` | 114 | Guesses the eyelid shape key for a side |

### 3.8 `ui.js`: scene and wiring

| Symbol | Line | Purpose |
|---|---|---|
| `toast(msg, type)` | 6 | Status message |
| `initScene()` | 12 | Renderer, camera, controls, lights, floor, grid, wrapper group, click-to-select bone |
| `applyCurrent()` | 59 | Applies the solo clip or the timeline pose |
| `step(dt)` | 66 | Advances playback time (timeline or solo) |
| `loop()` | 88 | Animation frame: step, apply, update bone display, skin base, render |
| `buildBoneDisplay()` | 117 | Builds Line, Octa or Skin display |
| `updateBoneDisplay()` | 158 | Per-frame update of the octahedral and line displays |
| `applyVisibility()` | 187 | Skeleton, mesh and skin-base visibility |
| `setSkinBase(file)` | 197 | Loads `default.glb` as the skin base |
| `driveSkinBase()` | 209 | Retargets the live pose onto the skin base |
| `probeSkinBase()` | 229 | Tries to fetch `default.glb` next to the page (skipped on `file://`) |
| `addBuiltins()` | 238 | Adds built-in clips to a humanoid model, in built-in order |
| `defaultTimeline(own, isDemo)` | 256 | Starts a new model with a clean timeline holding only its default clip (a clip named idle/default, else its first; Walk_Cycle on the demo rig) |
| `setModel(root, sets, name, isDemo)` | 275 | Replaces the current model. Resets clips, layers and history |
| `frameCamera()` | 299 | Frames the camera on the rig |
| `applyOrient()` | 311 | Applies quarter-turn, **view-only** preview scale and floor grounding to `S.wrapper` |
| `autoOrient(quiet)` | 330 | Detects Z-up and flipped rigs, scales unit-mismatched rigs to human size |
| `openModel(file, extra)` | 350 | Opens a file as the base rig |
| `importAnimation(file)` | 357 | Retargets an animation file's clips into the library and adds a layer for each |
| `addLayerFor(clip, o)` | 375 | Adds a layer with one strip for a clip |
| `addObject(file)` | 383 | Loads a prop and parents it to the selected bone |
| `parentObject(obj, bone)` | 399 | Re-parents a prop and keeps its world transform |
| `handleFiles(files, mode)` | 410 | Entry point for picker and drop. Auto-detects model, animation, object, `default.glb` and `.dat` |
| `renderClips()` | 441 | Clip library cards |
| `clipAction(id, act)` | 453 | Play, loop, add, clone and delete actions for a clip |
| `maskPreset(layer, kind)` | 477 | Bone masks: Upper, Lower, arms, head, face keys, selected bone and children |
| `renderInspector()` | 493 | Strip and layer inspector |
| `renderObjects()` | 522 | Props panel |
| `currentMapRig()` | 534 | Chooses the rig shown in the Retarget panel |
| `renderRig()` | 539 | Mapping table, spine selectors, manual names |
| `retargetNow()` | 558 | Re-runs retargeting for all imported clips |
| `applyRename()` | 565 | Applies a naming convention or manual names to the rig and keeps track names in sync |
| `loadDat(file)` | 582 | Loads a Papagayo file |
| `renderFace()` / `blinkPreview()` | 587 / 602 | Face panel and blink preview |
| `refreshAll()` | 611 | Re-renders every panel |
| `wire()` | 626 | All event handlers: buttons, timeline, keys, inspector, drag and drop, shortcuts |
| `window.MotionBridge` | 859 | Debug handle exposed to the console (`S`, `exportFBX`, `pose`, `view`, and others) |

### 3.9 `controls.js`: controllers, locomotion, finger poses

Controllers never edit clips. `applyCurrent()` evaluates the animation and then calls `applyOverrides()` (hand poses, foot lock, IK). "Bake to new clip" records the result through `captureBones` in `timeline.js`.

| Symbol | Line | Purpose |
|---|---|---|
| `solveTwoBone(root, mid, end, target, pole)` | 20 | Analytic two-bone IK in world space; keeps the current bend direction, falls back to the pole |
| `IK_DEFS` | 38 | The seven controllers: hips, chest, head look-at, two hands, two feet |
| `CTL` | 47 | Controller state: `ik`, `pins`, `sel`, `hands`, `amount`, `loco` |
| `setPin(id, world)` | 73 | Pins a controller. Pins are stored in wrapper space, so preview scale does not move them |
| `applyIK()` | 80 | Order: hips, spine (CCD), head, limbs. Moving the hips keeps unpinned feet planted |
| `buildHandles()` | 128 | Floating handle meshes in the overlay scene (not bones, never exported) |
| `wireHandleDrag()` | 163 | Drag (Shift = depth), double-click to release, double-click floor to walk |
| `stripRootMotion()` | 217 | Removes horizontal hips drift so only the locomotion controller moves the character |
| `strideSpeed(clip)` | 227 | Measures ground speed from the planted foot, to avoid sliding |
| `applyFootLock()` | 266 | Locks a planted foot in world space and eases it out when it lifts |
| `stepLocomotion(dt)` | 285 | Destination or W/A/S/D / pad driving, turning, camera follow |
| `HAND_POSES` | 334 | Built-in finger pose library (17 poses): joint curl and knuckle spread in degrees |
| `handPoseQuats(side, name)` | 356 | Derives each rig’s own local rotations from its rest pose, so naming and bone axes do not matter |
| `handPoseToTimeline()` | 414 | Turns the preview into a `pose` clip on its own layer |
| `resetControls()` | 441 | Clears pins, poses and locomotion on model change |

**Add a finger pose:** add one line to `HAND_POSES`: `pose([thumb a, b, c], index, middle, ring, pinky, [spread i, m, r, p])`. The button appears automatically.

**Add a controller:** add an entry to `IK_DEFS`, then handle its id in `ikAvailable`, `effectorPos` and `applyIK`.

### 3.10 `scroll.js`: dock scrollbars and height

| Symbol | Line | Purpose |
|---|---|---|
| `holdRepeat(btn, fn)` | 2 | Press-and-hold repeat for physical buttons |
| `SCROLL` | 10 | Scroll model for each axis; reads the timeline or the keyframe view, whichever is showing |
| `updateScrollbars()` | 25 | Sizes and places the thumbs |
| `wireScrollbars()` | 37 | Arrows, thumb drag, track paging, and the height toggle with Taller / Shorter |

### 3.11 `shared/free-orbit.js` (shared by both apps)

| Symbol | Line | Purpose |
|---|---|---|
| `FreeOrbit` | 6 | Replaces `THREE.OrbitControls`. Elevation is unbounded and the camera up-vector follows it, so there is no pole lock. Same `target`, `update()`, `enabled`, `dispose()` API |

---

## 4. Keyboard and pointer

| Input | Action | Bookmark |
|---|---|---|
| Space | Play or pause | `ui.js` `wire()` keydown |
| X | Split selected strip at playhead | `wire()` keydown |
| Delete | Delete strip, or delete keys in keyframe view | `wire()` keydown |
| Ctrl/Cmd + Z | Undo | `undo()` in `timeline.js` |
| Left / Right | Step one frame | `wire()` keydown |
| Click on bone | Select bone | `initScene()` pointerup |
| Drag strip body | Move (can change layer) | `timelinePointer()` |
| Drag strip edge | Trim or stretch to cycles | `timelinePointer()` |
| W A S D | Drive locomotion (when on) | `wireControls()` |
| Shift + wheel in keyframes | Scroll sideways | `wire()` |
| Drag floating shape / double-click it | Pose and pin / release | `wireHandleDrag()` |
| Double-click floor | Walk there | `wireHandleDrag()` |
| Drag in keyframe view | Box select. Click a row label to select the row | `keysPointer()` |

---

## 5. Public output formats

| Export | Function | Notes |
|---|---|---|
| `.glb` / `.gltf` | `exportGLTF` (`io.js:138`) | All clips become GLTF animations. Shape keys are exported as morph targets. Preview scale and locomotion offset are removed by `withExportState` |
| `.fbx` | `exportFBX` (`fbx.js:67`) | Skin clusters, blend shapes and one AnimStack per clip. Textures are not written |
| `.bvh` | `exportBVH` (`io.js:151`) | Bones only. Exports the selected clip, or a baked timeline if none is selected |
| `.json` | inline in `wire()` (`ui.js`, `#expJson`) | Bone map, bones, shape keys, clips and layers |

---

## 6. Extension points

- **New naming scheme:** add a branch in `conventionName` (`core.js:34`) and a detection rule in `mapByNames` (`core.js:74`).
- **New built-in cycle:** add a `make(...)` call in `builtinSource` (`demo.js:178`) and include it in the returned `clips`. Presets go to the library only; `defaultTimeline` (`ui.js:256`) decides what starts on the timeline.
- **New file type:** add a branch in `parseFile` (`io.js:5`) that returns `{root, animations}`.
- **New mix mode:** extend the `layer.mode` check in `composePose` (`timeline.js:51`).

---

## 7. Known limits

- Texture data is not written to FBX.
- BVH export has no shape keys or face data.
- The spine IK (retargeting and controller) is CCD. A Bézier spline is still planned.
- Controller pins are not keyframes: they hold one position until released or baked.
- Locomotion is a preview. It is not written into exports.
- Manual keyframe insertion is not implemented. Only delete, clone and simplify exist.

---

## 8. Planned features: where to work (not built)

Line numbers are for the current `src/` files. Re-check by symbol name after edits.

| ID | Feature | Start here | Programming hint |
|---|---|---|---|
| 1A | Manual keyframes: add, move, delete; pose bones; auto-key | `timeline.js:336`, `timeline.js:371`, `timeline.js:326`, `timeline.js:408` | Insert into the clip channel arrays, keep times sorted, keep quaternions on the same hemisphere. Clear `clip.src` after any edit. |
| 1B | Right-click clip editing on a temporary timeline, as a live copy | `timeline.js:8`, `timeline.js:202`, `core.js:292`, `ui.js:453` | Deep-copy channels into a new clip with `source:"clone"` and `cloneOf`. Swap per selected strip by changing only that strip's clip id. Never write to the original. |
| 1C | Layer colours for original / import / clone, legend and badge | `ui.js:440`, `ui.js:441` | One fixed colour per source type, used in the clip list and on strips. Add a text badge so colour is not the only cue. |
| 1D | Project save and reopen (needed so clones persist) | `core.js:10`, `timeline.js:148`, `io.js:74` | Versioned JSON: clips, layers, clones, groups, curves, model file names. Typed arrays as base64. |
| 1E | Shared undo history for every new tool | `timeline.js:148`, `timeline.js:154` | One stack. Extend `snapshot` to include groups, curves and characters. |
| 1F | More characters in one scene | `ui.js:275`, `ui.js:383`, `core.js:10`, `timeline.js:97` | Replace the single current rig with a list of characters, each with its own rig, layers and locomotion. This is the widest refactor; do it first if later tools are to be per-character. |
| 1G | Temporary clay / matcap preview, built-in and imported | `ui.js:187`, `io.js:103`, `io.js:113` | Swap to `MeshMatcapMaterial` (keep skinning and morph flags), store originals, restore before any export. |
| 1H | Manual part grouping and IK group assignment | `controls.js:38`, `ui.js:476`, `ui.js:477` | Group = named list of bone ids plus root and tip. Saved in the project. |
| 1I | Gizmo handle, on/off, free or constrained bone movement | `controls.js:128`, `controls.js:163` | [TransformControls](https://threejs.org/docs/pages/TransformControls.html); use the r128 example file, not the current docs' API. Disable orbit while dragging. Axis locks and joint limits are the constraints. |
| 1J | IK controller type toggle: floating, or ball handles offset to the side | `controls.js:122`, `controls.js:128`, `controls.js:147`, `controls.js:163` | Both types drive the same targets. Balls are 3D spheres at a side offset with a leader line to the joint; dragging applies the same delta. |
| 1K | Bake IK into the action (no live modifier) | `controls.js:20`, `controls.js:80`, `timeline.js:107`, `timeline.js:118` | Sample each frame, solve, write keys, then simplify (`core.js` `simplify`). Two-bone: [analytic method](https://theorangeduck.com/page/simple-two-joint). Longer chains: [FABRIK](https://www.andreasaristidou.com/FABRIK). |
| 1L | Animation paths for a selected body part | `timeline.js:51`, `controls.js:65` | Sample the part's world position per key and draw it. Editing a path point moves the target; rebake that range only. |
| 1M | Bezier spine for posing an IK group | `controls.js:80`, `retarget.js:155`, `retarget.js:29` | Temporary `CubicBezierCurve3`; place bones along it by arc length, keeping bone lengths and twist. Output is ordinary keys. |
| 1N | IK pin locomotion path across the whole timeline, as Bezier points | `controls.js:285`, `controls.js:227`, `controls.js:266` | Control points come from keyframes. Advance by distance, not time, to avoid foot slip. Save curves as JSON for reuse. |
| 1O | Pose drawing pen for a selected IK group | `controls.js:163`, `controls.js:20` | Draw on a screen overlay, resample to the chain's joint count, project onto the camera-facing plane through the root, solve, preview, then key. Keep depth unchanged. |
| 1P | Tail / spine chain bake from the root tail bone | `ui.js:476`, `timeline.js:107`, `timeline.js:118` | User picks the root tail bone; all descendants form the chain. Follow-through with a damped delay per joint; bake to keys. |
| 1Q | Hide tail (visual only) with feather slider | `ui.js:187`, `io.js:103` | Per-vertex value = sum of skin weights on tail bones. Patch the material with `onBeforeCompile` and use dithered discard. 0 = fully hidden, hard edge; 1 = tail fully shown; between = soft reveal. Never changes geometry, clips or export. |

### Phase 3 (future)
| ID | Feature | Start here | Programming hint |
|---|---|---|---|
| 3A | Skirts, wrappers and flags following a parent bone, with interactive parent controls | `ui.js:399`, `controls.js:435` | Damped spring chains with simple body colliders; bake to keys. |

### External references
- IK: [FABRIK](https://www.andreasaristidou.com/FABRIK), [two-joint IK](https://theorangeduck.com/page/simple-two-joint)
- Gizmo: [TransformControls](https://threejs.org/docs/pages/TransformControls.html) (check against r128)
- Formats: [glTF 2.0](https://registry.khronos.org/glTF/specs/2.0/glTF-2.0.html), [binary FBX notes](https://code.blender.org/2013/08/fbx-binary-file-format-specification/)
- three.js docs: https://threejs.org/docs/ (current release; this app uses r128)
