# Quick Model Editor — source project

This project builds the offline standalone application at `../Quick_Model_Editor.html`.

## Source of truth
- `src/index.html` — complete source and distributable HTML. All runtime libraries and application code are embedded; no CDN, server, npm install or network connection is required.
- `build.py` — copies the source file to the standalone release location.

The single-file source is intentional: it keeps the shipped editor reproducible and usable from `file://`. The app embeds Three.js r128, FreeOrbit, fflate, NURBS helpers, TGALoader, GLTFLoader and FBXLoader from the repository's existing MotionBridge implementation. Their upstream notices are retained in the embedded code.

## Build
Run from this directory:

```sh
python3 build.py
```

## Current feature boundary
- GLB 2.0: parse material texture references, preview the model, stage replacement images, undo/redo, and patch the original GLB container on export.
- AI-assisted replacement is a manual export/edit/import loop; no AI service is called.
- FBX: local preview only. Safe binary FBX material patching/export is not yet implemented and is deliberately disabled rather than risking geometry, skinning or animation.
- Packed ORM/MRS channel editing, generated PBR maps and format conversion remain future work.

No model or edit is persisted to browser storage. The source model is never overwritten.
