// Universal Media Player Pro - full model preview (Three.js). Runs offline inside the app.
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { FBXLoader } from 'three/examples/jsm/loaders/FBXLoader.js';
import { OBJLoader } from 'three/examples/jsm/loaders/OBJLoader.js';
import { MTLLoader } from 'three/examples/jsm/loaders/MTLLoader.js';
import { STLLoader } from 'three/examples/jsm/loaders/STLLoader.js';
import { PLYLoader } from 'three/examples/jsm/loaders/PLYLoader.js';
import { ColladaLoader } from 'three/examples/jsm/loaders/ColladaLoader.js';
import { TDSLoader } from 'three/examples/jsm/loaders/TDSLoader.js';
import { BVHLoader } from 'three/examples/jsm/loaders/BVHLoader.js';
import { LWOLoader } from 'three/examples/jsm/loaders/LWOLoader.js';
import { TGALoader } from 'three/examples/jsm/loaders/TGALoader.js';
import { MeshoptDecoder } from 'three/examples/jsm/libs/meshopt_decoder.module.js';

const $ = (id) => document.getElementById(id);
const params = new URLSearchParams(location.search);
const fileName = params.get('file') || 'model.glb';
const ext = (params.get('ext') || fileName.split('.').pop()).toLowerCase();
const BASE = new URL('/model/', location.href).href;
const fileUrl = BASE + encodeURIComponent(fileName);

const missing = new Set();
const manager = new THREE.LoadingManager();
manager.addHandler(/\.tga$/i, new TGALoader(manager));
manager.onError = (url) => {
  if (url.startsWith('blob:') || url.startsWith('data:')) return;
  missing.add(decodeURIComponent(url.split('/').pop()));
  report();
};

const renderer = new THREE.WebGLRenderer({ canvas: $('view'), antialias: true });
renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
renderer.toneMapping = THREE.ACESFilmicToneMapping;
const scene = new THREE.Scene();
scene.background = new THREE.Color(0x14171c);
const pmrem = new THREE.PMREMGenerator(renderer);
scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
scene.environmentIntensity = 0.7;
scene.add(new THREE.HemisphereLight(0xffffff, 0x334155, 0.6));
const sun = new THREE.DirectionalLight(0xffffff, 1.4);
sun.position.set(3, 5, 4);
scene.add(sun);
const camera = new THREE.PerspectiveCamera(45, 1, 0.01, 1000);
const controls = new OrbitControls(camera, renderer.domElement);
controls.enableDamping = true;

let model = null;
let mixer = null;
let clips = [];
let action = null;
let playing = false;
let grid = null;
let skeleton = null;
let materialCount = 0;
let triangles = 0;
const bounds = new THREE.Box3();

// Three.js no longer reads specular-glossiness materials, which leaves such files untextured.
function specGlossPlugin(parser) {
  const name = 'KHR_materials_pbrSpecularGlossiness';
  const read = (index) => parser.json.materials[index]?.extensions?.[name];
  return {
    name,
    getMaterialType: (index) => (read(index) ? THREE.MeshStandardMaterial : null),
    extendMaterialParams(index, materialParams) {
      const sg = read(index);
      if (!sg) return Promise.resolve();
      const d = sg.diffuseFactor || [1, 1, 1, 1];
      materialParams.color = new THREE.Color().setRGB(d[0], d[1], d[2], THREE.LinearSRGBColorSpace);
      materialParams.opacity = d[3];
      materialParams.metalness = 0;
      materialParams.roughness = 1 - (sg.glossinessFactor ?? 1) * (sg.specularGlossinessTexture ? 0.5 : 1);
      if (!sg.diffuseTexture) return Promise.resolve();
      return parser.assignTexture(materialParams, 'map', sg.diffuseTexture, THREE.SRGBColorSpace);
    }
  };
}

const meshOf = (geometry) => {
  if (!geometry.attributes.normal) geometry.computeVertexNormals();
  return new THREE.Mesh(geometry, new THREE.MeshStandardMaterial({
    color: geometry.attributes.color ? 0xffffff : 0xb8c0cc,
    vertexColors: !!geometry.attributes.color, roughness: 0.7, side: THREE.DoubleSide
  }));
};

async function load() {
  if (ext === 'glb' || ext === 'gltf') {
    const loader = new GLTFLoader(manager);
    loader.setMeshoptDecoder(MeshoptDecoder);
    loader.register(specGlossPlugin);
    const gltf = await loader.loadAsync(fileUrl);
    return { object: gltf.scene, animations: gltf.animations };
  }
  if (ext === 'obj') {
    const text = await (await fetch(fileUrl)).text();
    const loader = new OBJLoader(manager);
    const declared = text.match(/^\s*mtllib\s+(.+?)\s*$/m);
    const names = [declared?.[1], fileName.replace(/\.[^.]+$/, '.mtl')].filter(Boolean);
    for (const name of names) {
      const response = await fetch(BASE + encodeURIComponent(name));
      if (!response.ok) continue;
      const materials = new MTLLoader(manager).parse(await response.text(), BASE);
      materials.preload();
      loader.setMaterials(materials);
      break;
    }
    return { object: loader.parse(text) };
  }
  if (ext === 'fbx') {
    const object = await new FBXLoader(manager).loadAsync(fileUrl);
    return { object, animations: object.animations };
  }
  if (ext === 'dae') {
    const dae = await new ColladaLoader(manager).loadAsync(fileUrl);
    return { object: dae.scene, animations: dae.scene.animations?.length ? dae.scene.animations : dae.animations };
  }
  if (ext === '3ds') {
    const loader = new TDSLoader(manager);
    loader.setResourcePath(BASE);
    return { object: await loader.loadAsync(fileUrl) };
  }
  if (ext === 'lwo') {
    const lwo = await new LWOLoader(manager).loadAsync(fileUrl);
    const group = new THREE.Group();
    lwo.meshes.forEach((m) => group.add(m));
    return { object: group };
  }
  if (ext === 'stl') return { object: meshOf(await new STLLoader(manager).loadAsync(fileUrl)) };
  if (ext === 'ply') {
    const geometry = await new PLYLoader(manager).loadAsync(fileUrl);
    if (geometry.index) return { object: meshOf(geometry) };
    geometry.computeBoundingSphere();
    return {
      object: new THREE.Points(geometry, new THREE.PointsMaterial({
        size: geometry.boundingSphere.radius / 300, vertexColors: !!geometry.attributes.color
      }))
    };
  }
  if (ext === 'bvh') {
    const bvh = await new BVHLoader(manager).loadAsync(fileUrl);
    const group = new THREE.Group();
    group.add(bvh.skeleton.bones[0]);
    return { object: group, animations: [bvh.clip], bones: true };
  }
  throw new Error('The full preview does not read .' + ext + ' files. Use the native preview.');
}

// Union of the bounds over the first clip, so animated models stay in frame.
function measure() {
  bounds.makeEmpty();
  const clip = clips[0];
  const steps = clip ? 9 : 1;
  if (clip) mixer.clipAction(clip).play();
  for (let i = 0; i < steps; i++) {
    if (clip) mixer.setTime(clip.duration * Math.min(i / (steps - 1), 0.999));
    model.updateMatrixWorld(true);
    model.traverse((o) => {
      if (o.isSkinnedMesh) { o.computeBoundingBox(); bounds.union(o.boundingBox.clone().applyMatrix4(o.matrixWorld)); }
      else if (o.isMesh || o.isPoints) {
        // Morph targets widen the stored box; measure the real vertices unless the mesh is huge.
        bounds.expandByObject(o, !!o.morphTargetInfluences && o.geometry.attributes.position.count < 200000);
      }
      else if (o.isBone) bounds.expandByPoint(o.getWorldPosition(new THREE.Vector3()));
    });
  }
  if (clip) mixer.setTime(0);
  if (bounds.isEmpty()) bounds.setFromCenterAndSize(new THREE.Vector3(), new THREE.Vector3(1, 1, 1));
}

function frame() {
  const sphere = bounds.getBoundingSphere(new THREE.Sphere());
  const radius = Math.max(sphere.radius, 1e-4);
  const half = (camera.fov * Math.PI) / 360;
  const distance = (radius / Math.sin(Math.atan(Math.tan(half) * Math.min(camera.aspect, 1)))) * 1.05;
  camera.position.copy(sphere.center).add(new THREE.Vector3(0.6, 0.35, 0.75).normalize().multiplyScalar(distance));
  camera.near = radius / 500;
  camera.far = distance + radius * 100;
  camera.updateProjectionMatrix();
  controls.target.copy(sphere.center);
  controls.update();
}

function selectClip(index) {
  mixer.stopAllAction();
  action = mixer.clipAction(clips[index]);
  action.reset().play();
  mixer.update(0);
  setPlaying(true);
}

function setPlaying(on) {
  playing = on;
  $('play').textContent = on ? 'Pause' : 'Play';
}

const clay = new THREE.MeshStandardMaterial({ color: 0xb8c0cc, roughness: 0.75, side: THREE.DoubleSide });
const normals = new THREE.MeshNormalMaterial({ side: THREE.DoubleSide });
const wire = new THREE.MeshBasicMaterial({ color: 0x7dd3fc, wireframe: true });
function setShading(mode) {
  const override = { clay, normals, wire }[mode];
  model.traverse((o) => {
    if (!o.isMesh) return;
    o.userData.original ??= o.material;
    o.material = override || o.userData.original;
  });
}

function report() {
  if (!model) return;
  const lines = [
    `${triangles.toLocaleString()} triangles · ${materialCount} materials · ${clips.length} clips`
  ];
  if (missing.size) lines.push('Missing files: ' + [...missing].join(', '));
  $('info').textContent = lines.join('\n');
}

function show(result) {
  model = result.object;
  scene.add(model);
  clips = (result.animations || []).filter((c) => c && c.tracks.length);
  mixer = clips.length ? new THREE.AnimationMixer(model) : null;
  const materials = new Set();
  model.traverse((o) => {
    if (!o.isMesh) return;
    // Animated meshes can leave their bind-pose bounds, so never cull them.
    if (clips.length) o.frustumCulled = false;
    [].concat(o.material).forEach((m) => materials.add(m));
    triangles += (o.geometry.index?.count ?? o.geometry.attributes.position.count) / 3;
  });
  materialCount = materials.size;
  resize();
  measure();
  frame();
  const size = bounds.getSize(new THREE.Vector3());
  grid = new THREE.GridHelper(Math.max(size.x, size.z, size.y) * 2 || 4, 20, 0x3b4556, 0x262d38);
  grid.position.y = bounds.min.y;
  scene.add(grid);
  let hasBones = false;
  model.traverse((o) => { if (o.isBone) hasBones = true; });
  if (hasBones) {
    skeleton = new THREE.SkeletonHelper(model);
    skeleton.visible = !!result.bones;
    scene.add(skeleton);
    $('bones').hidden = false;
  }
  if (clips.length) {
    clips.forEach((c, i) => $('clip').add(new Option(`${c.name || 'Clip ' + (i + 1)} (${c.duration.toFixed(2)}s)`, i)));
    $('animation').hidden = false;
    selectClip(0);
  }
  $('status').hidden = true;
  report();
}

$('clip').onchange = (e) => selectClip(Number(e.target.value));
$('play').onclick = () => setPlaying(!playing);
$('time').oninput = (e) => {
  setPlaying(false);
  action.time = (Number(e.target.value) / 1000) * action.getClip().duration;
  mixer.update(0);
};
$('speed').onchange = (e) => { mixer.timeScale = Number(e.target.value); };
$('shading').onchange = (e) => model && setShading(e.target.value);
$('exposure').oninput = (e) => { renderer.toneMappingExposure = Number(e.target.value); };
$('fit').onclick = () => model && frame();
$('grid').onclick = () => { if (grid) grid.visible = !grid.visible; };
$('bones').onclick = () => { if (skeleton) skeleton.visible = !skeleton.visible; };

function resize() {
  const width = $('stage').clientWidth || 1;
  const height = $('stage').clientHeight || 1;
  renderer.setSize(width, height, false);
  camera.aspect = width / height;
  camera.updateProjectionMatrix();
}
new ResizeObserver(resize).observe($('stage'));

let last = performance.now();
renderer.setAnimationLoop((now) => {
  const delta = Math.min((now - last) / 1000, 0.1);
  last = now;
  if (mixer && action) {
    if (playing) mixer.update(delta);
    const duration = action.getClip().duration;
    if (playing && duration > 0) $('time').value = String(Math.round(((action.time % duration) / duration) * 1000));
  }
  controls.update();
  renderer.render(scene, camera);
});

load().then(show).catch((error) => {
  $('status').hidden = false;
  $('status').textContent = 'Could not open ' + fileName + ': ' + (error?.message || error);
});
