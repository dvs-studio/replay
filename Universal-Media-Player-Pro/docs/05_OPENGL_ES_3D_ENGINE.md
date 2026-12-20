# Native 3D viewer — OpenGL ES / NDK

## Non-negotiable requirement

The 3D viewer is a native Android renderer. It must not use Three.js, WebView, WebGL canvas or a browser model viewer. The visible surface is GLSurfaceView/SurfaceView or equivalent native EGL surface. C++ calls EGL/GLES directly through the Android NDK.

## Renderer layout

- Kotlin UI owns the preview surface, lifecycle, touch gestures and camera controls.
- GLSurfaceView owns EGL context and the render thread in the starter.
- JNI sends scene/camera state and user actions to the native renderer.
- C++ owns GPU buffers, VAOs, shaders, textures, samplers, material state, lights and render passes.
- Importer adapters normalize parser output to a stable internal scene graph.
- GPU resources are created/destroyed only with the correct GL context current.

## Capability negotiation

Query GL_VERSION, GL_RENDERER, GL_VENDOR, GL_EXTENSIONS and relevant limits at runtime. Prefer GLES 3.2 when advertised, then 3.1/3.0 and a simpler 2.0 fallback where feasible. Declare GLES optional unless excluding older devices is intentional. Never assume every Android device or AI Studio emulator has GLES 3.2.

## Render pipeline

1. Open and parse file on background workers.
2. Normalize coordinate system, axis, units, normals, UVs, tangents, materials and animation tracks.
3. Compute bounds; center/scale camera framing without destroying source transform hierarchy.
4. Upload vertex/index buffers and image textures on GL thread.
5. Use metallic-roughness PBR for glTF/GLB; approximate legacy materials when required.
6. Add direct/ambient lighting, optional shadows, environment and tone mapping.
7. Add grid/axes, orbit/pan/dolly, turntable, reset and fit-to-view.
8. Add wireframe and normal/shading modes without mutating source asset.
9. Drive animation by render clock; pause when off-screen/background.
10. Release all resources on context loss and model replacement.

## Importer strategy

Start with Assimp as broad importer candidate; validate each requested format. Add tinygltf, fast_obj, lib3ds, OpenUSD or OpenNURBS as separate reviewed adapters where required. Do not package every large native dependency before needed. Pin source versions, verify checksums and retain license notices.

USD/USDZ and 3DM are separately tracked optional adapters. FBX materials/animation, glTF compressed extensions and external texture resolution have dedicated fixtures.

## Resource efficiency

Stream parser input where possible. If parser requires seekable input, spool to app-private cache incrementally. Decode only referenced textures, downsize to GPU limits, use mipmaps/compressed textures only when supported, interleaved buffers/indexing, LOD or progressive GPU upload for huge models. No arbitrary small model-size cap. Dispose buffers/programs/textures and react to onTrimMemory, pause and context loss.

## Starter state

The initial C++ file only checks current GL context, clears the color/depth buffers and reports driver information. This proves the JNI/GLES path only. It is not a finished model renderer; importer, PBR and camera milestone remains.
