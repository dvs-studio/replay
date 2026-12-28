# Full-preview engine (source)

`app/src/main/assets/model-viewer/viewer.js` is built from `viewer.js` here. The built file is
committed, so the Android build and CI need no Node. To change the viewer:

    cd tools/model-viewer && npm install && npm run build

Do not commit `node_modules/`.
