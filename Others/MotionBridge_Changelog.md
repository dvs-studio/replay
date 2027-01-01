# MotionBridge Studio — Changelog

All changes are strictly scoped to `Others/MotionBridge_Studio.html` and its MotionBridge documentation files in `Others/`.
No vendor libraries (`three.min.js`, `free-orbit.js`, `fflate.min.js`, `NURBSUtils.js`, `NURBSCurve.js`, `TGALoader.js`, `GLTFLoader.js`, `FBXLoader.js`, `BVHLoader.js`, `GLTFExporter.js`) were modified — their SHA-256 hash remained identical before and after the build.

---

## v2.0.0 — 2026-12-26 (Phase 1 `1A–1Q` + Intelligent AI Path Layer + Studio UI Polish)

### File integrity checksums
| Artifact | Size | Lines | SHA-256 |
|---|---|---|---|
| Baseline `MotionBridge_Studio.html` | 1,137,151 bytes | 14,777 | `619bf422e9f94125177bdfd29e8ae466986af6cc3789d8566d0f7504b267f398` |
| Built v2 `MotionBridge_Studio.html` | 1,253,669 bytes | 17,036 | `8c495b5b22eb695de6ad04675469f60e0b7beba7e855abf4a3a236475cdf3bd7` |
| Embedded vendor script block (untouched) | — | L203–L11478 | `f40f3d7bbffa0573ff742b0b091ad6e8d5c0d8bf5db1846457704873f6d2b92a` |

---

### A. Surgical patches applied to existing app code (`core`, `io`, `timeline`, `controls`, `ui`)

1. **`core` (`S` state object)**
   - Extended `S` with: `characters: []`, `activeChar: 0`, `groups: []`, `activeGroup: null`, `autoKey: false`, `matcap: 'orig'`, `tailHide: { root: '', vis: 1 }`, `gizmo: { on, mode, space, axes, limit, limitDeg }`, `handleStyle: 'floating'`, `partPath: { on, node }`, `showPathViz: true`, `redo: []`.
2. **`io` (`withExportState`)**
   - Swapped material capture to read `o.userData._origMat || o.material` so Clay/Matcap previews and Tail Hide shader patches never leak into `.GLB`, `.glTF`, `.FBX`, or `.BVH` exports.
3. **`timeline` (`snapshot` / `undo` — Feature `1E`)**
   - Replaced shallow snapshot with `captureStateObj()` / `restoreStateObj()` covering layers, strips, clips, groups, `activeGroup`, `tailHide`, `pathData`, and `S.tl.end`.
   - Added full Redo stack (`S.redo`) with 40-step history.
4. **`timeline` (`renderTimeline` — Feature `1C` + Path Layer)**
   - Added dedicated `path-row` timeline lane rendering for `l.type === 'path'` layers with an embedded `<canvas data-pathcv="...">` gait heatmap and velocity sparkline.
   - Added `data-source="${c.source}"` on strips and fixed `CLONE` prefix badge rendering.
5. **`timeline` (`timelinePointer` — Path Layer drag)**
   - Added horizontal drag handling for `[data-pathband]` elements to shift a Path Layer's start time on the timeline with snapping and undo snapshot.
6. **`timeline` (`keysPointer` — Feature `1A`)**
   - Added direct diamond hit-testing and horizontal drag-to-retime for keyframes with channel re-sorting and `delete c.src`.
   - Connected box-select completion to `renderKeyValBar()`.
7. **`controls` (`buildHandles` & `updateHandles` — Feature `1J`)**
   - Added `S.handleStyle === 'ball'` mode creating side-offset 3D sphere handles with billboarded white rings and color-matched leader lines connecting to each joint.
   - Guarded leader line visibility when `h.g.visible` is false so no stray lines remain when IK controllers are off.
8. **`ui` (`applyCurrent`)**
   - Evaluates active non-muted `type === 'path'` layers on top of the timeline pose (respecting solo/mute), or restores active character offset when no path layer drives the rig.
9. **`ui` (`loop`)**
   - Calls `stepSecondaryCharacters(S.tl.time)` to animate additional characters in the scene and `updateGizmo()` every frame.
10. **`ui` (`setModel`)**
    - Resets `matcap`, `tailHide`, `groups`, `activeGroup`, and registers the loaded model as character 0 via `registerInitialChar()`.
11. **`ui` (`SRC_LABEL`, `renderClips`, `clipAction` — Features `1B` / `1C`)**
    - Added `clone` and `path` source labels and fixed color badges.
    - Added `Edit` button (`data-act="editcopy"`) on clip cards to spawn a live clone copy (`source: 'clone'`, `cloneOf`) without mutating the original clip.
12. **`ui` (`#expJson`)**
    - Guarded missing clip lookup with `(getClip(s.clip) || {}).name || s.clip`.
13. **`ui` (`refreshAll`)**
    - Hooked `renderCharacters()`, `renderGroups()`, `renderPathEditor()`, `renderKeyValBar()`, `syncPathViz()`, and `updatePartPath()`.
14. **`ui` (`wire`)**
    - Added double-click on `#keyCanvas` to insert a keyframe at the playhead (`addKeyAtPlayhead()`).
    - Synced `#keyValBar` on dock tab switch.
    - Added keyboard shortcuts: `Ctrl+Y` / `Ctrl+Shift+Z` (Redo), `K` (Insert keyframe).
    - Added drag-and-drop support for `.mbproj` / `.mbproj.json` project files.
    - Called `wireExtensions()` at boot.
    - Updated bone selection handler to refresh `updatePartPath()` when Part Path preview is active.
15. **`ui` (`window.MotionBridge`)**
    - Exposed v2 APIs for scripting/testing: `GIZ`, `BSP`, `PEN`, `PATH_VIZ`, `redo`, `addKeyAtPlayhead`, `editStripAsLiveCopy`, `applyMatcap`, `applyTailHide`, `createGroupFromSelection`, `solveFABRIK`, `bakeIKToClip`, `toggleBezierSpine`, `applyBezierSpineKeys`, `togglePosePen`, `createPathLayer`, `computePathProfile`, `parseAIPrompt`, `bakePathLayer`, `exportProjectFile`, `importProjectFile`, `addCharacterFromRoot`, `switchCharacter`, `removeCharacter`, `buildDemoModel`.

---

### B. Injected CSS & HTML markup

- **CSS** appended inside `<style>` (L8):
  - Refined dark studio design tokens (`--bg`, `--panel`, `--panel-2`, `--line`, `--acc`, `--mint`, `--amber`, `--rose`, `--violet`, `--cyan`, `--clone`).
  - Source color coding for clip cards (`.card[data-source=...]`), badges (`.src.*`), and timeline strips (`.strip.clone`, `.strip.path`, `.strip.pose`, etc.).
  - Path Layer band and heatmap styling (`.row.path-row`, `.path-band`, `.path-band .plabel`, `.path-tag`).
  - Right-click context menu (`#ctxMenu`), keyframe numeric value bar (`#keyValBar`), pose drawing pen overlay (`#penCanvas`, `#penBanner`), character rows (`.char-row`), matcap swatch grid (`.mc-grid`, `.mc-btn`), group cards (`.grp-card`), and AI Path Choreographer panel (`.ai-box`, `.ai-report`).
- **HTML** (`<body>` replacement):
  - Header bar: `+ Character`, `Save Proj`, `Open Proj`, `Undo`, `Redo`, `✦ AI Path`.
  - Left sidebar: `Characters` manager with X/Z/Yaw offset, Clip library source legend, `Clay / Matcap preview`, `Hide tail (visual only)` feather slider, `Part path` and `Bezier paths` toggles.
  - Viewport overlays: `AUTO-KEY` and `PLOT PATH` badges, pose pen canvas & banner, viewport hint strip.
  - Timeline dock: `+ Path Layer`, `Edit Copy`, `Redo`, `+ Key`, `Auto-key`, `#keyValBar`.
  - Right sidebar tabs: added `AI Path` tab (Choreographer prompt, 5 presets, gait clip slots, duration/speed/turn-brake/lean/look-ahead/foot-lock/loop/auto-gait controls, bake & curve JSON save/load), `Part groups & chains` in `Mixer`, `Gizmo & bone posing`, `IK handle style` & `Bake IK → clip`, `Bezier spine · Pose pen · Tail bake` in `Controls`.
  - Added `#ctxMenu` right-click context menu element.

---

### C. Injected JavaScript module (`mb_extensions.js`)

Injected immediately before `/* ===== scene, model lifecycle, UI wiring ===== */`:

| Section / Feature | Key Symbols | Purpose |
|---|---|---|
| Base64 typed-array codec (`1D`) | `f32ToB64`, `b64ToArr` | Compact lossless channel serialization for `.mbproj.json` |
| Live-copy editing (`1B`, `1C`) | `cloneClipData`, `editStripAsLiveCopy` | Deep-clones clip channels, tags `source: 'clone'` + `cloneOf`, swaps only selected strip |
| Manual keyframes (`1A`) | `ensureEditableClip`, `upsertKey`, `addKeyAtPlayhead`, `renderKeyValBar`, `applyKeyValEdit` | Adds/updates keys with quaternion hemisphere alignment, numeric value inspector & editing |
| Shared Undo / Redo (`1E`) | `captureStateObj`, `restoreStateObj`, `redo` | Unified snapshot/restore across clips, layers, paths, groups, and tail hide |
| Clay / Matcap (`1G`) | `MATCAPS`, `makeMatcapTexture`, `applyMatcap`, `renderMatcapGrid` | 6 procedural offline matcaps + custom image loader; non-destructive preview |
| Tail hide visual (`1Q`) | `applyTailHide` | Per-vertex tail skin-weight attribute (`aTailW`) + `onBeforeCompile` dithered discard |
| Part groups (`1H`) | `createGroupFromSelection`, `addBoneToActiveGroup`, `getActiveGroupChain`, `renderGroups` | Named bone chains for masking, Bezier spine, and pose pen |
| FABRIK + IK bake (`1K`) | `solveFABRIK`, `bakeIKToClip` | Multi-bone iterative IK solver and timeline/pin baker |
| 3D Gizmo (`1I`) | `buildGizmo`, `updateGizmo`, `wireGizmoDrag` | Pure Three.js r128 rotate/translate gizmo, local/world space, axis locks, joint angle limits |
| Part animation path (`1L`) | `updatePartPath` | Samples selected bone trajectory across timeline in 3D overlay |
| Bezier spine (`1M`) | `toggleBezierSpine`, `updateBezierSpineCurve`, `applyBezierSpineKeys` | Interactive 4-point `CubicBezierCurve3` posing tool that writes ordinary keys on Apply |
| Pose drawing pen (`1O`) | `togglePosePen`, `solvePenStroke` | Screen-space stroke resampled and projected onto camera-facing plane through chain root |
| Tail follow-through bake (`1P`) | `bakeTailFollowThrough` | Damped spring/delay secondary motion simulation baked to keys and simplified |
| Multi-character (`1F`) | `registerInitialChar`, `switchCharacter`, `addCharacterFromRoot`, `removeCharacter`, `stepSecondaryCharacters`, `renderCharacters` | Multiple independent rigs in one scene with per-character X/Z/Yaw offsets and visibility |
| Project save/reopen (`1D`) | `exportProjectFile`, `importProjectFile` | Versioned `.mbproj.json` (format `MotionBridgeProject`, v2) |
| **Intelligent Path Layer & AI Choreographer** | `PATH_PRESETS`, `defaultGaitSlots`, `createPathLayer`, `buildPathLUT`, `computePathProfile`, `evalPathLayerAt`, `drawPathBandCanvas`, `syncPathViz`, `wirePathVizDrag`, `parseAIPrompt`, `bakePathLayer`, `renderPathEditor` | Arc-length `CatmullRomCurve3` LUT with signed curvature κ, automatic corner braking, banking lean, head look-ahead, stride-synced Idle/Walk/Run/Gesture blending, interactive floor waypoint plotting/dragging, timeline gait heatmap + speed sparkline, offline natural-language prompt parser, curve JSON save/load, and full bake-to-clip (auto-mutes source path to prevent double motion) |
| Strip context menu | `showCtxMenu` | Right-click strip menu for Edit as live copy, Solo, Split, Duplicate, Auto-blend, Delete |
| Wiring | `wireExtensions` | Binds all v2 controls, overlays, pointer handlers, and drag-and-drop |

---

### D. Verification (headless Chrome via Playwright, offline `file://`)

- `node --check` passed on the built application script.
- **0 console/page errors**, **0 external network requests**.
- Verified:
  - Demo rig boots with 55 bones and 1 clean default timeline layer.
  - Live-copy edit (`1B`) creates a `clone` (`cloneOf` matches original) and leaves original clip untouched (`466` keys before and after; clone has `467`).
  - Shared Undo/Redo (`1E`) restores and reapplies path layer creation cleanly.
  - AI Path Choreographer parses `"s-curve walk slowly, sprint in the middle, pause 1.2s and wave"` into a 10s S-Curve with `walk`, `idle`, `brake`, and `gesture` regimes (fixed regex so `pause 1.2s` is not mistaken for total duration), renders the timeline heatmap canvas, and bakes to a 56-channel `path` clip while auto-muting the source path layer.
  - Matcap (`clayWarm`) applies `MeshMatcapMaterial` in viewport, restores `MeshStandardMaterial` inside `withExportState`, and returns to `MeshMatcapMaterial` afterward.
  - Gizmo (`rotate`), Ball Offset handles (with clean leader-line hiding when IK is off), Part Group creation, FABRIK solver, Tail Hide (`aTailW` attribute), Bezier Spine, and Pose Pen all verified.
  - Multi-character (`2` actors in scene) and `.mbproj.json` save/reopen round-trip (`5` clips, `3` layers, `218,639` bytes) verified.
  - Exports verified with preview scale at `3.5×` and matcap active: `.GLB` (`939,384` bytes), `.glTF` (`1,195,568` bytes, exported scale `[1, 1, 1]`, `5` animations), `.FBX` (`2,913,532` bytes), `.BVH` (`55,955` bytes).
  - Visually inspected all 4 captured screenshots (`01_keyframes_pro.png`, `02_ai_path_layer.png`, `03_matcap_gizmo_ball_ik.png`, `04_multi_character.png`).
